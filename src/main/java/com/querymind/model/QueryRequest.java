package com.querymind.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class QueryRequest {

    /** The tenant whose database to query */
    @NotBlank(message = "tenantId is required")
    private String tenantId;

    /** The natural language question */
    @NotBlank(message = "question is required")
    @Size(max = 1000, message = "Question must not exceed 1000 characters")
    private String question;

    /**
     * Optional: caller can hint what tables are relevant.
     * Helps the model focus and reduces token usage on large schemas.
     */
    private String tableHint;

    /** If true, include the raw SQL in the response (useful for debugging) */
    private boolean includeSql;
}
