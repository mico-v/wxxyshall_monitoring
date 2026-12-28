import { bindings, defineConfig } from "cf/config";
import * as entrypoint from "./src/index.ts" with { type: "cf-worker" };

export default defineConfig({
  worker: {
    name: "wxxyshall-edge",
    compatibilityDate: "2026-12-28",
    entrypoint,
    domains: ["wxxyshall.mioc.cc"],
    workersDev: false,
    observability: {
      enabled: true,
      headSamplingRate: 0.1,
    },
    env: {
      ANALYTICS_RATE_LIMITER: bindings.rateLimit({
        namespace: "41009",
        simple: { limit: 10, period: 60 },
      }),
      ARTIFACTS: bindings.r2({ name: "wxxyshall-distribution" }),
      PUBLIC_ORIGIN: bindings.text("https://wxxyshall.mioc.cc"),
      RELEASE_ADMIN_TOKEN: bindings.secret(),
    },
  },
});
