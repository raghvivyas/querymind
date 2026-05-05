package com.querymind.repository;

import com.querymind.entity.TenantEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface TenantRepository extends JpaRepository<TenantEntity, String> {

    List<TenantEntity> findByActiveTrue();

    Optional<TenantEntity> findByTenantIdAndActiveTrue(String tenantId);

    @Modifying @Transactional
    @Query("UPDATE TenantEntity t SET t.totalQueries = t.totalQueries + 1, t.lastQueryAt = :now WHERE t.tenantId = :tenantId")
    void incrementQueryCount(@Param("tenantId") String tenantId, @Param("now") Instant now);

    @Modifying @Transactional
    @Query("UPDATE TenantEntity t SET t.schemaCache = :cache, t.tableCount = :count, t.schemaLastRefreshedAt = :now WHERE t.tenantId = :tenantId")
    void updateSchemaCache(@Param("tenantId") String tenantId, @Param("cache") String cache,
                           @Param("count") int count, @Param("now") Instant now);
}
