package com.querymind.service;

import com.querymind.entity.TenantEntity;
import com.querymind.exception.ResourceNotFoundException;
import com.querymind.model.*;
import com.querymind.repository.QueryLogRepository;
import com.querymind.repository.TenantRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class TenantService {

    private final TenantRepository         tenantRepo;
    private final QueryLogRepository       queryLogRepo;
    private final EncryptionService        encryption;
    private final SchemaIntrospectionService schemaService;

    @Transactional
    public TenantResponse register(TenantRegisterRequest req) {
        if (tenantRepo.existsById(req.getTenantId())) {
            throw new IllegalArgumentException("Tenant ID '" + req.getTenantId() + "' already exists");
        }

        // Verify the connection works before saving
        try {
            schemaService.introspect(req.getJdbcUrl(), req.getDbUsername(), req.getDbPassword());
        } catch (SQLException e) {
            throw new IllegalArgumentException(
                    "Cannot connect to the provided database: " + e.getMessage());
        }

        TenantEntity entity = TenantEntity.builder()
                .tenantId(req.getTenantId())
                .name(req.getName())
                .jdbcUrlEnc(encryption.encrypt(req.getJdbcUrl()))
                .dbUsernameEnc(encryption.encrypt(req.getDbUsername()))
                .dbPasswordEnc(encryption.encrypt(req.getDbPassword()))
                .active(true)
                .build();

        entity = tenantRepo.save(entity);

        // Run initial schema cache build
        refreshSchemaCache(entity.getTenantId());

        log.info("Registered new tenant: {}", req.getTenantId());
        return toResponse(entity);
    }

    @Transactional(readOnly = true)
    public TenantEntity getActiveOrThrow(String tenantId) {
        return tenantRepo.findByTenantIdAndActiveTrue(tenantId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Tenant not found or inactive: " + tenantId));
    }

    @Transactional(readOnly = true)
    public List<TenantResponse> listAll() {
        return tenantRepo.findAll().stream().map(this::toResponse).collect(Collectors.toList());
    }

    @Transactional
    public void refreshSchemaCache(String tenantId) {
        TenantEntity tenant = getActiveOrThrow(tenantId);
        try {
            String jdbcUrl  = encryption.decrypt(tenant.getJdbcUrlEnc());
            String username = encryption.decrypt(tenant.getDbUsernameEnc());
            String password = encryption.decrypt(tenant.getDbPasswordEnc());

            SchemaInfo schema = schemaService.introspect(jdbcUrl, username, password);
            tenantRepo.updateSchemaCache(
                    tenantId, schema.getSchemaContext(),
                    schema.getTables().size(), Instant.now());

            log.info("Schema cache refreshed for tenant={} tables={}",
                    tenantId, schema.getTables().size());
        } catch (SQLException e) {
            log.error("Schema refresh failed for tenant={}: {}", tenantId, e.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public SchemaInfo getSchema(String tenantId) {
        TenantEntity tenant = getActiveOrThrow(tenantId);
        try {
            String jdbcUrl  = encryption.decrypt(tenant.getJdbcUrlEnc());
            String username = encryption.decrypt(tenant.getDbUsernameEnc());
            String password = encryption.decrypt(tenant.getDbPasswordEnc());
            SchemaInfo info = schemaService.introspect(jdbcUrl, username, password);
            info.setTenantId(tenantId);
            return info;
        } catch (SQLException e) {
            throw new RuntimeException("Could not introspect schema: " + e.getMessage());
        }
    }

    private TenantResponse toResponse(TenantEntity e) {
        return TenantResponse.builder()
                .tenantId(e.getTenantId())
                .name(e.getName())
                .active(e.isActive())
                .tableCount(e.getTableCount())
                .totalQueries(e.getTotalQueries())
                .registeredAt(e.getRegisteredAt())
                .lastQueryAt(e.getLastQueryAt())
                .schemaLastRefreshedAt(e.getSchemaLastRefreshedAt())
                .build();
    }
}
