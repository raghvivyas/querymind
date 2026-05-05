package com.querymind.repository;

import com.querymind.entity.QueryLogEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;

@Repository
public interface QueryLogRepository extends JpaRepository<QueryLogEntity, Long> {

    Page<QueryLogEntity> findByTenantIdOrderByExecutedAtDesc(String tenantId, Pageable pageable);

    Page<QueryLogEntity> findAllByOrderByExecutedAtDesc(Pageable pageable);

    long countByTenantIdAndSuccessfulTrue(String tenantId);

    long countByTenantIdAndSuccessfulFalse(String tenantId);

    @Query("SELECT AVG(q.latencyMs) FROM QueryLogEntity q WHERE q.tenantId = :tenantId AND q.successful = true")
    BigDecimal avgLatencyByTenant(@Param("tenantId") String tenantId);

    @Query("SELECT AVG(q.tokensUsed) FROM QueryLogEntity q WHERE q.tenantId = :tenantId")
    BigDecimal avgTokensByTenant(@Param("tenantId") String tenantId);

    long countByFeedbackPositiveTrue();

    long countByFeedbackPositiveFalse();
}
