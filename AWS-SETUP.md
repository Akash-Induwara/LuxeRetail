# LuxeRetail — AWS runbook (start to finish)

This is the order to do things. Follow it top to bottom; each phase ends with a
checkpoint so you know it worked before moving on.

Every resource is prefixed `luxeretail-`, so nothing here touches resources from
any other project in your account.

**Estimated total: 3–4 hours** (pipelines take 5–10 minutes per first deploy).

| Phase | What | Time |
|---|---|---|
| 0 | Fill in values, check tools | 10 min |
| 1 | Local sanity check | 10 min |
| 2 | GitHub repository | 10 min |
| 3 | ECR + IAM role | 20 min |
| 4 | RDS PostgreSQL | 15 min |
| 5 | Elastic Beanstalk (2 apps, 2 envs) | 30 min |
| 6 | Connect repo to AWS | 10 min |
| 7 | First deploy | 20 min |
| 8 | Prove it works end to end | 15 min |
| 9 | Zero-downtime + report evidence | 20 min |

---

## Phase 0 — Values and tools

### Fill these in

| Value | Example | Used in |
|---|---|---|
| `ACCOUNT_ID` | `123456789012` | 2 workflows, trust policy |
| `REGION` | `ap-southeast-2` | 2 workflows, every CLI command |
| `GITHUB_OWNER/REPO` | `akash/LuxeRetail` | trust policy |
| `DB_PASSWORD` | something long | 2 EB environments |

Find the account id:

```bash
aws sts get-caller-identity --query Account --output text
```

### Change the region in exactly 3 places

1. `.github/workflows/inventory-deploy.yml` → `AWS_REGION`
2. `.github/workflows/order-deploy.yml` → `AWS_REGION`
3. Every `--region` in the commands below

### Tools

```bash
aws --version          # AWS CLI v2
docker --version       # Docker Desktop running
java -version          # Java 21
git --version
```

If `aws configure` has not been run:

```bash
aws configure
# access key, secret, region, output=json
```

**Checkpoint:** `aws sts get-caller-identity` prints your account.

---

## Phase 1 — Local sanity check (5 minutes, do not skip)

Proves the two services and the order→inventory call work before any AWS
complexity is added.

```bash
# terminal 1
cd inventory-service
./mvnw spring-boot:run

# terminal 2
cd order-service
./mvnw spring-boot:run
```

Then:

```bash
curl -X POST http://localhost:8081/api/products -H "Content-Type: application/json" \
  -d '{"sku":"SKU-1","name":"Shoe","category":"Footwear","price":7500}'

curl -X POST http://localhost:8081/api/stocks -H "Content-Type: application/json" \
  -d '{"productId":1,"quantity":10}'

curl -X POST http://localhost:8082/api/orders -H "Content-Type: application/json" \
  -d '{"productId":1,"customerName":"Akash","quantity":3}'

curl http://localhost:8081/api/stocks/product/1
```

**Checkpoint:** stock goes `10 → 7`, order status is `CONFIRMED`.
Swagger: `http://localhost:8081/swagger-ui.html` and `:8082`.

Stop both with `Ctrl+C`.

---

## Phase 2 — GitHub repository

Create an **empty** repository (no README, no .gitignore) at github.com.

```bash
cd luxeretail
git init
git add .
git commit -m "Inventory and order microservices with EB Docker deployment"
git branch -M main
git remote add origin https://github.com/GITHUB_OWNER/REPO.git
git push -u origin main
```

**Checkpoint:** the repo shows 50+ files, and `.github/workflows/` contains
`inventory-deploy.yml` and `order-deploy.yml`.

Do **not** push again until Phase 6 — the workflows will fail with a role error
until the IAM role exists.

---

## Phase 3 — ECR and IAM role

### 3.1 ECR repositories

```bash
aws ecr create-repository --repository-name inventory-service --region REGION
aws ecr create-repository --repository-name order-service     --region REGION
```

**Checkpoint:** ECR console shows both repos, empty.

### 3.2 OIDC provider

If your other project already created it, this will fail with
`EntityAlreadyExists` — that is fine, skip it.

```bash
aws iam create-open-id-connect-provider \
  --url https://token.actions.githubusercontent.com \
  --client-id-list sts.amazonaws.com
```

### 3.3 Trust policy

Edit `infra/github-oidc-trust-policy.json`:

```json
"Federated": "arn:aws:iam::ACCOUNT_ID:oidc-provider/token.actions.githubusercontent.com"
"token.actions.githubusercontent.com:sub": "repo:GITHUB_OWNER/REPO:ref:refs/heads/main"
```

This locks the role so only a push to `main` of that one repo can assume it.

### 3.4 Create the role

```bash
aws iam create-role \
  --role-name luxeretail-github-actions \
  --assume-role-policy-document file://infra/github-oidc-trust-policy.json

aws iam put-role-policy \
  --role-name luxeretail-github-actions \
  --policy-name luxeretail-deploy \
  --policy-document file://infra/github-actions-permissions.json
```

**Checkpoint:** `aws iam get-role --role-name luxeretail-github-actions` returns
the role ARN. That ARN is what goes into the workflows in Phase 6.

