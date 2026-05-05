package com.querymind.service;

import com.querymind.config.AppProperties;
import com.querymind.entity.TenantEntity;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.sql.*;
import java.util.*;

/**
 * Executes validated, read-only SQL against a tenant's database.
 *
 * Each execution opens a fresh JDBC connection, runs the query, collects
 * results as List<Map<String,Object>>, then closes the connection.
 *
 * Design choices:
 *   - No connection pooling per tenant: tenant databases are not always
 *     reachable and pooling idle connections wastes resources. If a tenant
 *     runs > 10 queries/minute we can add HikariCP per-tenant lazily.
 *   - FETCH_SIZE = 200: prevents OOM when a query returns millions of rows.
 *   - MAX_ROWS enforced both at JDBC level and in result truncation.
 *   - Column names are lower-cased for consistent JSON keys.
 *   - SQL query timeout = 30 seconds to prevent runaway aggregations.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SqlExecutionService {

    private static final int QUERY_TIMEOUT_SECS = 30;
    private static final int FETCH_SIZE         = 200;

    private final AppProperties      props;
    private final EncryptionService  encryption;

    public List<Map<String, Object>> execute(TenantEntity tenant, String sql) throws SQLException {
        String jdbcUrl  = encryption.decrypt(tenant.getJdbcUrlEnc());
        String username = encryption.decrypt(tenant.getDbUsernameEnc());
        String password = encryption.decrypt(tenant.getDbPasswordEnc());

        log.info("Executing query for tenant={} sql_preview='{}'",
                tenant.getTenantId(), preview(sql));

        try (Connection conn = DriverManager.getConnection(jdbcUrl, username, password);
             Statement  stmt = conn.createStatement()) {

            conn.setReadOnly(true);                    // enforce at JDBC level
            stmt.setQueryTimeout(QUERY_TIMEOUT_SECS);
            stmt.setFetchSize(FETCH_SIZE);
            stmt.setMaxRows(props.getMaxResultRows());

            try (ResultSet rs = stmt.executeQuery(sql)) {
                return collectResults(rs);
            }
        }
    }

    private List<Map<String, Object>> collectResults(ResultSet rs) throws SQLException {
        ResultSetMetaData  meta    = rs.getMetaData();
        int                cols    = meta.getColumnCount();
        List<String>       headers = new ArrayList<>(cols);

        for (int i = 1; i <= cols; i++) {
            headers.add(meta.getColumnLabel(i).toLowerCase());
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        int count = 0;
        while (rs.next() && count < props.getMaxResultRows()) {
            Map<String, Object> row = new LinkedHashMap<>();
            for (int i = 1; i <= cols; i++) {
                Object val = rs.getObject(i);
                // Convert java.sql.Timestamp to string for clean JSON serialisation
                if (val instanceof java.sql.Timestamp) {
                    val = ((java.sql.Timestamp) val).toInstant().toString();
                } else if (val instanceof java.sql.Date) {
                    val = val.toString();
                }
                row.put(headers.get(i - 1), val);
            }
            rows.add(row);
            count++;
        }
        return rows;
    }

    private String preview(String sql) {
        return sql.length() > 80 ? sql.substring(0, 80) + "..." : sql;
    }
}
