package com.querymind.model;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class TenantResponse {
    private String  tenantId;
    private String  name;
    private boolean active;
    private int     tableCount;
    private long    totalQueries;
    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant registeredAt;
    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant lastQueryAt;
    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant schemaLastRefreshedAt;
}
