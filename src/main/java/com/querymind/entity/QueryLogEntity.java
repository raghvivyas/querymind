package com.querymind.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import javax.persistence.*;
import java.time.Instant;

/**
 * Immutable log of every query execution.
 * Stores: the NL question, the generated SQL, execution outcome,
 * token usage, latency, and optional feedback.
 */
@Entity
@Table(name = "query_logs",
       indexes = {
           @Index(name = "idx_qlog_tenant_time", columnList = "tenant_id,executed_at DESC"),
           @Index(name = "idx_qlog_executed_at", columnList = "executed_at DESC")
       })
@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class QueryLogEntity {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 40)
    private String tenantId;

    @Column(name = "question", nullable = false, columnDefinition = "TEXT")
    private String question;

    @Column(name = "generated_sql", columnDefinition = "TEXT")
    private String generatedSql;

    @Column(name = "row_count")
    private int rowCount;

    @Column(name = "successful", nullable = false)
    private boolean successful;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "tokens_used")
    private int tokensUsed;

    @Column(name = "latency_ms")
    private long latencyMs;

    @Column(name = "ai_generated")
    private boolean aiGenerated;

    /** User feedback: true=thumbs up, false=thumbs down, null=no feedback */
    @Column(name = "feedback_positive")
    private Boolean feedbackPositive;

    @Column(name = "feedback_comment", columnDefinition = "TEXT")
    private String feedbackComment;

    @Column(name = "executed_by", length = 50)
    private String executedBy;

    @Column(name = "executed_at")
    private Instant executedAt;

    @Column(name = "created_at")
    private Instant createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt  = Instant.now();
        executedAt = Instant.now();
    }
}
