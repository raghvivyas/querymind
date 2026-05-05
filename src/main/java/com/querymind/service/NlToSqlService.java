package com.querymind.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.querymind.config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.*;

/**
 * Converts a natural-language question into a safe, read-only SQL query
 * using OpenAI GPT-4 with function calling.
 *
 * ── Why function calling instead of plain chat? ──────────────────────────
 * Function calling forces the model to return structured JSON rather than
 * free text. We define one function: generate_sql(sql: string, explanation: string).
 * The model MUST call this function — it cannot return prose, reducing the
 * chance of invalid or unparseable output to near zero.
 *
 * ── Safety: preventing write operations ──────────────────────────────────
 * Three layers:
 *   1. System prompt: "Generate ONLY SELECT statements. Never generate
 *      INSERT, UPDATE, DELETE, DROP, ALTER, TRUNCATE, or any DDL."
 *   2. Post-generation validation: SqlSafetyValidator inspects the generated
 *      SQL before execution and rejects anything with write keywords.
 *   3. Database user: the tenant's read-only DB user should have only
 *      SELECT grants — the final line of defence.
 *
 * ── Mock mode ────────────────────────────────────────────────────────────
 * When OPENAI_API_KEY is not configured, the service returns a deterministic
 * mock SQL based on keywords in the question. This lets the full pipeline
 * run and be demonstrated without any API cost.
 */
@Slf4j
@Service
public class NlToSqlService {

    private static final String SYSTEM_PROMPT =
        "You are an expert SQL query generator for PostgreSQL databases. " +
        "Given a database schema and a natural language question, generate a precise SQL SELECT query. " +
        "\n\nRULES:" +
        "\n1. Generate ONLY SELECT statements. NEVER generate INSERT, UPDATE, DELETE, DROP, ALTER, TRUNCATE, CREATE, or any DDL/DML." +
        "\n2. Always qualify column names with table aliases to avoid ambiguity." +
        "\n3. Use proper JOINs when the question spans multiple tables." +
        "\n4. Add LIMIT clauses for queries that might return large result sets." +
        "\n5. Use appropriate aggregation (COUNT, SUM, AVG, MAX, MIN, GROUP BY) when the question asks for totals or statistics." +
        "\n6. Prefer readable aliases: 'total_revenue' not 'sum'." +
        "\n7. If the question is ambiguous, generate the most reasonable interpretation." +
        "\n8. Use the generate_sql function to return your answer — never return plain text.";

    private final AppProperties props;
    private final RestTemplate  restTemplate;
    private final ObjectMapper  objectMapper;

    public NlToSqlService(AppProperties props,
                          @Qualifier("openAiRestTemplate") RestTemplate restTemplate,
                          ObjectMapper objectMapper) {
        this.props        = props;
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
    }

    public static class NlToSqlResult {
        public final String  sql;
        public final String  explanation;
        public final int     tokensUsed;
        public final boolean aiGenerated;

        public NlToSqlResult(String sql, String explanation, int tokensUsed, boolean aiGenerated) {
            this.sql = sql; this.explanation = explanation;
            this.tokensUsed = tokensUsed; this.aiGenerated = aiGenerated;
        }
    }

    /**
     * Main entry point: converts a NL question to SQL given the schema context.
     */
    public NlToSqlResult convert(String question, String schemaContext, String tableHint) {
        if (!isConfigured()) {
            return mockConvert(question, schemaContext);
        }
        try {
            return callOpenAi(question, schemaContext, tableHint);
        } catch (Exception e) {
            log.error("OpenAI NL→SQL call failed: {}. Falling back to mock.", e.getMessage());
            return mockConvert(question, schemaContext);
        }
    }

    // ── OpenAI call ─────────────────────────────────────────────────────────

    private NlToSqlResult callOpenAi(String question, String schemaContext,
                                      String tableHint) throws Exception {
        // Build function definition for function calling
        Map<String, Object> functionDef = buildFunctionDefinition();

        // Build messages
        List<Map<String, String>> messages = new ArrayList<>();
        Map<String, String> sys = new LinkedHashMap<>();
        sys.put("role",    "system");
        sys.put("content", SYSTEM_PROMPT);
        messages.add(sys);

        StringBuilder userContent = new StringBuilder();
        userContent.append(schemaContext).append("\n");
        if (tableHint != null && !tableHint.trim().isEmpty()) {
            userContent.append("HINT: Focus on these tables: ").append(tableHint).append("\n");
        }
        userContent.append("\nQuestion: ").append(question);

        Map<String, String> usr = new LinkedHashMap<>();
        usr.put("role",    "user");
        usr.put("content", userContent.toString());
        messages.add(usr);

        // Build request body
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model",       props.getOpenaiModel());
        body.put("messages",    messages);
        body.put("functions",   Collections.singletonList(functionDef));
        body.put("function_call", Collections.singletonMap("name", "generate_sql"));
        body.put("temperature", 0.1);   // very low — we want deterministic SQL
        body.put("max_tokens",  500);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(props.getOpenaiApiKey());

        ResponseEntity<String> resp = restTemplate.postForEntity(
                props.getOpenaiBaseUrl() + "/chat/completions",
                new HttpEntity<>(body, headers), String.class);

        if (resp.getStatusCode() != HttpStatus.OK || resp.getBody() == null) {
            throw new RuntimeException("OpenAI returned non-200: " + resp.getStatusCode());
        }

        return parseOpenAiResponse(resp.getBody());
    }

