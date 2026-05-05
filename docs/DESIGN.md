# QueryMind — Design Document

> **Author:** Raghvi Vyas
> **Stack:** Java 8 · Spring Boot 2.7 · OpenAI GPT-4 Function Calling · PostgreSQL · JDBC · Multi-tenant · AES-256 · Docker
> **Domain context:** Built to solve a real problem — every company has data analysts who know what they want to ask their database but can't write SQL. QueryMind bridges natural language and SQL with a production-grade safety layer.

---

## 1. Problem Statement

Business users and product managers need data from their databases daily. The bottleneck is always the same: they have to wait for an engineer to write the query. Tools like Metabase and Redash help, but they still require SQL knowledge or pre-built dashboards.

QueryMind solves this with a REST API that:
1. Accepts a plain-English question and a tenant identifier
2. Translates it to a safe, read-only SQL query using GPT-4
3. Executes it against the tenant's own database
4. Returns the results plus a plain-English summary

The result: anyone can query any connected database in natural language with no SQL knowledge.

---

## 2. High-Level Architecture

```
┌─────────────────────────────────────────────────────────────────────┐
│                         QueryMind System                            │
│                                                                     │
│  POST /api/query  { tenantId, question }                            │
│           │                                                         │
│           ▼                                                         │
│  ┌─────────────────────────────────────────────────────────────┐   │
│  │             QueryOrchestrationService                        │   │
│  │                                                             │   │
│  │  1. TenantService.getActiveOrThrow(tenantId)                │   │
│  │       └── decrypt jdbcUrl / credentials (AES-256)           │   │
│  │       └── fetch cached schema context                       │   │
│  │                                                             │   │
│  │  2. NlToSqlService.convert(question, schemaContext)         │   │
│  │       ├── GPT-4 function calling → structured JSON          │   │
│  │       └── keyword mock fallback (no API key needed)         │   │
│  │                                                             │   │
│  │  3. SqlSafetyValidator.validate(generatedSql)               │   │
│  │       ├── must start with SELECT or WITH                    │   │
│  │       ├── denylist: INSERT/UPDATE/DELETE/DROP/ALTER/...     │   │
│  │       └── multi-statement injection detection               │   │
│  │                                                             │   │
│  │  4. SqlExecutionService.execute(tenant, validatedSql)       │   │
│  │       ├── fresh JDBC connection per query                   │   │
│  │       ├── conn.setReadOnly(true)                            │   │
│  │       ├── stmt.setQueryTimeout(30)                          │   │
│  │       └── stmt.setMaxRows(500)                              │   │
│  │                                                             │   │
│  │  5. SummaryService.summarize(question, rows)                │   │
│  │       └── GPT-3.5-turbo (cheaper) → one-sentence summary   │   │
│  │                                                             │   │
│  │  6. QueryLogRepository.save() → immutable audit record      │   │
│  └─────────────────────────────────────────────────────────────┘   │
│                                                                     │
│  ┌─────────────────────┐   ┌──────────────────────────────────┐   │
│  │  QueryMind Postgres  │   │  Tenant's own Postgres database  │   │
│  │  • tenants           │   │  (connected via registered JDBC) │   │
│  │  • query_logs        │   │  • orders, customers, products   │   │
│  │  • users             │   │  • any schema, any data          │   │
│  └─────────────────────┘   └──────────────────────────────────┘   │
│                                                                     │
│  SchemaRefreshScheduler → every hour, re-introspects stale tenants  │
└─────────────────────────────────────────────────────────────────────┘
```

---

## 3. Component Design

### 3.1 Multi-Tenancy Model

Each tenant registers their own database connection:

```
POST /api/tenants
{
  "tenantId":   "acme-corp",
  "name":       "Acme Corporation",
  "jdbcUrl":    "jdbc:postgresql://acme-db.internal:5432/analytics",
  "dbUsername": "readonly_user",
  "dbPassword": "s3cr3t"
}
```

On registration, QueryMind:
1. **Verifies** the connection is reachable (fails fast if not)
2. **Encrypts** jdbcUrl, username, and password with AES-256-CBC before storing
3. **Introspects** the schema and builds a compact context string for the LLM
4. Returns a `TenantResponse` — credentials are **never** returned to the caller

**Why per-tenant JDBC instead of a shared schema?** Because tenants have their own existing databases. QueryMind is a query layer, not a data warehouse. The tenant doesn't need to move their data anywhere.

---

### 3.2 Credential Encryption (AES-256-CBC)

Tenant database credentials are sensitive enough to warrant encryption at rest, even inside a database that is itself protected.

