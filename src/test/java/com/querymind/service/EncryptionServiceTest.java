package com.querymind.service;

import com.querymind.config.AppProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class EncryptionServiceTest {

    private EncryptionService service;

    @BeforeEach void setUp() {
        AppProperties p = new AppProperties();
        p.setEncryptionKey("test-encryption-key-32characters!!");
        service = new EncryptionService(p);
    }

    @Test void roundTrip_returnsOriginal() {
        String orig = "jdbc:postgresql://host:5432/db?user=ro&password=s3cr3t";
        assertThat(service.decrypt(service.encrypt(orig))).isEqualTo(orig);
    }

    @Test void samePlaintext_differentCiphertexts() {
        String plain = "same-password";
        assertThat(service.encrypt(plain)).isNotEqualTo(service.encrypt(plain));
    }

    @Test void longJdbcUrl_roundTrips() {
        String url = "jdbc:postgresql://prod.rds.amazonaws.com:5432/analytics?sslmode=require";
        assertThat(service.decrypt(service.encrypt(url))).isEqualTo(url);
    }
}
