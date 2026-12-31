# Operations and release status

CloudScale is a development implementation. Treat the API, agent and web app as one version. Publish immutable images only after testing them together. No default installation is suitable for public Internet exposure.

## Services and credentials

Compose creates a TimescaleDB volume, Redis sessions, object storage and the API and web containers. SeaweedFS is provisioned for future report and artifact storage. Current CSV exports stream directly, and the trainer writes local artifacts. Keep .env.local private and preserve it with the database. The database initialization script runs on an empty volume. Existing databases need a migration owner, the application role from deploy/postgres/roles.sh and equivalent grants before migration. The runtime role must have neither superuser nor BYPASSRLS. Restrict migration credentials to a separate migration job for production.

- Serve the SPA and /api on one HTTPS origin, forwarding WebSocket upgrades. Keep COOKIE_SECURE true outside loopback development. Require client certificates at the agent ingress, verify the issuing CA, and prevent direct network access to the backend. Agent enrollment uses HTTPS JSON with a bearer secret after enrollment. The API trusts the ingress to enforce mTLS.
- Keep PostgreSQL, Redis and object storage private. Use encrypted volumes and protected network connections. Redis is enabled by SPRING_DATA_REDIS_HOST. The standalone configuration uses servlet sessions and H2. The Compose database uses application scope checks plus row policies for workloads, forecasts, policies, recommendations, incidents and audit. Identity lookup, registration and raw telemetry rely on application authorization. Sessions and keys must be treated as bearer credentials.
- Rate-limit auth and expensive analytics at the edge. Cap request sizes and concurrency. Restrict actuator, API documentation and ingress routes. Keep generated demo accounts in disposable environments only. A sample workspace persists after sign-out.
- With no OLLAMA_MODEL the assistant formats measured summaries locally. Setting OLLAMA_MODEL enables Spring AI. OLLAMA_URL defaults to the local Ollama daemon. Only configure a trusted internal endpoint. The user's question and a scoped numeric summary leave the process. Replies are advisory. The model receives no callable tool, log text or credentials.
- Runtime secrets belong in a secret manager. The Ed25519 signing key for live writes is CLOUDSCALE_SIGNING_KEY, base64 of PKCS#8 DER. Set the corresponding public key only on opted-in agents. Never share a development key with production. The service refuses live approval without a key. Keep FOUR_EYES true so another authorised user must approve.

## Safety and recovery

Before enabling any write role, validate the current HPA, capacity, CPU requests and read-only history on a disposable cluster. Check namespace permission boundaries. Forecasts need at least seven continuous days, CPU and traffic coverage within the quality gate, fresh samples and a healthy agent. Missing request throughput holds scaling. The sample nginx workload has no Micrometer counter by default. Use an instrumented service to exercise this path. Only increases to annotated HPA floors are executable. The command expires with its forecast and the lease lasts 15 minutes. Both the control plane and the agent check bounds.

1. Freeze the organisation before maintenance. Freeze cancels pending and queued proposals. Already delivered commands can still be applied until expiry. Check the HPA and its annotations directly. Do not manually reduce replica counts when capacity is uncertain.
2. If the control plane fails, HPA remains reactive and the running agent reconciles signed leases. On a readiness failure, investigate unschedulable pods, quotas and image pulls. If the agent stops, operators must inspect and safely reconcile the original floor. Treat SENT without a report as unknown. Reconcile the live managed resource and audit history before resuming. No automatic retries of uncertain writes.
3. For backups, take an encrypted pg_dump in custom format including the Timescale catalog and archive the exact application and database versions. Back up credentials separately. Restore into an isolated database with the matching Timescale extension using timescaledb_pre_restore(), pg_restore without parallelism, and timescaledb_post_restore(). Keep outgoing commands disabled. Compare counts, latest sample time, audit history and Flyway checksums. Recreate application roles and verify RLS before traffic cutover.
4. Upgrade one observer agent first. Verify enrollment persistence, heartbeat recovery, timestamps and HPA read access. Do not change signing keys while leases are outstanding. Roll back to the previous compatible image if checks fail.

