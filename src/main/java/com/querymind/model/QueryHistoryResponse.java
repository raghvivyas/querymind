package com.querymind.model;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class QueryHistoryResponse {
    private Long    queryId;
    private String  tenantId;
    private String  question;
    private String  generatedSql;
    private int     rowCount;
    private boolean successful;
    private String  errorMessage;
    private int     tokensUsed;
    private long    latencyMs;
    private boolean feedbackPositive;
    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant executedAt;
}
