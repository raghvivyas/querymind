package com.querymind.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class SchemaInfo {
    private String             tenantId;
    private List<TableInfo>    tables;
    private int                totalColumns;
    private String             schemaContext;   // compact text representation sent to the LLM

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class TableInfo {
        private String             tableName;
        private List<ColumnInfo>   columns;
        private long               estimatedRowCount;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class ColumnInfo {
        private String  columnName;
        private String  dataType;
        private boolean nullable;
        private boolean primaryKey;
        private boolean foreignKey;
        private String  referencedTable;
    }
}
