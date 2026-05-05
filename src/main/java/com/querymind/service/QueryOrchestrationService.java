package com.querymind.service;

import com.querymind.entity.QueryLogEntity;
import com.querymind.entity.TenantEntity;
import com.querymind.exception.ResourceNotFoundException;
import com.querymind.model.*;
import com.querymind.repository.QueryLogRepository;
import com.querymind.repository.TenantRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Orchestrates the full NL→SQL pipeline:
 *
 *   1. Resolve tenant + fetch schema context
 *   2. NlToSqlService → generate SQL from the question
 *   3. SqlSafetyValidator → reject any non-SELECT SQL
 *   4. SqlExecutionService → run against tenant DB, collect rows
 *   5. SummaryService → generate plain-English result summary
 *   6. Persist QueryLogEntity (immutable audit record)
 *   7. Return QueryResponse
 *
 * Every step's outcome (including errors) is persisted in query_logs
 * for debugging, feedback collection, and token-usage analytics.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QueryOrchestrationService {

    private final TenantService         tenantService;
    private final TenantRepository      tenantRepo;
    private final NlToSqlService        nlToSql;
    private final SqlSafetyValidator    safetyValidator;
    private final SqlExecutionService   sqlExecution;
    private final SummaryService        summaryService;
    private final QueryLogRepository    queryLogRepo;

    @Transactional
    public QueryResponse query(QueryRequest req, String executedBy) {
        long startMs = System.currentTimeMillis();
        TenantEntity tenant = tenantService.getActiveOrThrow(req.getTenantId());

        // Ensure schema cache is populated
        String schemaContext = tenant.getSchemaCache();
        if (schemaContext == null || schemaContext.trim().isEmpty()) {
            tenantService.refreshSchemaCache(req.getTenantId());
            tenant = tenantService.getActiveOrThrow(req.getTenantId());
            schemaContext = tenant.getSchemaCache();
        }

        // ── Step 1: NL → SQL ───────────────────────────────────────────────
        NlToSqlService.NlToSqlResult nlResult;
        try {
            nlResult = nlToSql.convert(req.getQuestion(), schemaContext, req.getTableHint());
        } catch (Exception e) {
            return persistAndReturn(buildErrorLog(req, executedBy, "NL→SQL failed: " + e.getMessage(),
                    startMs), req, null, null, 0, false, 0);
        }

        // ── Step 2: Safety validation ──────────────────────────────────────
        SqlSafetyValidator.ValidationResult safety = safetyValidator.validate(nlResult.sql);
        if (!safety.valid) {
            log.warn("Safety validation failed for tenant={}: {}", req.getTenantId(), safety.reason);
            return persistAndReturn(buildErrorLog(req, executedBy, "Safety: " + safety.reason,
                    startMs), req, nlResult.sql, null, nlResult.tokensUsed, nlResult.aiGenerated, 0);
        }

        // ── Step 3: Execute ────────────────────────────────────────────────
        List<Map<String, Object>> rows;
        try {
            rows = sqlExecution.execute(tenant, nlResult.sql);
        } catch (Exception e) {
            log.error("SQL execution failed for tenant={}: {}", req.getTenantId(), e.getMessage());
            return persistAndReturn(buildErrorLog(req, executedBy, "Execution: " + e.getMessage(),
                    startMs), req, nlResult.sql, null, nlResult.tokensUsed, nlResult.aiGenerated, 0);
        }

        // ── Step 4: Summarise ──────────────────────────────────────────────
        String summary = summaryService.summarize(req.getQuestion(), rows, nlResult.explanation);

        // ── Step 5: Increment tenant query counter ─────────────────────────
        tenantRepo.incrementQueryCount(req.getTenantId(), Instant.now());

        long latencyMs = System.currentTimeMillis() - startMs;

        // ── Step 6: Persist success log ────────────────────────────────────
        QueryLogEntity log = QueryLogEntity.builder()
                .tenantId(req.getTenantId())
                .question(req.getQuestion())
                .generatedSql(nlResult.sql)
                .rowCount(rows.size())
                .successful(true)
                .tokensUsed(nlResult.tokensUsed)
                .latencyMs(latencyMs)
                .aiGenerated(nlResult.aiGenerated)
                .executedBy(executedBy)
                .executedAt(Instant.now())
                .build();
        QueryLogEntity saved = queryLogRepo.save(log);

        return QueryResponse.builder()
                .queryId(saved.getId())
                .tenantId(req.getTenantId())
                .question(req.getQuestion())
                .generatedSql(req.isIncludeSql() ? nlResult.sql : null)
                .rows(rows)
                .rowCount(rows.size())
                .summary(summary)
                .aiGenerated(nlResult.aiGenerated)
                .tokensUsed(nlResult.tokensUsed)
                .latencyMs(latencyMs)
                .executedAt(Instant.now())
                .build();
    }

    @Transactional
    public void submitFeedback(Long queryId, FeedbackRequest feedback) {
        QueryLogEntity entity = queryLogRepo.findById(queryId)
                .orElseThrow(() -> new ResourceNotFoundException("Query log not found: " + queryId));
        entity.setFeedbackPositive(feedback.isPositive());
        entity.setFeedbackComment(feedback.getComment());
        queryLogRepo.save(entity);
    }

    @Transactional(readOnly = true)
    public Page<QueryHistoryResponse> history(String tenantId, Pageable pageable) {
        Page<QueryLogEntity> page = tenantId != null
                ? queryLogRepo.findByTenantIdOrderByExecutedAtDesc(tenantId, pageable)
                : queryLogRepo.findAllByOrderByExecutedAtDesc(pageable);
        return page.map(this::toHistoryResponse);
    }

    @Transactional(readOnly = true)
    public QueryHistoryResponse getLog(Long id) {
        return queryLogRepo.findById(id)
                .map(this::toHistoryResponse)
                .orElseThrow(() -> new ResourceNotFoundException("Query log not found: " + id));
    }

    // ── Private helpers ─────────────────────────────────────────────────────

    private QueryResponse persistAndReturn(QueryLogEntity logEntity, QueryRequest req,
            String sql, List<Map<String, Object>> rows, int tokens,
            boolean aiGenerated, int rowCount) {
        QueryLogEntity saved = queryLogRepo.save(logEntity);
        long latencyMs = saved.getLatencyMs();
        return QueryResponse.builder()
                .queryId(saved.getId())
                .tenantId(req.getTenantId())
                .question(req.getQuestion())
                .generatedSql(req.isIncludeSql() ? sql : null)
                .rows(rows != null ? rows : java.util.Collections.emptyList())
                .rowCount(rowCount)
                .summary(saved.getErrorMessage() != null
                        ? "Query failed: " + saved.getErrorMessage()
                        : "No results")
                .aiGenerated(aiGenerated)
                .tokensUsed(tokens)
                .latencyMs(latencyMs)
                .executedAt(Instant.now())
                .build();
    }

    private QueryLogEntity buildErrorLog(QueryRequest req, String executedBy,
                                          String error, long startMs) {
        return QueryLogEntity.builder()
                .tenantId(req.getTenantId())
                .question(req.getQuestion())
                .successful(false)
                .errorMessage(error)
                .latencyMs(System.currentTimeMillis() - startMs)
                .executedBy(executedBy)
                .executedAt(Instant.now())
                .build();
    }

    private QueryHistoryResponse toHistoryResponse(QueryLogEntity e) {
        return QueryHistoryResponse.builder()
                .queryId(e.getId())
                .tenantId(e.getTenantId())
                .question(e.getQuestion())
                .generatedSql(e.getGeneratedSql())
                .rowCount(e.getRowCount())
                .successful(e.isSuccessful())
                .errorMessage(e.getErrorMessage())
                .tokensUsed(e.getTokensUsed())
                .latencyMs(e.getLatencyMs())
                .feedbackPositive(e.getFeedbackPositive() != null && e.getFeedbackPositive())
                .executedAt(e.getExecutedAt())
                .build();
    }
}