```
Plaintext:  "jdbc:postgresql://prod.rds.amazonaws.com:5432/analytics"
    │
    ▼  AES-256-CBC with random IV
Stored:     "a3Kx9mP2...==" (Base64(IV_16bytes + ciphertext))
    │
    ▼  decrypt on query execution
Plaintext:  "jdbc:postgresql://prod.rds.amazonaws.com:5432/analytics"
```

**Why random IV per encryption?** Without a random IV, encrypting the same JDBC URL twice produces the same ciphertext — an attacker who sees the ciphertext can detect when two tenants use the same database. With a random 16-byte IV prepended to the ciphertext (and included in the stored value), every encryption of the same plaintext produces a different output. This is the standard AES-CBC semantic security property.

**Key derivation:** The `ENCRYPTION_KEY` environment variable is padded/truncated to exactly 32 bytes for AES-256. In production, this key lives in AWS SSM Parameter Store as a SecureString and is injected at container start — it never touches disk.

---

### 3.3 Schema Introspection

`SchemaIntrospectionService` uses JDBC `DatabaseMetaData` to extract:
- Table names (capped at 50 to prevent prompt overflow)
- Column names, data types, nullability
- Primary key columns
- Foreign key relationships with referenced tables

This is serialised into a compact text format sent to GPT-4:

```
DATABASE SCHEMA:
Table: orders (id INT PK, customer_id INT FK->customers, total NUMERIC NOT NULL, created_at TIMESTAMP)
Table: customers (id INT PK, name VARCHAR NOT NULL, email VARCHAR, country VARCHAR)
Table: order_items (id INT PK, order_id INT FK->orders, product_id INT FK->products, qty INT, price NUMERIC)
Table: products (id INT PK, name VARCHAR NOT NULL, category VARCHAR, price NUMERIC, stock_count INT)
```

**Why compact text instead of JSON?** JSON adds key names (`"tableName"`, `"columnName"`, `"dataType"`) on every entry. For a 20-table schema with 8 columns each, JSON uses ~3× more tokens than the compact format. At GPT-4 input pricing of ~$0.01/1K tokens, this saves measurable cost at scale.

**Schema caching:** Introspection opens a real JDBC connection and queries system tables — it takes 50–200 ms. Running it on every query would add unacceptable latency. The schema is cached in the `tenants` table and refreshed by a scheduler every 6 hours (configurable). If the schema changes, the user can trigger a manual refresh via `POST /api/tenants/{id}/refresh-schema`.

---

### 3.4 NL → SQL via GPT-4 Function Calling

**Why function calling instead of plain chat completion?**

Plain chat asks GPT-4 to "return only the SQL query". In practice, the model often adds preamble ("Here is the SQL query you requested:"), explanation after the query, or wraps the SQL in markdown fences. Parsing this reliably requires fragile regex.

Function calling defines a contract:

```json
{
  "name": "generate_sql",
  "parameters": {
    "sql":         { "type": "string", "description": "The PostgreSQL SELECT query" },
    "explanation": { "type": "string", "description": "One-sentence explanation" }
  }
}
```

With `"function_call": {"name": "generate_sql"}`, the model is forced to call this function. The response is always structured JSON in `choices[0].message.function_call.arguments`. No regex. No fragile parsing. If the model deviates, the `parseOpenAiResponse` method falls back gracefully.

**Temperature = 0.1** — very low, almost deterministic. SQL generation is not a creative task. The same question against the same schema should always produce the same query.

**Mock mode:** When `OPENAI_API_KEY` is empty, `NlToSqlService` returns a keyword-based mock SQL. "How many..." → `SELECT COUNT(*)`, "top..." → `ORDER BY id DESC LIMIT 10`, etc. The mock uses `extractFirstTable()` to build syntactically correct queries against the actual schema. The full pipeline — safety validation, execution, summarisation, audit log — runs identically in mock mode.

---

### 3.5 SQL Safety Validator — Three Layers of Defence

Layer 1 — **LLM system prompt:** `"Generate ONLY SELECT statements. NEVER generate INSERT, UPDATE, DELETE, DROP, ALTER, TRUNCATE..."`. This handles the honest model.

Layer 2 — **SqlSafetyValidator:** Strips comments, checks the query starts with `SELECT` or `WITH`, then scans for 20 forbidden keywords using word-boundary regex (`\bDROP\b` not `DROP` — to avoid blocking `SELECT dropship_count`). Also detects multi-statement injection (`SELECT 1; DROP TABLE x`). This handles prompt injection attempts.

Layer 3 — **JDBC read-only flag:** `conn.setReadOnly(true)` tells the JDBC driver (and, for PostgreSQL, the server session) that only read operations are permitted. This is the final backstop — a `DELETE` that somehow passes layers 1 and 2 will be rejected at the database level.

