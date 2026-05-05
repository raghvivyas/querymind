package com.querymind.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.querymind.config.AppProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.web.client.RestTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

class NlToSqlServiceTest {

    @Mock private AppProperties props;
    @Mock private RestTemplate  restTemplate;
    private NlToSqlService service;

    private static final String SCHEMA =
        "Table: orders (id INT PK, customer_id INT FK->customers, total NUMERIC)\n" +
        "Table: customers (id INT PK, name VARCHAR, email VARCHAR)\n";

    @BeforeEach void setUp() {
        MockitoAnnotations.openMocks(this);
        when(props.getOpenaiApiKey()).thenReturn("");
        service = new NlToSqlService(props, restTemplate, new ObjectMapper());
    }

    @Test void countQuestion_returnsMockSql()  { assertSql("How many orders?", SCHEMA); }
    @Test void topQuestion_hasLimit()          { assertThat(service.convert("top 10 orders", SCHEMA, null).sql.toUpperCase()).contains("LIMIT"); }
    @Test void generic_startsWithSelect()       { assertThat(service.convert("show orders", SCHEMA, null).sql.toUpperCase()).startsWith("SELECT"); }
    @Test void noApiKey_notAiGenerated()        { assertThat(service.convert("test", SCHEMA, null).aiGenerated).isFalse(); }
    @Test void noApiKey_zeroTokens()            { assertThat(service.convert("test", SCHEMA, null).tokensUsed).isZero(); }
    @Test void isConfigured_emptyKey_false()    { assertThat(service.isConfigured()).isFalse(); }

    private void assertSql(String q, String schema) {
        NlToSqlService.NlToSqlResult r = service.convert(q, schema, null);
        assertThat(r.sql).isNotBlank();
        assertThat(r.sql.toUpperCase()).startsWith("SELECT");
    }
}
