package com.querymind.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "querymind")
public class AppProperties {

    private String jwtSecret      = "querymind-default-secret-change-in-production-256bits!!";
    private long   jwtExpirationMs = 86400000L;
    private String openaiApiKey    = "";
    private String openaiModel     = "gpt-4";
    private String openaiBaseUrl   = "https://api.openai.com/v1";
    private int    maxResultRows   = 500;
    private int    schemaRefreshHours = 6;
    private String encryptionKey   = "querymind-enc-key-change-me-32ch";

    public String getJwtSecret()                 { return jwtSecret; }
    public void   setJwtSecret(String v)         { this.jwtSecret = v; }
    public long   getJwtExpirationMs()           { return jwtExpirationMs; }
    public void   setJwtExpirationMs(long v)     { this.jwtExpirationMs = v; }
    public String getOpenaiApiKey()              { return openaiApiKey; }
    public void   setOpenaiApiKey(String v)      { this.openaiApiKey = v; }
    public String getOpenaiModel()               { return openaiModel; }
    public void   setOpenaiModel(String v)       { this.openaiModel = v; }
    public String getOpenaiBaseUrl()             { return openaiBaseUrl; }
    public void   setOpenaiBaseUrl(String v)     { this.openaiBaseUrl = v; }
    public int    getMaxResultRows()             { return maxResultRows; }
    public void   setMaxResultRows(int v)        { this.maxResultRows = v; }
    public int    getSchemaRefreshHours()        { return schemaRefreshHours; }
    public void   setSchemaRefreshHours(int v)   { this.schemaRefreshHours = v; }
    public String getEncryptionKey()             { return encryptionKey; }
    public void   setEncryptionKey(String v)     { this.encryptionKey = v; }
}
