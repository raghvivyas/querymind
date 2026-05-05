package com.querymind.service;

import com.querymind.model.SchemaInfo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThat;

class SchemaIntrospectionServiceTest {

    private SchemaIntrospectionService service;

    @BeforeEach void setUp() { service = new SchemaIntrospectionService(); }

    @Test void buildContext_singleTable_correctFormat() {
        SchemaInfo.TableInfo t = SchemaInfo.TableInfo.builder()
                .tableName("orders")
                .columns(Arrays.asList(
                    SchemaInfo.ColumnInfo.builder().columnName("id").dataType("int4").primaryKey(true).nullable(false).build(),
                    SchemaInfo.ColumnInfo.builder().columnName("total").dataType("numeric").primaryKey(false).nullable(true).build()
                )).build();
        String ctx = service.buildSchemaContext(Collections.singletonList(t));
        assertThat(ctx).contains("Table: orders").contains("PK").contains("total");
    }

    @Test void buildContext_foreignKey_showsRef() {
        SchemaInfo.ColumnInfo fk = SchemaInfo.ColumnInfo.builder()
                .columnName("customer_id").dataType("int4").foreignKey(true).referencedTable("customers").build();
        SchemaInfo.TableInfo t = SchemaInfo.TableInfo.builder()
                .tableName("orders").columns(Collections.singletonList(fk)).build();
        assertThat(service.buildSchemaContext(Collections.singletonList(t))).contains("FK->customers");
    }

    @Test void buildContext_empty_returnsHeader() {
        assertThat(service.buildSchemaContext(Collections.emptyList())).contains("DATABASE SCHEMA");
    }
}
