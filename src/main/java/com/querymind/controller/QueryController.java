package com.querymind.controller;

import com.querymind.model.*;
import com.querymind.service.QueryOrchestrationService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import javax.validation.Valid;

@RestController
@RequestMapping("/api/query")
@RequiredArgsConstructor
public class QueryController {

    private final QueryOrchestrationService orchestration;

    /**
     * POST /api/query
     * Submit a natural-language question — returns SQL, result rows, and a plain-English summary.
     *
     * Example body:
     * {
     *   "tenantId": "acme-corp",
     *   "question": "Show me the top 5 customers by total revenue last quarter",
     *   "includeSql": true
     * }
     */
    @PostMapping
    public ResponseEntity<ApiResponse<QueryResponse>> query(
            @Valid @RequestBody QueryRequest req,
            Authentication auth) {
        String user = auth != null ? auth.getName() : "anonymous";
        QueryResponse result = orchestration.query(req, user);
        return ResponseEntity.ok(ApiResponse.ok(result));
    }

    /**
     * POST /api/query/{id}/feedback
     * Submit thumbs up/down feedback for a query result.
     */
    @PostMapping("/{id}/feedback")
    public ResponseEntity<ApiResponse<Void>> feedback(
            @PathVariable Long id,
            @RequestBody FeedbackRequest feedback) {
        orchestration.submitFeedback(id, feedback);
        return ResponseEntity.ok(ApiResponse.ok("Feedback recorded", null));
    }

    /**
     * GET /api/query/history?tenantId=acme-corp&page=0&size=20
     * Lists query history, optionally filtered by tenant.
     */
    @GetMapping("/history")
    public ResponseEntity<ApiResponse<Page<QueryHistoryResponse>>> history(
            @RequestParam(required = false) String tenantId,
            @RequestParam(defaultValue = "0")  int page,
            @RequestParam(defaultValue = "20") int size) {
        Page<QueryHistoryResponse> result = orchestration.history(
                tenantId, PageRequest.of(page, Math.min(size, 100),
                Sort.by(Sort.Direction.DESC, "executedAt")));
        return ResponseEntity.ok(ApiResponse.ok(result));
    }

    /**
     * GET /api/query/history/{id}
     * Retrieve a single query log entry with full SQL and error details.
     */
    @GetMapping("/history/{id}")
    public ResponseEntity<ApiResponse<QueryHistoryResponse>> getLog(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok(orchestration.getLog(id)));
    }
}
