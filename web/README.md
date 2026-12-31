# CloudScale web

Use Node.js 24 and run the following from `web/` with the API listening on port 8080. The Vite development server proxies both HTTP and WebSocket requests under `/api`.

```sh
npm ci
npm run dev
```

Use **Explore demo** on the sign-in page to create an isolated organisation with sample workloads. Each visit through this button registers a new user with random credentials. Logging out ends access to the demo account. Its data remains in the backing database. Use **Create account** to create a workspace you can return to.

The command palette opens with Ctrl+K or ⌘+K. Choose a metric card to chart its history. The time range and theme are saved locally. A scoped STOMP subscription invalidates active metric queries on ingestion, with four-second polling as a fallback.

## Validation

```sh
npm test
npm run build
npm audit --audit-level=high
npx playwright install chromium
npm run test:e2e
```

The browser suite starts a dedicated Vite server on port 4178 and requires the running API. Use an isolated development database. The tests create demo accounts, simulate actions in their sample clusters and download telemetry. Set `CHROMIUM_PATH` to a compatible installed Chromium executable to skip the browser download. The accessibility test scans the populated overview with selected axe WCAG rules. It does not certify the entire application.

The production build checks an aggregate gzip budget of 400 KiB for scripts and 12 KiB for styles, including the lazy-loaded chart library. Static fonts and images are outside this budget.

## API contract

After changing API records, start the updated API and run `npm run api:generate`. This regenerates `src/schema.generated.ts` from the local Springdoc endpoint using the pinned OpenAPI CLI. Review the diff and run the build before committing it. The application uses generated DTOs and hand-written query hooks. Springdoc leaves some response fields optional, so the UI explicitly models fields such as nullable request rates and missing HPA bounds.

To run browser checks against the Compose stack, set `TEST_WEB_URL=http://localhost:5173` instead. Playwright then skips its own Vite server.
