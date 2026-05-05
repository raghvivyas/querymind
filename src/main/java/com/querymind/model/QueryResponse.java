package com.querymind.model;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class QueryResponse {

    private Long   queryId;
    private String tenantId;
    private String question;

    /** Generated SQL (only populated when includeSql=true or for admin) */
    private String generatedSql;

    /** The actual result rows as a list of column→value maps */
    private List<Map<String, Object>> rows;

    /** Number of rows returned */
    private int rowCount;

    /** Plain-English summary of what the results show */
    private String summary;

    /** Whether the AI generated the SQL or the mock was used */
    private boolean aiGenerated;

    /** OpenAI tokens consumed (input + output) */
    private int tokensUsed;

    /** End-to-end latency in milliseconds */
    private long latencyMs;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant executedAt;
}
