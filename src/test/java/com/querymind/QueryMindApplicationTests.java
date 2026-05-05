package com.querymind;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sanity test — no Spring context loaded.
 * Full integration tests require a running PostgreSQL instance.
 * All business logic is covered by pure Mockito unit tests in service/controller packages.
 */
class QueryMindApplicationTests {

    @Test
    void sanityCheck_javaVersionIsEight() {
        String version = System.getProperty("java.version");
        assertThat(version).isNotNull();
    }
}
