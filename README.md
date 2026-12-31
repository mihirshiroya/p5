# CloudScale AI

A Java 25 control plane, React 19 console and outbound Kubernetes agent for predictive scaling.

## Development

Run `./dev` with Docker Compose v2 and OpenSSL. Open localhost:5173 after the API reports healthy. Local database and object credentials are generated in the ignored .env.local on first run. The stack exposes only loopback HTTP and is for development.

For faster iteration with JDK 25 and Node 24, run `COOKIE_SECURE=false ./gradlew :api:bootRun` and in another terminal run `cd web && npm ci && npm run dev`. This uses a local H2 file. Use a single host name for the browser, and keep secure cookies enabled behind production HTTPS.

Run `./gradlew test :api:bundle` and `cd web && npm test && npm run build`. The API provides /actuator/health and /v3/api-docs.