## Remaining release gates

- No live Kubernetes acceptance run, 24-hour soak, comparative HPA load study, incident precision/recall evaluation, production restore drill, security assessment, or complete WCAG audit. Published performance and availability goals are unverified. The test suite exercises representative access paths rather than an exhaustive role matrix.
- Local accounts support password login, invitations and scoped read keys. Email delivery, verification and recovery, enterprise identity federation, MFA, passkeys, team administration, SCIM, quota enforcement and comprehensive row policies remain open. The outbound agent lacks gRPC and automated certificate and bearer renewal.
- The worker supports standalone XGBoost training. Model promotion is a library workflow. Persistent registry integration, isolated serving of trained models, LightGBM, ONNX and scheduled retraining remain open. The API uses measured baselines. Automated mode, direct Deployment scaling, GitOps and KEDA writes are unavailable.
- SLO evaluation and external notifications, advanced cost allocation, scheduled PDF/XLSX delivery, ChatOps, MCP, Terraform and production orchestration are incomplete. The worker and inference Spring profiles are non-web scaffolding. Use the documented training CLI and API for now.

## Deployment checks

The control chart expects a dedicated namespace with the service name `api` free. Provide the `cloudscale-runtime` secret with SPRING_DATASOURCE_URL, SPRING_DATASOURCE_USERNAME, SPRING_DATASOURCE_PASSWORD, SPRING_DATA_REDIS_HOST and the Flyway settings. Configure SPRING_FLYWAY_ENABLED=false if the schema was migrated independently. Install only behind a secured ingress. Provide separate ingress rules for the authenticated agent path, and block /api/v1/agent on browser ingress. Nginx applies an authentication rate limit per peer. Configure trusted proxy addresses explicitly if it sits behind another proxy. Use one API replica until replacing the in-process notification broker with a shared relay.

```sh
helm lint deploy/control --set apiImage=example/api:v1,webImage=example/web:v1
helm lint deploy/agent --set endpoint=https://control.example
helm template test deploy/agent --set endpoint=https://control.example,writer.namespace=restricted,writer.publicKey=example
```

For a disposable TimescaleDB integration database, run the browser and agent checks against the non-owner application role. Run `psql -v ON_ERROR_STOP=1 -f tests/isolation.sql` as the migration owner on the seeded database. Inside a separate, disposable TimescaleDB container populated by the suite in the postgres database, run `sh tests/restore.sh` as an account with access to postgres. This creates a fresh restore database and compares five nonempty table counts. The restore database remains for inspection. This local smoke test does not measure recovery targets.

## Local verification record

The packaged development stack was exercised with Java 25, Node 24, TimescaleDB 2.22 on PostgreSQL 17 and Redis 8. The source-build container could not resolve Maven Central in the cloud build network. The prebuilt Compose path packages the same host-built API bundle and SPA without dependency downloads in build stages. S3 storage uses SeaweedFS on the private Compose network.

- 23 Java tests and four frontend unit tests passed. Two Playwright flows passed against the packaged stack, including a sample approval, emergency freeze, audit trail, simulation and CSV download. The accessibility scan covers the overview only.
- The signed integration harness passed with H2 and again with a restricted PostgreSQL role and Redis sessions. It supplied 11,001 telemetry minutes, checked rejection of self-approval, verified the Ed25519 signature independently and reported the lease lifecycle without touching a cluster.
- PostgreSQL policy assertions passed, including the unbound role check, audit privileges and a cross-tenant insert attempt. A disposable dump/restore matched two organisations, five workloads, 11,001 telemetry rows, 29 audit rows and three recommendations.
- Helm 3.18.6 linted both charts and rendered the agent writer configuration. Cluster installation and cloud publication were not performed.
- The private S3 endpoint rejected anonymous requests and accepted an authenticated bucket listing.
