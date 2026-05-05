package com.querymind.controller;

import com.querymind.model.*;
import com.querymind.service.TenantService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import javax.validation.Valid;
import java.util.List;

@RestController
@RequestMapping("/api/tenants")
@RequiredArgsConstructor
public class TenantController {

    private final TenantService tenantService;

    /**
     * POST /api/tenants
     * Register a new tenant by providing their DB connection details.
     * The connection is verified before saving; credentials are encrypted at rest.
     */
    @PostMapping
    public ResponseEntity<ApiResponse<TenantResponse>> register(
            @Valid @RequestBody TenantRegisterRequest req) {
        TenantResponse resp = tenantService.register(req);
        return ResponseEntity.ok(ApiResponse.ok("Tenant registered successfully", resp));
    }

    /**
     * GET /api/tenants
     * List all registered tenants (admin view).
     */
    @GetMapping
    public ResponseEntity<ApiResponse<List<TenantResponse>>> listAll() {
        return ResponseEntity.ok(ApiResponse.ok(tenantService.listAll()));
    }

    /**
     * GET /api/tenants/{tenantId}/schema
     * View the live schema for a tenant (fresh introspection, not cached).
     */
    @GetMapping("/{tenantId}/schema")
    public ResponseEntity<ApiResponse<SchemaInfo>> getSchema(@PathVariable String tenantId) {
        return ResponseEntity.ok(ApiResponse.ok(tenantService.getSchema(tenantId)));
    }

    /**
     * POST /api/tenants/{tenantId}/refresh-schema
     * Force a schema cache refresh (e.g., after DDL changes on the tenant DB).
     */
    @PostMapping("/{tenantId}/refresh-schema")
    public ResponseEntity<ApiResponse<Void>> refreshSchema(@PathVariable String tenantId) {
        tenantService.refreshSchemaCache(tenantId);
        return ResponseEntity.ok(ApiResponse.ok("Schema refreshed", null));
    }
}
