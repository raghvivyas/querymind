# How to Upload QueryMind to GitHub

## Step 1 — Create the Repository

1. Go to https://github.com/new
2. Fill in:
   - **Repository name:** `querymind`
   - **Description:** `Natural Language → SQL engine — GPT-4 function calling, multi-tenant, AES-256 credential encryption, 3-layer SQL injection prevention`
   - **Visibility:** Public
   - **DO NOT** add README, .gitignore, or license — already included
3. Click **Create repository**

---

## Step 2 — Update Placeholders

In `README.md`, replace `YOUR_USERNAME` (2 occurrences) with your GitHub username.

In `docs/DESIGN.md`, replace `<Your Name>` with your actual name.

In `infra/ecs-task-definition.json`, replace `ACCOUNT_ID` (4 occurrences) with your AWS account ID.

---

## Step 3 — Push to GitHub

```bash
cd querymind

git init
git add .
git commit -m "feat: initial QueryMind implementation

- Multi-tenant NL→SQL engine: register any PostgreSQL DB, query it in plain English
- GPT-4 function calling for structured SQL generation (no brittle text parsing)
- Compact schema context serialisation: 3x fewer tokens than JSON format
- 3-layer SQL injection prevention: LLM prompt + keyword denylist + JDBC setReadOnly
- AES-256-CBC credential encryption with random IV (semantic security)
- JDBC DatabaseMetaData schema introspection with hourly scheduler cache refresh
- GPT-3.5-turbo for result summaries (20x cheaper than GPT-4 for this task)
- Immutable query audit log with feedback collection and token usage analytics
- Full mock mode: entire pipeline works without OPENAI_API_KEY
- Sample tenant DB auto-seeded with orders/customers/products data
- Docker Compose: QueryMind app + metadata DB + sample tenant DB
- AWS ECS Fargate deployment with SSM Parameter Store secrets
- GitHub Actions CI: pure Mockito unit tests, no infrastructure required"

git remote add origin https://github.com/YOUR_USERNAME/querymind.git
git branch -M main
git push -u origin main
```

---

## Step 4 — Add Repository Topics

On your GitHub repo page, click ⚙️ next to About and add:
`java` `spring-boot` `openai` `natural-language-processing` `sql` `multi-tenant` `postgresql` `gpt-4` `function-calling` `aes-encryption` `developer-tools`

---

## Step 5 — Pin to Your GitHub Profile

1. Go to https://github.com/YOUR_USERNAME
2. Click **Customize your pins**
3. Pin `stockstream`, `creditlens`, and `querymind`

---

## Conventional Commits for Future Work

```
feat: add MySQL/SQLite support via pluggable JDBC driver registry
feat: add few-shot example prompts per tenant for improved accuracy
feat: concurrent GPT-4 + summary calls with CompletableFuture
fix: handle schemas with >50 tables by prioritising hinted tables
perf: add per-tenant query result cache with 5-minute TTL
test: add integration test against H2 in-memory database
docs: add prompt engineering notes to DESIGN.md
```