---

### 3.6 SQL Execution — Design Decisions

```java
conn.setReadOnly(true);          // Layer 3 of safety
stmt.setQueryTimeout(30);        // Kill runaway aggregations
stmt.setFetchSize(200);          // Stream rows, don't buffer all at once
stmt.setMaxRows(500);            // Hard cap on result size
```

**Why a fresh connection per query instead of a connection pool?**

Connection pools (HikariCP) make sense when the same connection is reused frequently. Tenant databases are not always reachable, may go offline, and tenant traffic is unpredictable. Maintaining idle connections to 100 tenant databases wastes resources. A fresh connection per query is 10–30 ms overhead — acceptable given the 3–8 s GPT-4 latency that dominates the request time.

**For high-traffic tenants** (> 10 queries/minute sustained), a per-tenant lazy HikariCP pool can be added. The `SqlExecutionService.execute()` signature doesn't change — only the connection acquisition mechanism does.

**Column name normalisation:** All column names are lower-cased (`meta.getColumnLabel(i).toLowerCase()`). PostgreSQL returns column names in whatever case the query uses. Lower-casing produces consistent JSON keys regardless of how the tenant's schema is cased.

---

### 3.7 Audit Log — Query History

Every query execution — successful or failed — produces an immutable `QueryLogEntity`. This includes:
- The original question (natural language)
- The generated SQL
- Number of rows returned
- Success/failure + error message
- OpenAI tokens consumed
- End-to-end latency in ms
- Whether AI or mock was used
- Optional user feedback (thumbs up/down + comment)

This data drives three use cases:
1. **Debugging** — when a user says "it gave me the wrong answer", you can retrieve the exact SQL that ran
2. **Token analytics** — `avgTokensByTenant()` tells you which tenants are expensive to serve
3. **Feedback loop** — `feedback_positive = false` rows are training examples for prompt improvement

---

### 3.8 Summary Generation

The summary step calls `gpt-3.5-turbo` (not `gpt-4`) with only the first 5 rows of results. This is deliberate:

| Concern | Decision |
|---------|----------|
| Cost | GPT-3.5 costs ~20× less than GPT-4 for this simple task |
| Quality | "Found 142 records. Acme Ltd leads with ₹12.4L revenue." needs no reasoning depth |
| Latency | GPT-3.5 responds in 0.5–1 s vs 3–8 s for GPT-4 |
| Token budget | `max_tokens: 80` — one sentence maximum |

The summary prompt sends only the first 5 rows. A COUNT query returns 1 row; the summary detects this and says "The query returned a single value: 142." without invoking the AI at all.

---

## 4. Database Schema

```
tenants
─────────────────────────────────────────────────────────
tenant_id                VARCHAR(40) PK
name                     VARCHAR(100) NOT NULL
jdbc_url_enc             TEXT NOT NULL          -- AES-256 encrypted
db_username_enc          VARCHAR(255) NOT NULL  -- AES-256 encrypted
db_password_enc          TEXT NOT NULL          -- AES-256 encrypted
active                   BOOLEAN DEFAULT TRUE
table_count              INTEGER DEFAULT 0
total_queries            BIGINT DEFAULT 0
schema_cache             TEXT                   -- compact schema context for LLM
schema_last_refreshed_at TIMESTAMPTZ
last_query_at            TIMESTAMPTZ
registered_at            TIMESTAMPTZ
created_at               TIMESTAMPTZ

query_logs
─────────────────────────────────────────────────────────
id                BIGSERIAL PK
tenant_id         VARCHAR(40) NOT NULL
question          TEXT NOT NULL                 -- original natural language
generated_sql     TEXT                          -- what GPT-4 produced
row_count         INTEGER DEFAULT 0
successful        BOOLEAN NOT NULL
error_message     TEXT                          -- populated on failure
tokens_used       INTEGER DEFAULT 0
latency_ms        BIGINT DEFAULT 0
ai_generated      BOOLEAN DEFAULT FALSE
feedback_positive BOOLEAN                       -- null = no feedback yet
feedback_comment  TEXT
executed_by       VARCHAR(50)
executed_at       TIMESTAMPTZ

users
─────────────────────────────────────────────────────────
id         BIGSERIAL PK
username   VARCHAR(50) UNIQUE
password   VARCHAR(255)  -- BCrypt
role       VARCHAR(20) CHECK IN ('ADMIN','USER')
tenant_id  VARCHAR(40)   -- null for ADMIN users
created_at TIMESTAMPTZ
```

---

## 5. Trade-offs and Alternatives Considered