---

## Phase 4 — RDS PostgreSQL

Console is faster than CLI here.

**RDS → Create database**

| Setting | Value |
|---|---|
| Creation method | Standard create |
| Engine | PostgreSQL 16 |
| Template | Free tier |
| DB instance identifier | `luxeretail-db` |
| Master username | `luxeretail` |
| Credentials | self managed, set `DB_PASSWORD` |
| Instance class | `db.t4g.micro` |
| Storage | 20 GB gp3, autoscaling off |
| VPC | default |
| Public access | **No** |
| Initial database name | `luxeretail` |
| Backup retention | 1 day |
| Deletion protection | off (easier cleanup) |

Both services use the same database. Their tables (`products`, `stocks`,
`orders`) do not collide.

**Checkpoint:** status `Available`. Copy the **endpoint** — you need it in
Phase 5, in this form:

```
luxeretail-db.xxxxxxxxxxxx.REGION.rds.amazonaws.com:5432
```

Leave the security group alone for now; Phase 5 adds the rule.

---

## Phase 5 — Elastic Beanstalk

You need **two applications**, each with one **load balanced** environment.
Load balancing is required for the health check path and for zero-downtime
deploys — a single-instance environment cannot do either.

**Create application** → name `luxeretail-inventory`
**Create environment** → name `luxeretail-inventory-env`
**Platform** → **Docker running on 64bit Amazon Linux 2023**
**Application code** → Sample application
**Presets** → High availability (load balanced, 2 instances)

Repeat for `luxeretail-order` / `luxeretail-order-env`.

Both environments take ~5 minutes to go Green. Green on the sample app is
expected — the real app replaces it in Phase 7.

### 5.1 Let the instances pull from ECR

```bash
aws iam attach-role-policy \
  --role-name aws-elasticbeanstalk-ec2-role \
  --policy-arn arn:aws:iam::aws:policy/AmazonEC2ContainerRegistryReadOnly
```

Skipping this is the number one cause of a failed first deploy.

### 5.2 Allow the instances to reach RDS

1. **EC2 → Security groups** → find the two groups whose names contain `awseb`
   (one per environment).
2. Open the **RDS** security group → Edit inbound rules → Add:

| Type | Port | Source |
|---|---|---|
| PostgreSQL | 5432 | the `awseb-e-...` security group of the inventory env |
| PostgreSQL | 5432 | the `awseb-e-...` security group of the order env |

### 5.3 Environment properties

`luxeretail-inventory-env` → Configuration → Environment properties:

```
SERVER_PORT=8080
SPRING_DATASOURCE_URL=jdbc:postgresql://ENDPOINT/luxeretail
SPRING_DATASOURCE_USERNAME=luxeretail
SPRING_DATASOURCE_PASSWORD=DB_PASSWORD
```

`luxeretail-order-env` → same four, plus:

```
INVENTORY_SERVICE_URL=http://INVENTORY_ENV_HOST
```

`INVENTORY_ENV_HOST` is the inventory environment URL without `http://`, e.g.
`luxeretail-inventory-env.abc123.ap-southeast-2.elasticbeanstalk.com`.

`SERVER_PORT` is also set in `.ebextensions/01_env.config`; setting it in both
places is harmless.

### 5.4 Zero-downtime deploys

For **each** environment: Configuration → **Rolling updates and deployments** →
Deployment policy → **Immutable**. Save.

**Checkpoint:** both environments are Green, and
`aws elasticbeanstalk describe-environments --query "Environments[].{Name:EnvironmentName,Health:Health,Url:CNAME}" --output table`
lists both with a CNAME.

---

## Phase 6 — Connect the repository to AWS

Edit these two files and replace `YOUR_ACCOUNT_ID`:

- `.github/workflows/inventory-deploy.yml`
- `.github/workflows/order-deploy.yml`

```yaml
AWS_ROLE_ARN: arn:aws:iam::ACCOUNT_ID:role/luxeretail-github-actions
```

Optional — only if you want the SonarCloud stage to actually run:

GitHub → Settings → Secrets and variables → Actions

| Kind | Name |
|---|---|
| Secret | `SONAR_TOKEN` |
| Variable | `SONAR_PROJECT_KEY` |
| Variable | `SONAR_ORGANIZATION` |

Without these the Sonar step is skipped harmlessly (`continue-on-error: true`).

---

## Phase 7 — First deploy

```bash
git add .
git commit -m "Point workflows at the deployment role"
git push
```

GitHub → **Actions** tab. Two workflows start, each doing:

```
Maven test → Sonar (optional) → OIDC login → docker build
→ Trivy scan → ECR push → Dockerrun bundle → S3
→ create EB application version → update environment → wait
```

First run takes 5–10 minutes per service, mostly image pull on the instance.

**Checkpoint:** both workflow runs are green, and both EB environments return to
Green after the deploy.

If Trivy fails the build on a fixable CRITICAL CVE, either update the base image
in the Dockerfile or set `exit-code: "0"` in both workflows (the scan still
runs and reports).

---

## Phase 8 — Prove it works end to end

