package com.querymind.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import javax.persistence.*;
import java.time.Instant;

/**
 * Represents a registered tenant — a company or team that has connected
 * their own PostgreSQL database to QueryMind.
 *
 * jdbcUrl, dbUsername, dbPassword are stored AES-encrypted at rest using
 * Jasypt. The encryption key is supplied via the JASYPT_ENCRYPTOR_PASSWORD
 * environment variable and never stored in the database.
 */
@Entity
@Table(name = "tenants")
@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class TenantEntity {

    @Id
    @Column(name = "tenant_id", length = 40)
    private String tenantId;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    /** AES-encrypted JDBC connection string */
    @Column(name = "jdbc_url_enc", nullable = false, columnDefinition = "TEXT")
    private String jdbcUrlEnc;

    /** AES-encrypted database username */
    @Column(name = "db_username_enc", nullable = false, length = 255)
    private String dbUsernameEnc;

    /** AES-encrypted database password */
    @Column(name = "db_password_enc", nullable = false, columnDefinition = "TEXT")
    private String dbPasswordEnc;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "table_count")
    private int tableCount;

    @Column(name = "total_queries")
    private long totalQueries;

    /**
     * Cached compact schema context string (table+column names) sent to the LLM.
     * Refreshed by the SchemaRefreshScheduler every N hours.
     */
    @Column(name = "schema_cache", columnDefinition = "TEXT")
    private String schemaCache;

    @Column(name = "schema_last_refreshed_at")
    private Instant schemaLastRefreshedAt;

    @Column(name = "last_query_at")
    private Instant lastQueryAt;

    @Column(name = "registered_at")
    private Instant registeredAt;

    @Column(name = "created_at")
    private Instant createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt    = Instant.now();
        registeredAt = Instant.now();
    }
}
