package com.querymind.scheduler;

import com.querymind.config.AppProperties;
import com.querymind.entity.TenantEntity;
import com.querymind.repository.TenantRepository;
import com.querymind.service.TenantService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Periodically refreshes the schema cache for all active tenants.
 * Runs every hour; only re-introspects tenants whose cache is older than
 * the configured schemaRefreshHours threshold.
 *
 * Why a scheduler instead of per-query refresh?
 *   Schema rarely changes during a workday. Re-introspecting on every query
 *   would add 20–100 ms of JDBC overhead. The scheduler keeps the cache
 *   current without impacting query latency.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SchemaRefreshScheduler {

    private final TenantRepository tenantRepo;
    private final TenantService    tenantService;
    private final AppProperties    props;

    @Scheduled(fixedDelay = 3_600_000)  // every hour
    public void refreshStaleSchemas() {
        List<TenantEntity> active = tenantRepo.findByActiveTrue();
        Instant staleThreshold   = Instant.now().minus(props.getSchemaRefreshHours(), ChronoUnit.HOURS);

        for (TenantEntity tenant : active) {
            if (tenant.getSchemaLastRefreshedAt() == null ||
                tenant.getSchemaLastRefreshedAt().isBefore(staleThreshold)) {
                try {
                    tenantService.refreshSchemaCache(tenant.getTenantId());
                    log.info("Auto-refreshed schema for tenant={}", tenant.getTenantId());
                } catch (Exception e) {
                    log.error("Auto-refresh failed for tenant={}: {}",
                            tenant.getTenantId(), e.getMessage());
                }
            }
        }
    }
}