| Decision | Chosen | Alternative | Why chosen |
|----------|--------|-------------|------------|
| LLM interface | Function calling | Plain chat + regex | Structured output guaranteed; no brittle parsing |
| Schema serialisation | Compact text | Full JSON | 3× fewer tokens; meaningfully lower cost at scale |
| Credential storage | AES-256-CBC with random IV | Plain text / symmetric without IV | Semantic security; attacker can't detect same credentials |
| Connection strategy | Fresh JDBC per query | Per-tenant HikariCP pool | No idle connections to unreachable tenant DBs |
| Safety | 3-layer (prompt + keyword + setReadOnly) | Single layer | Defence in depth; prompt injection is a real attack vector |
| Summary model | GPT-3.5-turbo | GPT-4 | 20× cheaper; summary needs no reasoning depth |
| Schema refresh | Hourly scheduler | Per-query introspection | Introspection adds 50–200ms; schema rarely changes intra-day |
| Audit log | Insert-only immutable | Mutable records | Audit integrity; supports feedback collection and debugging |
| Query timeout | 30 seconds | None | Prevents runaway aggregations from blocking the thread |

---

## 6. Security Model

| Layer | Control |
|-------|---------|
| REST endpoints | JWT Bearer required (except `/api/auth/**`, `/actuator/health`) |
| Passwords | BCrypt (cost 10) |
| JWT | HS512 signed, 24 h expiry |
| Tenant credentials | AES-256-CBC encrypted at rest; key in SSM Parameter Store |
| SQL safety | 3-layer: LLM prompt + keyword denylist + JDBC setReadOnly |
| Query timeout | 30 s server-side timeout prevents resource exhaustion |
| Result cap | MAX_ROWS = 500; prevents bulk data exfiltration via natural language |
| Docker image | Non-root user `querymind`; Alpine JRE base image |
| Input validation | JSR-380 on all request fields; GlobalExceptionHandler returns 400 |

---

## 7. AWS Deployment Architecture

```
Client
  │
  ▼
API Gateway (HTTP API) → JWT authorizer
  │
  ▼
ALB
  │
  ▼
ECS Fargate (querymind-app, 512 CPU / 1024 MB)
  │         │              │
  ▼         ▼              ▼
RDS Postgres  Tenant DB 1   Tenant DB 2 ...
(querymind)   (any Postgres) (any Postgres)
              Direct JDBC    Direct JDBC
```

**Secrets in SSM Parameter Store:**
- `/querymind/DB_PASSWORD` — QueryMind's own Postgres password
- `/querymind/JWT_SECRET` — JWT signing key
- `/querymind/ENCRYPTION_KEY` — AES-256 key for tenant credential encryption
- `/querymind/OPENAI_API_KEY` — OpenAI API key

The `ENCRYPTION_KEY` is the most sensitive secret. If it's compromised, all tenant credentials must be re-registered. Rotate it by: (1) generating a new key, (2) decrypting all existing credentials with the old key, (3) re-encrypting with the new key, (4) updating SSM.

---

## 8. Performance Characteristics

| Operation | Typical time | Bottleneck |
|-----------|-------------|------------|
| Schema introspection | 50–200 ms | JDBC to tenant DB |
| GPT-4 SQL generation | 2–6 s | OpenAI API |
| SQL execution (simple) | 5–50 ms | Tenant DB + network |
| GPT-3.5 summary | 400–800 ms | OpenAI API |
| Total (with AI) | 3–8 s | GPT-4 dominates |
| Total (mock mode) | 20–80 ms | SQL execution |

**Optimisation path:** Run GPT-4 and the summary call concurrently using `CompletableFuture`. Both are network I/O bound. This would reduce total latency from ~8 s to ~6 s (limited by the slower of the two, which is always GPT-4). Not implemented in v1.0 to keep the code readable; straightforward to add.

---

## 9. What I Would Add With More Time

1. **Concurrent AI calls** — run `NlToSqlService` and `SummaryService` in parallel with `CompletableFuture`, reducing end-to-end latency by ~1 second.
2. **Query caching** — hash the (tenantId + question) pair; return cached results for identical questions within a 5-minute window. Massively reduces costs for repeated dashboard loads.
3. **Few-shot examples per tenant** — let tenants submit correct (question, SQL) pairs that are included in the prompt. This significantly improves accuracy for domain-specific terminology.
4. **Schema-aware table hints** — automatically detect which tables are relevant to the question using keyword matching before calling GPT-4, reducing prompt token count.
5. **Rate limiting per tenant** — protect the OpenAI budget using the VaultCache rate limiter (Project 4).
6. **MySQL/SQLite support** — `SchemaIntrospectionService` uses standard JDBC `DatabaseMetaData`; only the JDBC driver needs swapping. A `DataSourceType` enum + driver registry would handle multiple databases.
