# CloudScale AI

A Java 25 control plane, React 19 console and outbound Kubernetes agent for predictive scaling.

## Development

Run `./dev` with Docker Compose v2 and OpenSSL. Open localhost:5173 after the API reports healthy. Local database and object credentials are generated in the ignored .env.local on first run. The stack exposes only loopback HTTP and is for development.

If container builds cannot resolve package registries, build on a host with JDK 25 and Node 24 and package the resulting files. Repeat both build steps after code changes.

```sh
./gradlew :api:bundle
(cd web && npm ci && npm run build)
PREBUILT=1 ./dev -d
```

For faster iteration with JDK 25 and Node 24, run `COOKIE_SECURE=false ./gradlew :api:bootRun` and in another terminal run `cd web && npm ci && npm run dev`. This uses a local H2 file. Use a single host name for the browser, and keep secure cookies enabled behind production HTTPS.

Run `./gradlew test :api:bundle` and `cd web && npm test && npm run build`. The API provides /actuator/health and /v3/api-docs.

## Try the product

1. Choose **Explore demo** to generate an isolated sample workspace. The samples are synthetic. Use **Create account** for a persistent login. The first user owns the new organisation.
2. Switch signals on **Overview**, inspect continuity under **Telemetry**, and run a CPU forecast in **Predictions**. **Backtesting** shows the measured baseline error and coverage. The model centre distinguishes serving baselines from offline candidates.
3. On **Scaling**, evaluate the policy. To demonstrate a spike on the sample checkout API, use Recommend mode with a CPU target of 0.25. Review the reasons. A hold is a valid result if the samples or forecast fail quality checks. Demo approvals record a simulation and never dispatch commands.
4. Inspect **Audit log**, try the emergency freeze, compare strategies under **Simulation** and export CSV. Estimates use observed request prices for the last 14 days, excluding gaps.
5. For real monitoring, register a cluster in **Infrastructure** and follow the [agent instructions](agent/README.md). Enrollment codes expire in 15 minutes. Real workloads start in Observe mode. The default install has no Kubernetes write permissions.

## Verification and operations

- [Web development, browser tests and accessibility](web/README.md)
- [Training, artifact checks and optional MLflow tracking](analytics/README.md)
- [Synthetic forecast benchmark](analytics/BENCHMARK.md)
- [Deployment, safety, restore and limitations](docs/operations.md)

The checks in `tests/` create users and data. Use an isolated test database. After building the bundle, run `tests/run-signed` with JDK 25, Python 3 with cryptography, OpenSSL and curl. It starts a separate in-memory server with an ephemeral key and verifies authorization, enrollment, ingestion, forecasts, four-eyes approval and signed command delivery. A simulated client reports application, verification and lease restoration. The agent's independent Fabric8 tests exercise actual patch construction against a mock Kubernetes API.
