package com.querymind.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class SqlSafetyValidatorTest {

    private SqlSafetyValidator validator;

    @BeforeEach void setUp() { validator = new SqlSafetyValidator(); }

    @Test void simpleSelect_isValid()           { assertValid("SELECT * FROM orders;"); }
    @Test void selectWithJoin_isValid()         { assertValid("SELECT o.id, c.name FROM orders o JOIN customers c ON o.customer_id = c.id LIMIT 10;"); }
    @Test void selectWithAggregation_isValid()  { assertValid("SELECT COUNT(*), SUM(amount) FROM payments WHERE status = 'PAID';"); }
    @Test void withClause_isValid()             { assertValid("WITH recent AS (SELECT * FROM orders LIMIT 100) SELECT * FROM recent;"); }
    @Test void wordContainingKeyword_isValid()  { assertValid("SELECT selected_flag, updated_at FROM records;"); }

    @Test void insertStatement_isBlocked()      { assertInvalid("INSERT INTO orders VALUES (1);"); }
    @Test void updateStatement_isBlocked()      { assertInvalid("UPDATE orders SET status='X' WHERE id=1;"); }
    @Test void deleteStatement_isBlocked()      { assertInvalid("DELETE FROM orders WHERE id=1;"); }
    @Test void dropTable_isBlocked()            { assertInvalid("DROP TABLE customers;"); }
    @Test void truncateTable_isBlocked()        { assertInvalid("TRUNCATE TABLE orders;"); }
    @Test void alterTable_isBlocked()           { assertInvalid("ALTER TABLE orders ADD COLUMN x TEXT;"); }
    @Test void multiStatementInjection_blocked(){ assertInvalid("SELECT * FROM orders; DROP TABLE orders;"); }
    @Test void nullSql_isInvalid()              { assertInvalid(null); }
    @Test void emptySql_isInvalid()             { assertInvalid("   "); }

    private void assertValid(String sql)   { assertThat(validator.validate(sql).valid).isTrue(); }
    private void assertInvalid(String sql) { assertThat(validator.validate(sql).valid).isFalse(); }
}
