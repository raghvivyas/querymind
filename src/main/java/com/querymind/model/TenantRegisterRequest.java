package com.querymind.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class TenantRegisterRequest {

    @NotBlank
    @Size(min = 3, max = 40)
    @Pattern(regexp = "^[a-z0-9-]+$", message = "tenantId must be lowercase alphanumeric with hyphens")
    private String tenantId;

    @NotBlank
    @Size(max = 100)
    private String name;

    /**
     * PostgreSQL JDBC connection string for the tenant's own database.
     * Example: jdbc:postgresql://host:5432/mydb?user=ro_user&password=secret
     *
     * This is stored AES-encrypted at rest.
     */
    @NotBlank
    private String jdbcUrl;

    @NotBlank
    private String dbUsername;

    @NotBlank
    private String dbPassword;
}
