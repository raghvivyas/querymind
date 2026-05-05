package com.querymind.service;

import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Validates that a generated SQL string is a read-only SELECT statement.
 *
 * This is the second line of defence after the LLM prompt instruction.
 * It catches cases where the model generates valid but dangerous SQL,
 * or where an adversarial prompt injection attempt slips through.
 *
 * The validator uses a keyword denylist AND a structural allowlist:
 *   - ALLOW: queries that start with SELECT (after stripping comments/whitespace)
 *   - DENY:  any token matching a write/DDL keyword found anywhere in the query
 *
 * Known limitation: sophisticated SQL comment injection (e.g. "SELECT 1; --DROP")
 * is handled by stripping comments before checking. Semicolons that start a
 * second statement are also detected.
 */
@Service
public class SqlSafetyValidator {

    // These keywords must NEVER appear in a read-only query
    private static final List<String> DENIED_KEYWORDS = Arrays.asList(
            "INSERT", "UPDATE", "DELETE", "DROP", "ALTER", "TRUNCATE",
            "CREATE", "REPLACE", "MERGE", "UPSERT", "GRANT", "REVOKE",
            "EXEC", "EXECUTE", "CALL", "COPY", "IMPORT"
    );

    // Detect multiple statements (semicolons mid-query)
    private static final Pattern MULTI_STATEMENT = Pattern.compile(";[^'\"]*\\S");

    // Comment patterns to strip before analysis
    private static final Pattern LINE_COMMENT  = Pattern.compile("--[^\n]*");
    private static final Pattern BLOCK_COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);

    public static class ValidationResult {
        public final boolean valid;
        public final String  reason;
        public ValidationResult(boolean valid, String reason) {
            this.valid = valid; this.reason = reason;
        }
    }

    /**
     * Validates the SQL. Returns valid=true if it is a safe SELECT-only query.
     */
    public ValidationResult validate(String sql) {
        if (sql == null || sql.trim().isEmpty()) {
            return new ValidationResult(false, "Generated SQL is empty");
        }

        // Strip comments before analysis
        String stripped = BLOCK_COMMENT.matcher(sql).replaceAll(" ");
        stripped        = LINE_COMMENT.matcher(stripped).replaceAll(" ");
        String upper    = stripped.toUpperCase().trim();

        // Must start with SELECT
        if (!upper.startsWith("SELECT") && !upper.startsWith("WITH")) {
            return new ValidationResult(false,
                    "Only SELECT queries are allowed. Generated SQL starts with: " +
                    upper.substring(0, Math.min(upper.length(), 20)));
        }

        // Check for denied keywords (word-boundary match to avoid false positives
        // e.g. "selected" should not match "SELECT")
        for (String keyword : DENIED_KEYWORDS) {
            Pattern kw = Pattern.compile("\\b" + keyword + "\\b");
            if (kw.matcher(upper).find()) {
                return new ValidationResult(false,
                        "Query contains forbidden keyword: " + keyword);
            }
        }

        // Detect multi-statement injection ("SELECT 1; DROP TABLE ...")
        // Strip the trailing semicolon which is allowed, then check for more
        String withoutTrailingSemi = upper.replaceFirst(";\\s*$", "");
        if (MULTI_STATEMENT.matcher(withoutTrailingSemi).find()) {
            return new ValidationResult(false,
                    "Multiple statements detected — only single SELECT queries are allowed");
        }

        return new ValidationResult(true, null);
    }
}
