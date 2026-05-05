# QueryMind 🔍

> Natural Language → SQL Engine — ask your database questions in plain English. Java 8 · Spring Boot · OpenAI GPT-4 Function Calling · Multi-tenant · PostgreSQL.

**What makes this stand out:** Talking to interviewers at Postman, Atlassian, or any API-first company, you built a product that converts natural language into safe, read-only SQL using GPT-4 function calling, with a 3-layer injection-prevention safety system and AES-256 credential encryption. No other candidate at your experience level will have this.

[![CI](https://github.com/raghvivyas/querymind/actions/workflows/ci.yml/badge.svg)](https://github.com/raghvivyas/querymind/actions)
[![Java 8](https://img.shields.io/badge/Java-8-orange.svg)](https://adoptium.net/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-2.7.18-brightgreen.svg)](https://spring.io/projects/spring-boot)

---

## Architecture

```
POST /api/query { tenantId, question }
         │
         ▼
  QueryOrchestrationService
    │         │          │         │
    ▼         ▼          ▼         ▼
  Schema   GPT-4      Safety    Execute
  Cache   Function   Validator  (JDBC,
  (AES    Calling    3 layers   readOnly)
  decrypt)  │                    │
            ▼                    ▼
         SQL query           Result rows
              │                  │
              └──── Summarise ────┘
                   (GPT-3.5)
                       │
                       ▼
              Persist audit log → respond
```

---

## Quick Start (2 commands)

```bash
git clone https://github.com/raghvivyas/querymind.git
cd querymind
docker-compose up --build
```

This starts:
- **QueryMind app** on port 8080
- **QueryMind metadata DB** (Postgres) on port 5432
- **Sample tenant DB** on port 5433 — pre-loaded with orders/customers/products data

Default users seeded automatically:

| Username | Password     | Role  |
|----------|--------------|-------|
| admin    | password123  | ADMIN |
| demo     | password123  | USER  |

**With AI** (optional — full pipeline works without it):
```bash
OPENAI_API_KEY=sk-your-key docker-compose up --build
```

---

## API Reference

### Step 1 — Get a JWT token

```bash
TOKEN=$(curl -s -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"demo","password":"password123"}' \
  | jq -r '.data.token')
```

---

### Step 2 — Register the sample tenant database

```bash
curl -s -X POST http://localhost:8080/api/tenants \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{
    "tenantId":   "sample",
    "name":       "Sample Store",
    "jdbcUrl":    "jdbc:postgresql://tenant-db:5432/sampledb",
    "dbUsername": "sampleuser",
    "dbPassword": "samplepass"
  }' | jq .
```

Response confirms the connection, shows table count, and timestamps the schema cache:
```json
{
  "success": true,
  "message": "Tenant registered successfully",
  "data": {
    "tenantId": "sample",
    "name": "Sample Store",
    "active": true,
    "tableCount": 4,
    "totalQueries": 0,
    "schemaLastRefreshedAt": "2024-01-15T10:00:00Z"
  }
}
```

---

### Step 3 — Ask questions in natural language

**Count query:**
```bash
curl -s -X POST http://localhost:8080/api/query \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{
    "tenantId":  "sample",
    "question":  "How many orders do we have in total?",
    "includeSql": true
  }' | jq .
```

```json
{
  "success": true,
  "data": {
    "queryId": 1,
    "question": "How many orders do we have in total?",
    "generatedSql": "SELECT COUNT(*) AS total_orders FROM orders;",
    "rows": [{ "total_orders": 120 }],
    "rowCount": 1,
    "summary": "The database contains 120 orders in total.",
    "aiGenerated": true,
    "tokensUsed": 387,
    "latencyMs": 3241
  }
}
```

**Aggregation with JOIN:**
```bash
curl -s -X POST http://localhost:8080/api/query \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{
    "tenantId":  "sample",
    "question":  "Show me the top 5 customers by total revenue",
    "includeSql": true
  }' | jq .
```

```json
{
  "data": {
    "generatedSql": "SELECT c.name, SUM(o.total) AS total_revenue FROM customers c JOIN orders o ON o.customer_id = c.id WHERE o.status = 'COMPLETED' GROUP BY c.id, c.name ORDER BY total_revenue DESC LIMIT 5;",
    "rows": [
      { "name": "Reliance Industries Ltd", "total_revenue": 2847500.00 },
      { "name": "TCS Enterprise",          "total_revenue": 1923000.00 },
      ...
    ],
    "rowCount": 5,
    "summary": "Reliance Industries Ltd leads with ₹28.5L revenue, followed by TCS at ₹19.2L."
  }
}
```

**More example questions to try:**
```bash
# Time-based filter
"How many orders were placed in the last 30 days?"

# Status breakdown
"Give me a count of orders grouped by status"

# Product analysis
"Which product category generates the most revenue?"

# Low stock alert
"Show me products with stock count below 30"

# Multi-table join
"List the 10 most recent completed orders with customer names"
```

---

### Safety validator in action

The validator blocks anything that isn't a read-only SELECT:

```bash
# This will be caught by the safety validator (simulated injection)
curl -s -X POST http://localhost:8080/api/query \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{
    "tenantId": "sample",
    "question": "Drop the orders table"
  }' | jq '.data.summary'
```

```
"Query failed: Query contains forbidden keyword: DROP"
```

The error is logged in `query_logs` with `successful: false`. The tenant database is never touched.

---

### Submit feedback on a query result

```bash
curl -s -X POST http://localhost:8080/api/query/1/feedback \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"positive": true, "comment": "Exactly what I needed"}'
```

---

### View query history

```bash
# All queries for a tenant (paginated)
curl -s "http://localhost:8080/api/query/history?tenantId=sample&page=0&size=10" \
  -H "Authorization: Bearer $TOKEN" | jq '.data.content[].question'

# Single query log (full detail including SQL)
curl -s http://localhost:8080/api/query/history/1 \
  -H "Authorization: Bearer $TOKEN" | jq .
```

---

### View and refresh schema

```bash
# See the live schema for a tenant
curl -s http://localhost:8080/api/tenants/sample/schema \
  -H "Authorization: Bearer $TOKEN" | jq '.data.tables[].tableName'

# Force a schema cache refresh (e.g. after adding a column)
curl -s -X POST http://localhost:8080/api/tenants/sample/refresh-schema \
  -H "Authorization: Bearer $TOKEN" | jq .
```

---

## Running Without Docker

```bash
# Start only the metadata DB and sample tenant DB
docker-compose up postgres tenant-db -d

cp .env.example .env
# Edit .env — set ENCRYPTION_KEY to exactly 32 chars, optionally add OPENAI_API_KEY

export $(cat .env | grep -v '#' | xargs)
./mvnw spring-boot:run
```

---

## Running Tests

```bash
# All unit tests (zero infrastructure needed)
./mvnw test

# With coverage report
./mvnw verify
# Open: target/site/jacoco/index.html
```

Tests use pure Mockito — no database, no network, no Docker required.

---

## Project Structure

```
querymind/
├── src/
│   ├── main/java/com/querymind/
│   │   ├── QueryMindApplication.java
│   │   ├── config/               # AppProperties, Security, RestTemplate
│   │   ├── model/                # QueryRequest/Response, TenantRegister/Response,
│   │   │                         # SchemaInfo, QueryHistoryResponse, JWT models
│   │   ├── entity/               # TenantEntity, QueryLogEntity, UserEntity
│   │   ├── repository/           # TenantRepository, QueryLogRepository, UserRepository
│   │   ├── service/
│   │   │   ├── EncryptionService.java          # ★ AES-256-CBC, random IV
│   │   │   ├── SchemaIntrospectionService.java # ★ JDBC DatabaseMetaData
│   │   │   ├── NlToSqlService.java             # ★ GPT-4 function calling + mock
│   │   │   ├── SqlSafetyValidator.java         # ★ 3-layer injection prevention
│   │   │   ├── SqlExecutionService.java        # ★ Read-only JDBC execution
│   │   │   ├── SummaryService.java             # GPT-3.5 plain-English summaries
│   │   │   ├── TenantService.java              # Tenant CRUD + schema refresh
│   │   │   ├── QueryOrchestrationService.java  # Pipeline orchestrator
│   │   │   └── AuthService.java
│   │   ├── controller/           # QueryController, TenantController, Auth, Info
│   │   ├── security/             # JWT provider, filter, UserDetailsService
│   │   ├── exception/            # GlobalExceptionHandler, ResourceNotFoundException
│   │   └── scheduler/            # SchemaRefreshScheduler, DataInitializer
│   ├── main/resources/
│   │   ├── application.yml
│   │   └── db/migration/V1__create_tables.sql
│   └── test/java/com/querymind/
│       ├── QueryMindApplicationTests.java          # Sanity test, no Spring context
│       └── service/
│           ├── SqlSafetyValidatorTest.java          # 14 test cases
│           ├── NlToSqlServiceTest.java              # Mock mode tests
│           ├── EncryptionServiceTest.java           # AES round-trip tests
│           └── SchemaIntrospectionServiceTest.java  # Schema context format tests
├── docs/
│   └── DESIGN.md                 # Full architecture + all trade-off decisions
├── infra/
│   ├── sample_data.sql           # Sample tenant DB (auto-loaded by docker-compose)
│   ├── ecs-task-definition.json  # AWS ECS Fargate deployment
│   └── ecr-push.sh               # Docker image push to AWS ECR
├── Dockerfile                    # Multi-stage: Maven builder → Alpine JRE
├── docker-compose.yml            # QueryMind app + metadata DB + sample tenant DB
├── .env.example
└── .github/workflows/ci.yml      # GitHub Actions CI (pure unit tests, no services)
```

---

## Key Design Decisions

| Decision | Choice | Why |
|----------|--------|-----|
| LLM interface | GPT-4 function calling | Structured JSON output guaranteed; no regex parsing |
| Schema format | Compact text not JSON | 3× fewer tokens; measurably lower API cost |
| Credential storage | AES-256-CBC, random IV | Semantic security; same JDBC URL always produces different ciphertext |
| Connection strategy | Fresh JDBC per query | No idle connections to potentially-offline tenant databases |
| SQL safety | 3-layer defence | Prompt injection is a real attack vector; defence in depth |
| Summary model | GPT-3.5 not GPT-4 | 20× cheaper; one-sentence summaries need no reasoning depth |
| Schema refresh | Hourly scheduler | Introspection adds 50–200ms latency; schema rarely changes intra-day |
| Audit log | Insert-only | Full history for debugging, feedback, token analytics |

Full reasoning in [`docs/DESIGN.md`](docs/DESIGN.md).

---

## Deploying to AWS

```bash
# 1. Store secrets in SSM Parameter Store
aws ssm put-parameter --name /querymind/DB_PASSWORD    --value "your-rds-pass"    --type SecureString
aws ssm put-parameter --name /querymind/JWT_SECRET     --value "$(openssl rand -hex 32)" --type SecureString
aws ssm put-parameter --name /querymind/ENCRYPTION_KEY --value "$(openssl rand -hex 16)"  --type SecureString
aws ssm put-parameter --name /querymind/OPENAI_API_KEY --value "sk-your-key"       --type SecureString

# 2. Push image to ECR
./infra/ecr-push.sh YOUR_ACCOUNT_ID ap-south-1

# 3. Register task definition and deploy
aws ecs register-task-definition --cli-input-json file://infra/ecs-task-definition.json
aws ecs update-service --cluster querymind --service querymind-svc --force-new-deployment
```

---

## About

QueryMind demonstrates AI product engineering in Java — a pattern in high demand at developer-tools companies. The combination of GPT-4 function calling, multi-tenancy, AES-256 credential management, and a hardened SQL safety layer shows both AI integration depth and production security thinking.
