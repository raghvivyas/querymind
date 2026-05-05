package com.querymind.service;

import com.querymind.model.SchemaInfo;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.sql.*;
import java.util.*;

/**
 * Connects to a tenant's database and introspects its schema.
 *
 * Uses JDBC DatabaseMetaData — no ORM, no reflection — to extract:
 *   - Table names and estimated row counts
 *   - Column names, data types, nullability
 *   - Primary key columns
 *   - Foreign key relationships
 *
 * The introspected schema is serialised into a compact text format
 * (the "schema context") that is sent to the LLM as part of the prompt.
 * Compact format saves tokens and keeps costs low.
 *
 * Example schema context (sent to GPT-4):
 *   Table: orders (id PK, customer_id FK->customers, total NUMERIC, created_at TIMESTAMP)
 *   Table: customers (id PK, name VARCHAR, email VARCHAR, country VARCHAR)
 *   Table: order_items (id PK, order_id FK->orders, product_id FK->products, qty INT, price NUMERIC)
 */
@Slf4j
@Service
public class SchemaIntrospectionService {

    private static final int MAX_TABLES = 50;   // cap to avoid prompt overflow

    /**
     * Connects to the given JDBC URL and introspects the schema.
     * The connection is opened and closed within this method — we do not
     * maintain persistent connections to tenant databases.
     */
    public SchemaInfo introspect(String jdbcUrl, String username, String password) throws SQLException {
        log.info("Introspecting schema: {}", maskJdbcUrl(jdbcUrl));

        try (Connection conn = DriverManager.getConnection(jdbcUrl, username, password)) {
            DatabaseMetaData meta   = conn.getMetaData();
            String           schema = inferSchema(conn);

            List<SchemaInfo.TableInfo> tables = new ArrayList<>();
            Set<String> primaryKeys = new HashSet<>();

            // ── Get all user tables ─────────────────────────────────────────
            try (ResultSet rs = meta.getTables(null, schema, null, new String[]{"TABLE"})) {
                int tableCount = 0;
                while (rs.next() && tableCount < MAX_TABLES) {
                    String tableName = rs.getString("TABLE_NAME");
                    tables.add(buildTableInfo(conn, meta, schema, tableName));
                    tableCount++;
                }
            }

            int totalColumns = tables.stream()
                    .mapToInt(t -> t.getColumns().size())
                    .sum();

            String context = buildSchemaContext(tables);

            return SchemaInfo.builder()
                    .tenantId(null)   // set by caller
                    .tables(tables)
                    .totalColumns(totalColumns)
                    .schemaContext(context)
                    .build();
        }
    }

    // ── Private helpers ────────────────────────────────────────────────────

    private SchemaInfo.TableInfo buildTableInfo(Connection conn, DatabaseMetaData meta,
                                                 String schema, String tableName) {
        List<SchemaInfo.ColumnInfo> columns = new ArrayList<>();

        // Primary keys
        Set<String> pkCols = new HashSet<>();
        try (ResultSet pk = meta.getPrimaryKeys(null, schema, tableName)) {
            while (pk.next()) pkCols.add(pk.getString("COLUMN_NAME"));
        } catch (SQLException e) { /* skip */ }

        // Foreign keys
        Map<String, String> fkMap = new HashMap<>();
        try (ResultSet fk = meta.getImportedKeys(null, schema, tableName)) {
            while (fk.next()) {
                fkMap.put(fk.getString("FKCOLUMN_NAME"), fk.getString("PKTABLE_NAME"));
            }
        } catch (SQLException e) { /* skip */ }

        // Columns
        try (ResultSet cols = meta.getColumns(null, schema, tableName, null)) {
            while (cols.next()) {
                String colName = cols.getString("COLUMN_NAME");
                columns.add(SchemaInfo.ColumnInfo.builder()
                        .columnName(colName)
                        .dataType(cols.getString("TYPE_NAME"))
                        .nullable(cols.getInt("NULLABLE") == DatabaseMetaData.columnNullable)
                        .primaryKey(pkCols.contains(colName))
                        .foreignKey(fkMap.containsKey(colName))
                        .referencedTable(fkMap.get(colName))
                        .build());
            }
        } catch (SQLException e) { /* skip */ }

        long rowCount = estimateRowCount(conn, tableName);

        return SchemaInfo.TableInfo.builder()
                .tableName(tableName)
                .columns(columns)
                .estimatedRowCount(rowCount)
                .build();
    }

    /**
     * Builds a compact single-line representation per table.
     * Keeps the token footprint manageable for large schemas.
     */
    public String buildSchemaContext(List<SchemaInfo.TableInfo> tables) {
        StringBuilder sb = new StringBuilder();
        sb.append("DATABASE SCHEMA:\n");
        for (SchemaInfo.TableInfo t : tables) {
            sb.append("Table: ").append(t.getTableName()).append(" (");
            List<String> cols = new ArrayList<>();
            for (SchemaInfo.ColumnInfo c : t.getColumns()) {
                StringBuilder col = new StringBuilder(c.getColumnName())
                        .append(" ").append(simplifyType(c.getDataType()));
                if (c.isPrimaryKey()) col.append(" PK");
                if (c.isForeignKey()) col.append(" FK->").append(c.getReferencedTable());
                if (!c.isNullable() && !c.isPrimaryKey()) col.append(" NOT NULL");
                cols.add(col.toString());
            }
            sb.append(String.join(", ", cols)).append(")\n");
        }
        return sb.toString();
    }

    private long estimateRowCount(Connection conn, String tableName) {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM \"" + tableName + "\"")) {
            return rs.next() ? rs.getLong(1) : 0L;
        } catch (SQLException e) {
            return -1L;
        }
    }

    private String inferSchema(Connection conn) {
        try {
            String schema = conn.getSchema();
            return (schema != null && !schema.isEmpty()) ? schema : "public";
        } catch (SQLException e) {
            return "public";
        }
    }

    private String simplifyType(String jdbcType) {
        if (jdbcType == null) return "TEXT";
        String t = jdbcType.toUpperCase();
        if (t.contains("INT"))       return "INT";
        if (t.contains("VARCHAR") || t.contains("TEXT") || t.contains("CHAR")) return "VARCHAR";
        if (t.contains("NUMERIC") || t.contains("DECIMAL")) return "NUMERIC";
        if (t.contains("TIMESTAMP") || t.contains("DATE")) return "TIMESTAMP";
        if (t.contains("BOOL"))      return "BOOL";
        if (t.contains("FLOAT") || t.contains("DOUBLE") || t.contains("REAL")) return "FLOAT";
        return t.length() > 10 ? t.substring(0, 10) : t;
    }

    /** Masks credentials from JDBC URL for safe logging */
    private String maskJdbcUrl(String url) {
        return url.replaceAll("password=[^&]+", "password=***")
                  .replaceAll(":[^:@/]+@", ":***@");
    }
}