Get the URLs:

```bash
aws elasticbeanstalk describe-environments \
  --query "Environments[].{Name:EnvironmentName,Url:CNAME}" --output table
```

Then, using the two CNAMEs:

```bash
# health
curl http://INVENTORY_HOST/actuator/health
curl http://ORDER_HOST/actuator/health

# swagger
# open http://INVENTORY_HOST/swagger-ui.html
# open http://ORDER_HOST/swagger-ui.html

# seed inventory
curl -X POST http://INVENTORY_HOST/api/products -H "Content-Type: application/json" \
  -d '{"sku":"SKU-1","name":"Shoe","category":"Footwear","price":7500}'

curl -X POST http://INVENTORY_HOST/api/stocks -H "Content-Type: application/json" \
  -d '{"productId":1,"quantity":10}'

# place an order on the ORDER service (it calls inventory over HTTP)
curl -X POST http://ORDER_HOST/api/orders -H "Content-Type: application/json" \
  -d '{"productId":1,"customerName":"Akash","quantity":3}'

# stock must have dropped to 7
curl http://INVENTORY_HOST/api/stocks/product/1

# cancel restores it to 10
curl -X POST http://ORDER_HOST/api/orders/ORDER_ID/cancel
curl http://INVENTORY_HOST/api/stocks/product/1
```

**Checkpoint — this is the deliverable:**

| Test | Expected |
|---|---|
| Order POST | `201`, `status: CONFIRMED`, total `22500.00` |
| Stock after order | `7` |
| Cancel | `CANCELLED` |
| Stock after cancel | `10` |
| Cancel again | `409` |
| Order for unknown product | `404` |
| Quantity above stock | `409` |

That order POST is the proof that one deployed microservice called another.

---

## Phase 9 — Evidence for the report

Capture these now, while it is all fresh:

| Evidence | Where |
|---|---|
| Both Actions runs green | GitHub → Actions |
| EB environments Green | EB console |
| `Dockerrun.aws.json` uses an image tag = commit SHA | Actions run log, "Build Elastic Beanstalk bundle" step |
| Trivy table output | Actions run log |
| Health endpoint `{"status":"UP"}` | browser |
| Both Swagger UIs | browser |
| Order POST + stock change | browser or terminal |
| ECR image with SHA tag | ECR console |

Zero-downtime proof (optional but strong): with the environment Green, push a
one-line change and `curl` the health endpoint in a loop during the deploy — no
failed requests should appear.

---

## After setup — the daily loop

```
edit code → commit → push → Actions runs → environment updates → test URL
```

Only the changed service rebuilds, because each workflow filters on its own path.

---

## Troubleshooting

| Symptom | Cause | Fix |
|---|---|---|
| `Not authorized to perform sts:AssumeRoleWithWebIdentity` | Trust policy `sub` does not match `owner/repo:ref:refs/heads/main` | Fix `infra/github-oidc-trust-policy.json`, recreate the role |
| `Could not assume role` on `workflow_dispatch` | Same | Same; branch must be `main` |
| EB health Red, HTTP 502 | `SERVER_PORT` ≠ `ContainerPort` | Both must be `8080` |
| Health check failing | Path is `/` instead of `/actuator/health` | Check `.ebextensions`, redeploy |
| `CannotPullContainerError` / auth | Instance profile lacks ECR read | Re-run the `attach-role-policy` in 5.1 |
| Environment stuck "Updating" | Image pull is slow on first deploy | Wait; it is a 60 MB image on a t3.micro |
| Order service `503` | Cannot reach inventory | Check `INVENTORY_SERVICE_URL` and the security groups |
| Order service `404` on POST | No stock row for that product | POST the stock first |
| App starts but DB errors | RDS security group missing the `awseb` inbound rule | 5.2 |
| `Invalid option specification` on deploy | Single-instance environment | Recreate as load balanced |
| Trivy blocks build | Fixable CRITICAL CVE in base image | Update base image, or `exit-code: "0"` |

---

## Cost and cleanup

Running while you demo: roughly **$30–45/month** equivalent — 2 EB environments
with load balancers, 2 t3.micro instances, 1 db.t4g.micro, ECR storage.

Tear down in this order when finished:

```bash
# 1. environments (deletes instances, load balancers, ASGs)
aws elasticbeanstalk terminate-environment --environment-name luxeretail-inventory-env
aws elasticbeanstalk terminate-environment --environment-name luxeretail-order-env

# 2. applications
aws elasticbeanstalk delete-application --application-name luxeretail-inventory --terminate-env-by-force
aws elasticbeanstalk delete-application --application-name luxeretail-order --terminate-env-by-force

# 3. database (console is easier; disable deletion protection first)
# 4. ECR
aws ecr delete-repository --repository-name inventory-service --force
aws ecr delete-repository --repository-name order-service --force

# 5. role and OIDC provider (only if not used by your other project)
aws iam delete-role-policy --role-name luxeretail-github-actions --policy-name luxeretail-deploy
aws iam delete-role --role-name luxeretail-github-actions
```

Leave the OIDC provider alone if your other project relies on it.
