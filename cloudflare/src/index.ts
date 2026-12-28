const SERVICE_NAME = "wxxyshall-edge";
const SCHEMA_VERSION = 1;
const ANALYTICS_FORMAT = "wxxyshall-anonymous-analytics-v1";
const ANALYTICS_ENDPOINT = "/v1/analytics/forecast";
const MAX_ANALYTICS_BYTES = 16 * 1024 * 1024;
const MAX_MANIFEST_BYTES = 256 * 1024;
const MAX_RELEASE_BYTES = 95 * 1024 * 1024;
const MAX_RELEASE_ARTIFACTS = 32;
const RELEASE_REPOSITORY = "mico-v/wxxyshall_monitoring";
const COMPONENTS = new Set(["android", "server"]);
const TAG_PATTERN = /^v[0-9]+(?:\.[0-9]+){1,3}(?:[-+][0-9A-Za-z.-]+)?$/;
const VERSION_NAME_PATTERN = /^[0-9]+(?:\.[0-9]+){1,3}(?:\+[0-9A-Za-z.-]+)?$/;
const FILE_NAME_PATTERN = /^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$/;
const SHA256_PATTERN = /^[a-fA-F0-9]{64}$/;
const PACKAGE_PATTERN = /^com\.micov\.wxxyshall(?:\.debug)?$/;
const APP_VERSION_PATTERN = /^[0-9A-Za-z][0-9A-Za-z._+-]{0,63}$/;
const CONTENT_TYPE_PATTERN = /^[a-zA-Z0-9][a-zA-Z0-9.+-]*\/[a-zA-Z0-9][a-zA-Z0-9.+-]*(?:\s*;\s*[^"\\\r\n]{1,120})*$/;

type Component = "android" | "server";

type ReleaseArtifact = {
  name: string;
  sha256: string;
  size: number;
  contentType: string;
};

type ReleaseManifest = {
  schemaVersion: 1;
  component: Component;
  tagName: string;
  versionName: string;
  versionCode?: number;
  publishedAt: string;
  releaseUrl: string;
  notes: string;
  artifacts: ReleaseArtifact[];
};

export interface Env {
  ANALYTICS_RATE_LIMITER?: RateLimit;
  ARTIFACTS: R2Bucket;
  PUBLIC_ORIGIN: string;
  RELEASE_ADMIN_TOKEN: string;
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    try {
      return await handleRequest(request, env);
    } catch (error) {
      console.error("worker request failed", error instanceof Error ? error.name : "unknown");
      return json({ error: "internal_error" }, 500, { "Cache-Control": "no-store" });
    }
  },
} satisfies ExportedHandler<Env>;

export async function handleRequest(request: Request, env: Env): Promise<Response> {
  const url = new URL(request.url);
  const method = request.method.toUpperCase();

  if (method === "OPTIONS") {
    return new Response(null, {
      status: 204,
      headers: {
        Allow: "GET, HEAD, POST, PUT, OPTIONS",
        "Cache-Control": "no-store",
      },
    });
  }

  if (url.pathname === "/" && (method === "GET" || method === "HEAD")) {
    return json(
      {
        ok: true,
        service: SERVICE_NAME,
        schemaVersion: SCHEMA_VERSION,
        endpoints: {
          health: "/health",
          updates: "/v1/updates/{android|server}",
          downloads: "/downloads/releases/{android|server}/{tag}/{file}",
          analytics: ANALYTICS_ENDPOINT,
        },
      },
      200,
      { "Cache-Control": "no-store" },
      method === "HEAD",
    );
  }

  if (url.pathname === "/health" && (method === "GET" || method === "HEAD")) {
    return json(
      {
        ok: true,
        service: SERVICE_NAME,
        time: new Date().toISOString(),
      },
      200,
      { "Cache-Control": "no-store" },
      method === "HEAD",
    );
  }

  if (url.pathname.startsWith("/v1/updates/")) {
    if (method !== "GET" && method !== "HEAD") return methodNotAllowed("GET, HEAD");
    const component = parseComponent(url.pathname.slice("/v1/updates/".length));
    if (!component) return json({ error: "invalid_component" }, 400);
    return handleLatestRelease(request, env, component, method === "HEAD");
  }

  if (url.pathname.startsWith("/downloads/releases/")) {
    if (method !== "GET" && method !== "HEAD") return methodNotAllowed("GET, HEAD");
    return handleReleaseDownload(request, env, url.pathname, method === "HEAD");
  }

  if (url.pathname === ANALYTICS_ENDPOINT) {
    if (method !== "POST") return methodNotAllowed("POST");
    return handleAnalyticsUpload(request, env);
  }

  if (url.pathname.startsWith("/v1/admin/releases/")) {
    if (method !== "PUT") return methodNotAllowed("PUT");
    if (!(await isAuthorized(request, env.RELEASE_ADMIN_TOKEN))) {
      return json(
        { error: "unauthorized" },
        401,
        { "Cache-Control": "no-store", "WWW-Authenticate": 'Bearer realm="wxxyshall-release"' },
      );
    }
    const relative = url.pathname.slice("/v1/admin/releases/".length);
    const parts = relative.split("/");
    if (parts.length === 1) {
      return handleManifestPublish(request, env, parts[0]);
    }
    if (parts.length === 3) {
      return handleArtifactPublish(request, env, parts[0], parts[1], parts[2]);
    }
    return json({ error: "invalid_admin_path" }, 404);
  }

  return json({ error: "not_found" }, 404);
}

async function handleLatestRelease(
  request: Request,
  env: Env,
  component: Component,
  headOnly: boolean,
): Promise<Response> {
  const key = latestManifestKey(component);
  const object = await env.ARTIFACTS.get(key);
  if (!object) return json({ error: "release_not_found" }, 404, { "Cache-Control": "no-store" });

  if (etagMatches(request.headers.get("if-none-match"), object.httpEtag)) {
    return new Response(null, {
      status: 304,
      headers: {
        ETag: object.httpEtag,
        "Cache-Control": "public, max-age=60",
      },
    });
  }

  let manifest: ReleaseManifest;
  try {
    manifest = parseReleaseManifest(await object.json<unknown>(), component);
  } catch {
    console.error("stored release manifest is invalid", { component });
    return json({ error: "invalid_stored_manifest" }, 502, { "Cache-Control": "no-store" });
  }

  const origin = publicOrigin(env, request.url);
  const responseBody = {
    ...manifest,
    artifacts: manifest.artifacts.map((artifact) => ({
      ...artifact,
      url: `${origin}/downloads/releases/${component}/${encodeURIComponent(manifest.tagName)}/${encodeURIComponent(artifact.name)}`,
    })),
  };

  return json(
    responseBody,
    200,
    {
      ETag: object.httpEtag,
      "Cache-Control": "public, max-age=60",
    },
    headOnly,
  );
}

async function handleReleaseDownload(
  request: Request,
  env: Env,
  pathname: string,
  headOnly: boolean,
): Promise<Response> {
  const relative = pathname.slice("/downloads/releases/".length);
  const parts = relative.split("/");
  if (parts.length !== 3) return json({ error: "not_found" }, 404);

  const [componentValue, tag, fileName] = parts;
  const component = parseComponent(componentValue);
  if (!component || !TAG_PATTERN.test(tag) || !isSafeFileName(fileName)) {
    return json({ error: "invalid_release_path" }, 400);
  }

  const key = releaseArtifactKey(component, tag, fileName);
  const object = headOnly ? await env.ARTIFACTS.head(key) : await env.ARTIFACTS.get(key);
  if (!object) return json({ error: "artifact_not_found" }, 404);

  if (etagMatches(request.headers.get("if-none-match"), object.httpEtag)) {
    return new Response(null, {
      status: 304,
      headers: {
        ETag: object.httpEtag,
        "Cache-Control": "public, max-age=31536000, immutable",
      },
    });
  }

  const headers = new Headers({
    "Content-Type": object.httpMetadata?.contentType || contentTypeForFile(fileName),
    "Content-Length": String(object.size),
    "Content-Disposition": `attachment; filename="${fileName}"`,
    ETag: object.httpEtag,
    "Cache-Control": "public, max-age=31536000, immutable",
    "Accept-Ranges": "none",
  });
  const responseBody =
    !headOnly && "body" in object
      ? (object as R2ObjectBody).body
      : null;
  return new Response(responseBody, {
    status: 200,
    headers,
  });
}

async function handleArtifactPublish(
  request: Request,
  env: Env,
  componentValue: string,
  tag: string,
  fileName: string,
): Promise<Response> {
  const component = parseComponent(componentValue);
  if (!component || !TAG_PATTERN.test(tag) || !isSafeFileName(fileName)) {
    return json({ error: "invalid_release_path" }, 400, { "Cache-Control": "no-store" });
  }

  const declaredLength = parseDeclaredLength(request, MAX_RELEASE_BYTES);
  if (declaredLength === null) {
    return json(
      { error: "content_length_required_or_too_large" },
      411,
      { "Cache-Control": "no-store" },
    );
  }
  if (!request.body) {
    return json({ error: "empty_body" }, 400, { "Cache-Control": "no-store" });
  }

  const sha256 = request.headers.get("x-wxxyshall-sha256")?.trim().toLowerCase() || "";
  if (!SHA256_PATTERN.test(sha256)) {
    return json({ error: "invalid_sha256" }, 400, { "Cache-Control": "no-store" });
  }

  const contentType =
    safeContentType(request.headers.get("content-type")) || contentTypeForFile(fileName);
  const key = releaseArtifactKey(component, tag, fileName);
  const stored = await env.ARTIFACTS.put(key, request.body, {
    httpMetadata: {
      contentType,
      cacheControl: "public, max-age=31536000, immutable",
    },
    customMetadata: {
      component,
      tag,
      sha256,
    },
  });

  return json(
    {
      ok: true,
      key,
      size: stored.size,
      sha256,
      etag: stored.httpEtag,
    },
    201,
    { "Cache-Control": "no-store" },
  );
}

async function handleManifestPublish(
  request: Request,
  env: Env,
  componentValue: string,
): Promise<Response> {
  const component = parseComponent(componentValue);
  if (!component) {
    return json({ error: "invalid_component" }, 400, { "Cache-Control": "no-store" });
  }
  const declaredLength = parseDeclaredLength(request, MAX_MANIFEST_BYTES);
  if (declaredLength === null) {
    return json(
      { error: "content_length_required_or_too_large" },
      411,
      { "Cache-Control": "no-store" },
    );
  }

  const body = await request.arrayBuffer();
  if (body.byteLength === 0 || body.byteLength !== declaredLength) {
    return json({ error: "invalid_content_length" }, 400, { "Cache-Control": "no-store" });
  }

  let manifest: ReleaseManifest;
  try {
    const raw = JSON.parse(new TextDecoder().decode(body)) as unknown;
    manifest = parseReleaseManifest(raw, component);
  } catch (error) {
    return json(
      { error: "invalid_manifest", detail: manifestErrorDetail(error) },
      400,
      { "Cache-Control": "no-store" },
    );
  }

  const verified = await verifyPublishedArtifacts(env, manifest);
  if (verified) return json({ error: verified }, 409, { "Cache-Control": "no-store" });

  const stored = await env.ARTIFACTS.put(
    latestManifestKey(component),
    JSON.stringify(manifest),
    {
      httpMetadata: {
        contentType: "application/json; charset=utf-8",
        cacheControl: "public, max-age=60",
      },
      customMetadata: {
        component,
        tag: manifest.tagName,
      },
    },
  );

  return json(
    {
      ok: true,
      component,
      tagName: manifest.tagName,
      artifactCount: manifest.artifacts.length,
      etag: stored.httpEtag,
    },
    200,
    { "Cache-Control": "no-store" },
  );
}

async function handleAnalyticsUpload(request: Request, env: Env): Promise<Response> {
  if (env.ANALYTICS_RATE_LIMITER) {
    const actor = request.headers.get("cf-connecting-ip")?.trim() || "local";
    const limited = await env.ANALYTICS_RATE_LIMITER.limit({
      key: `analytics-forecast:${actor}`,
    });
    if (!limited.success) {
      return json(
        { error: "rate_limited" },
        429,
        { "Cache-Control": "no-store", "Retry-After": "60" },
      );
    }
  }
  const contentType = request.headers.get("content-type")?.split(";", 1)[0].trim().toLowerCase();
  if (contentType !== "application/zip") {
    return json({ error: "unsupported_media_type" }, 415, { "Cache-Control": "no-store" });
  }
  if (request.headers.get("x-wxxyshall-format")?.trim() !== ANALYTICS_FORMAT) {
    return json({ error: "unsupported_analytics_format" }, 415, { "Cache-Control": "no-store" });
  }

  const packageName = request.headers.get("x-wxxyshall-package")?.trim() || "";
  if (!PACKAGE_PATTERN.test(packageName)) {
    return json({ error: "invalid_package" }, 400, { "Cache-Control": "no-store" });
  }
  const appVersion = request.headers.get("x-wxxyshall-app-version")?.trim() || "";
  if (!APP_VERSION_PATTERN.test(appVersion)) {
    return json({ error: "invalid_app_version" }, 400, { "Cache-Control": "no-store" });
  }

  const declaredLength = parseDeclaredLength(request, MAX_ANALYTICS_BYTES);
  if (declaredLength === null) {
    return json(
      { error: "content_length_required_or_too_large" },
      411,
      { "Cache-Control": "no-store" },
    );
  }

  const body = await request.arrayBuffer();
  if (body.byteLength !== declaredLength) {
    return json({ error: "invalid_content_length" }, 400, { "Cache-Control": "no-store" });
  }
  if (!hasZipSignature(body)) {
    return json({ error: "invalid_zip" }, 400, { "Cache-Control": "no-store" });
  }

  const now = new Date();
  const requestId = crypto.randomUUID();
  const datePath = now.toISOString().slice(0, 10).replaceAll("-", "/");
  const key = `analytics/forecast/v1/${datePath}/${now.getTime()}-${requestId}.zip`;
  await env.ARTIFACTS.put(key, body, {
    httpMetadata: {
      contentType: "application/zip",
      cacheControl: "private, no-store",
    },
    customMetadata: {
      format: ANALYTICS_FORMAT,
      package: packageName,
      appVersion,
      uploadedAt: now.toISOString(),
    },
  });

  return json(
    {
      ok: true,
      requestId,
    },
    201,
    { "Cache-Control": "no-store" },
  );
}

function parseReleaseManifest(raw: unknown, expectedComponent: Component): ReleaseManifest {
  if (!isRecord(raw)) throw new Error("manifest must be an object");
  const schemaVersion = finiteInteger(raw.schemaVersion);
  if (schemaVersion !== SCHEMA_VERSION) throw new Error("unsupported schema version");

  const component = parseComponent(raw.component);
  if (!component || component !== expectedComponent) throw new Error("component mismatch");

  const tagName = requiredString(raw.tagName, 80);
  if (!TAG_PATTERN.test(tagName)) throw new Error("invalid tag name");

  const versionName = requiredString(raw.versionName, 64);
  if (!VERSION_NAME_PATTERN.test(versionName)) throw new Error("invalid version name");

  const publishedAt = requiredString(raw.publishedAt, 64);
  if (Number.isNaN(Date.parse(publishedAt))) throw new Error("invalid publish time");

  let versionCode: number | undefined;
  if (component === "android") {
    const parsedCode = finiteInteger(raw.versionCode);
    if (parsedCode === null || parsedCode <= 0 || parsedCode > 2_147_483_647) {
      throw new Error("invalid Android version code");
    }
    versionCode = parsedCode;
  } else if (raw.versionCode !== undefined && raw.versionCode !== null) {
    const parsedCode = finiteInteger(raw.versionCode);
    if (parsedCode === null || parsedCode <= 0) throw new Error("invalid version code");
    versionCode = parsedCode;
  }

  if (!Array.isArray(raw.artifacts) || raw.artifacts.length === 0) {
    throw new Error("artifacts are required");
  }
  if (raw.artifacts.length > MAX_RELEASE_ARTIFACTS) {
    throw new Error("too many artifacts");
  }

  const artifacts: ReleaseArtifact[] = [];
  const seenNames = new Set<string>();
  for (const value of raw.artifacts) {
    if (!isRecord(value)) throw new Error("artifact must be an object");
    const name = requiredString(value.name, 128);
    if (!isSafeFileName(name) || seenNames.has(name.toLowerCase())) {
      throw new Error("invalid or duplicate artifact name");
    }
    const sha256 = requiredString(value.sha256, 64).toLowerCase();
    if (!SHA256_PATTERN.test(sha256)) throw new Error("invalid artifact sha256");
    const size = finiteInteger(value.size);
    if (size === null || size <= 0 || size > MAX_RELEASE_BYTES) {
      throw new Error("invalid artifact size");
    }
    const parsedContentType = requiredString(value.contentType, 160);
    if (!CONTENT_TYPE_PATTERN.test(parsedContentType)) {
      throw new Error("invalid artifact content type");
    }
    seenNames.add(name.toLowerCase());
    artifacts.push({ name, sha256, size, contentType: parsedContentType });
  }

  if (component === "android" && !artifacts.some((artifact) => artifact.name.endsWith(".apk"))) {
    throw new Error("Android release requires an APK artifact");
  }

  return {
    schemaVersion: SCHEMA_VERSION,
    component,
    tagName,
    versionName,
    ...(versionCode === undefined ? {} : { versionCode }),
    publishedAt,
    releaseUrl: `https://github.com/${RELEASE_REPOSITORY}/releases/tag/${tagName}`,
    notes: sanitizeNotes(raw.notes),
    artifacts,
  };
}

async function verifyPublishedArtifacts(
  env: Env,
  manifest: ReleaseManifest,
): Promise<string | null> {
  const checks = await Promise.all(
    manifest.artifacts.map(async (artifact) => {
      const object = await env.ARTIFACTS.head(
        releaseArtifactKey(manifest.component, manifest.tagName, artifact.name),
      );
      if (!object) return `artifact_missing:${artifact.name}`;
      if (object.size !== artifact.size) return `artifact_size_mismatch:${artifact.name}`;
      const uploadedSha = object.customMetadata?.sha256?.toLowerCase();
      if (!uploadedSha || uploadedSha !== artifact.sha256) {
        return `artifact_sha256_mismatch:${artifact.name}`;
      }
      return null;
    }),
  );
  return checks.find((value): value is string => value !== null) ?? null;
}

function parseComponent(value: unknown): Component | null {
  return typeof value === "string" && COMPONENTS.has(value) ? (value as Component) : null;
}

function finiteInteger(value: unknown): number | null {
  return typeof value === "number" && Number.isSafeInteger(value) ? value : null;
}

function requiredString(value: unknown, maxLength: number): string {
  if (typeof value !== "string") throw new Error("string field is required");
  const trimmed = value.trim();
  if (!trimmed || trimmed.length > maxLength) throw new Error("string field length is invalid");
  return trimmed;
}

function sanitizeNotes(value: unknown): string {
  if (typeof value !== "string") return "";
  return value
    .replaceAll("\r\n", "\n")
    .replaceAll("\r", "\n")
    .replaceAll("\u0000", "")
    .trim()
    .slice(0, 2000);
}

function manifestErrorDetail(error: unknown): string {
  if (!(error instanceof Error)) return "invalid_manifest";
  return error.message.replaceAll(/[^a-zA-Z0-9 _:.-]/g, "_").slice(0, 160);
}

function parseDeclaredLength(request: Request, maxBytes: number): number | null {
  const raw = request.headers.get("content-length");
  if (!raw || !/^[0-9]+$/.test(raw)) return null;
  const value = Number(raw);
  if (!Number.isSafeInteger(value) || value <= 0 || value > maxBytes) return null;
  return value;
}

function isSafeFileName(name: string): boolean {
  return FILE_NAME_PATTERN.test(name) && !name.includes("..");
}

function safeContentType(value: string | null): string | null {
  if (!value) return null;
  const normalized = value.trim();
  return CONTENT_TYPE_PATTERN.test(normalized) ? normalized : null;
}

function contentTypeForFile(name: string): string {
  const lower = name.toLowerCase();
  if (lower.endsWith(".apk")) return "application/vnd.android.package-archive";
  if (lower.endsWith(".gz")) return "application/gzip";
  if (lower.endsWith(".zip")) return "application/zip";
  if (lower.endsWith(".json")) return "application/json";
  if (lower.endsWith(".txt")) return "text/plain; charset=utf-8";
  return "application/octet-stream";
}

function releaseArtifactKey(component: Component, tag: string, fileName: string): string {
  return `releases/${component}/${tag}/${fileName}`;
}

function latestManifestKey(component: Component): string {
  return `releases/${component}/latest.json`;
}

function publicOrigin(env: Env, requestUrl: string): string {
  const configured = env.PUBLIC_ORIGIN?.trim().replace(/\/+$/, "");
  return configured || new URL(requestUrl).origin;
}

function hasZipSignature(body: ArrayBuffer): boolean {
  if (body.byteLength < 4) return false;
  const bytes = new Uint8Array(body, 0, 4);
  return (
    (bytes[0] === 0x50 && bytes[1] === 0x4b && bytes[2] === 0x03 && bytes[3] === 0x04) ||
    (bytes[0] === 0x50 && bytes[1] === 0x4b && bytes[2] === 0x05 && bytes[3] === 0x06) ||
    (bytes[0] === 0x50 && bytes[1] === 0x4b && bytes[2] === 0x07 && bytes[3] === 0x08)
  );
}

async function isAuthorized(request: Request, configuredToken: string | undefined): Promise<boolean> {
  const expected = configuredToken?.trim() || "";
  if (!expected) return false;
  const authorization = request.headers.get("authorization") || "";
  if (!authorization.startsWith("Bearer ")) return false;
  const provided = authorization.slice("Bearer ".length).trim();
  if (!provided) return false;

  const encoder = new TextEncoder();
  const [providedDigest, expectedDigest] = await Promise.all([
    crypto.subtle.digest("SHA-256", encoder.encode(provided)),
    crypto.subtle.digest("SHA-256", encoder.encode(expected)),
  ]);
  const left = new Uint8Array(providedDigest);
  const right = new Uint8Array(expectedDigest);
  if (left.length !== right.length) return false;
  let difference = 0;
  for (let index = 0; index < left.length; index += 1) {
    difference |= left[index] ^ right[index];
  }
  return difference === 0;
}

function etagMatches(header: string | null, etag: string): boolean {
  if (!header) return false;
  return header
    .split(",")
    .map((value) => value.trim())
    .some((value) => value === "*" || value === etag || value.replace(/^W\//, "") === etag);
}

function methodNotAllowed(allow: string): Response {
  return json({ error: "method_not_allowed" }, 405, {
    Allow: allow,
    "Cache-Control": "no-store",
  });
}

function json(
  value: unknown,
  status = 200,
  headers: Record<string, string> = {},
  headOnly = false,
): Response {
  return new Response(headOnly ? null : JSON.stringify(value), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
      "Referrer-Policy": "no-referrer",
      "Content-Security-Policy": "default-src 'none'; frame-ancestors 'none'",
      "X-Wxxyshall-Service": SERVICE_NAME,
      ...headers,
    },
  });
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}
