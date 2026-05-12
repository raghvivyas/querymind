package com.querymind.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.querymind.config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.*;

/**
 * Generates a plain-English summary of query results using GPT-3.5-turbo
 * (cheaper than GPT-4 since summaries don't need high reasoning quality).
 *
 * Falls back to a simple template-based summary when AI is unavailable.
 */
@Slf4j
@Service
public class SummaryService {

    private final AppProperties props;
    private final RestTemplate  restTemplate;
    private final ObjectMapper  objectMapper;

    public SummaryService(AppProperties props,
                          @Qualifier("openAiRestTemplate") RestTemplate restTemplate,
                          ObjectMapper objectMapper) {
        this.props = props; this.restTemplate = restTemplate; this.objectMapper = objectMapper;
    }

    /**
     * Generates a 1–2 sentence summary of what the query results show.
     * Uses gpt-3.5-turbo (not gpt-4) to keep summary costs minimal.
     */
    public String summarize(String question, List<Map<String, Object>> rows, String explanation) {
        if (rows == null || rows.isEmpty()) {
            return "The query returned no results.";
        }
        if (!isConfigured()) {
            return buildFallbackSummary(question, rows, explanation);
        }
        try {
            return callOpenAi(question, rows, explanation);
        } catch (Exception e) {
            log.warn("Summary AI call failed: {}. Using fallback.", e.getMessage());
            return buildFallbackSummary(question, rows, explanation);
        }
    }

    // ── Private helpers ─────────────────────────────────────────────────────

    private String callOpenAi(String question, List<Map<String, Object>> rows,
                               String explanation) throws Exception {
        // Send only first 5 rows to keep token cost minimal
        List<Map<String, Object>> sample = rows.size() > 5 ? rows.subList(0, 5) : rows;
        String rowsJson = objectMapper.writeValueAsString(sample);

        String prompt = String.format(
            "Question: %s\nSQL explanation: %s\nFirst %d of %d result rows: %s\n\n" +
            "Write a single clear sentence (max 30 words) summarising what these results show. " +
            "Include specific numbers where they appear in the data. Do not repeat the question.",
            question, explanation, sample.size(), rows.size(), rowsJson);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model",       "gpt-3.5-turbo");
        body.put("max_tokens",  80);
        body.put("temperature", 0.3);
        Map<String, String> userMsg = new LinkedHashMap<>();
        userMsg.put("role",    "user");
        userMsg.put("content", prompt);
        body.put("messages", Collections.singletonList(userMsg));

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(props.getOpenaiApiKey());

        ResponseEntity<String> resp = restTemplate.postForEntity(
                props.getOpenaiBaseUrl() + "/chat/completions",
                new HttpEntity<>(body, headers), String.class);

        if (resp.getStatusCode() == HttpStatus.OK && resp.getBody() != null) {
            return objectMapper.readTree(resp.getBody())
                    .path("choices").path(0).path("message").path("content")
                    .asText("").trim();
        }
        return buildFallbackSummary(question, rows, explanation);
    }

    private String buildFallbackSummary(String question, List<Map<String, Object>> rows,
                                         String explanation) {
        int count = rows.size();
        if (count == 1 && rows.get(0).size() == 1) {
            // Single value result (COUNT, SUM, etc.)
            Object val = rows.get(0).values().iterator().next();
            return String.format("The query returned a single value: %s.", val);
        }
        return String.format(
                "Found %d record%s. %s",
                count, count == 1 ? "" : "s",
                explanation != null && !explanation.isEmpty() ? explanation : "");
    }

    private boolean isConfigured() {
        return props.getOpenaiApiKey() != null && !props.getOpenaiApiKey().trim().isEmpty();
    }
}