    private NlToSqlResult parseOpenAiResponse(String responseBody) throws Exception {
        JsonNode root    = objectMapper.readTree(responseBody);
        JsonNode choice  = root.path("choices").path(0);
        JsonNode fnCall  = choice.path("message").path("function_call");
        int      tokens  = root.path("usage").path("total_tokens").asInt(0);

        if (fnCall.isMissingNode()) {
            // Fallback: model returned content instead of function call
            String content = choice.path("message").path("content").asText("");
            return new NlToSqlResult(extractSqlFromText(content), content, tokens, true);
        }

        String argsJson = fnCall.path("arguments").asText("{}");
        JsonNode args   = objectMapper.readTree(argsJson);
        String sql      = args.path("sql").asText("").trim();
        String expl     = args.path("explanation").asText("").trim();

        return new NlToSqlResult(sql, expl, tokens, true);
    }

    private Map<String, Object> buildFunctionDefinition() {
        Map<String, Object> sqlProp = new LinkedHashMap<>();
        sqlProp.put("type",        "string");
        sqlProp.put("description", "The generated PostgreSQL SELECT query");

        Map<String, Object> explProp = new LinkedHashMap<>();
        explProp.put("type",        "string");
        explProp.put("description", "One-sentence plain English explanation of what the query does");

        Map<String, Object> props = new LinkedHashMap<>();
        props.put("sql",         sqlProp);
        props.put("explanation", explProp);

        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("type",       "object");
        parameters.put("properties", props);
        parameters.put("required",   Arrays.asList("sql", "explanation"));

        Map<String, Object> fn = new LinkedHashMap<>();
        fn.put("name",        "generate_sql");
        fn.put("description", "Generate a safe, read-only SQL SELECT query for the given question");
        fn.put("parameters",  parameters);
        return fn;
    }

    // ── Mock mode ────────────────────────────────────────────────────────────

    /**
     * Deterministic keyword-based mock — runs the full pipeline without API cost.
     * Good enough to demo the UI and test the SQL execution layer.
     */
    private NlToSqlResult mockConvert(String question, String schemaContext) {
        String q    = question.toLowerCase();
        String sql;
        String expl;

        // Extract first table name from schema context for realistic mock queries
        String firstTable = extractFirstTable(schemaContext);

        if (q.contains("count") || q.contains("how many") || q.contains("total number")) {
            sql  = String.format("SELECT COUNT(*) AS total_count FROM %s LIMIT 1;", firstTable);
            expl = "Counts the total number of records in " + firstTable;
        } else if (q.contains("top") || q.contains("highest") || q.contains("most")) {
            sql  = String.format("SELECT * FROM %s ORDER BY id DESC LIMIT 10;", firstTable);
            expl = "Returns the 10 most recent records from " + firstTable;
        } else if (q.contains("average") || q.contains("avg") || q.contains("mean")) {
            sql  = String.format(
                    "SELECT COUNT(*) AS record_count FROM %s LIMIT 1;", firstTable);
            expl = "Returns aggregate statistics from " + firstTable;
        } else if (q.contains("recent") || q.contains("latest") || q.contains("last")) {
            sql  = String.format(
                    "SELECT * FROM %s ORDER BY id DESC LIMIT 20;", firstTable);
            expl = "Returns the 20 most recent records from " + firstTable;
        } else {
            sql  = String.format("SELECT * FROM %s LIMIT 50;", firstTable);
            expl = "Returns up to 50 records from " + firstTable +
                   " — set OPENAI_API_KEY for precise AI-generated queries";
        }

        log.info("Mock NL→SQL: '{}' → '{}'", question, sql);
        return new NlToSqlResult(sql, expl, 0, false);
    }

    private String extractFirstTable(String schemaContext) {
        if (schemaContext == null) return "records";
        for (String line : schemaContext.split("\n")) {
            if (line.startsWith("Table: ")) {
                String rest = line.substring(7);
                int    paren = rest.indexOf('(');
                return paren > 0 ? rest.substring(0, paren).trim() : rest.trim();
            }
        }
        return "records";
    }

    private String extractSqlFromText(String text) {
        // Try to pull out a SELECT statement if the model returned prose
        int start = text.toUpperCase().indexOf("SELECT");
        if (start < 0) return "SELECT 1;";
        int end = text.indexOf(';', start);
        return end > 0 ? text.substring(start, end + 1) : text.substring(start);
    }

    public boolean isConfigured() {
        return props.getOpenaiApiKey() != null && !props.getOpenaiApiKey().trim().isEmpty();
    }
}
