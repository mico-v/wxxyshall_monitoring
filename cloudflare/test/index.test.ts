import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import test from "node:test";

import { handleRequest, type Env } from "../src/index.ts";

type StoredObject = {
  bytes: Uint8Array;
  httpMetadata?: {
    contentType?: string;
    cacheControl?: string;
  };
  customMetadata?: Record<string, string>;
  httpEtag: string;
  size: number;
};

class MemoryR2Bucket {
  private readonly objects = new Map<string, StoredObject>();

  async put(
    key: string,
    value:
      | ReadableStream
      | string
      | ArrayBuffer
      | ArrayBufferView
      | Blob
      | null,
    options: {
      httpMetadata?: { contentType?: string; cacheControl?: string };
      customMetadata?: Record<string, string>;
    } = {},
  ) {
    const bytes = await bytesOf(value);
    const etag = `"${createHash("sha256").update(bytes).digest("hex").slice(0, 20)}"`;
    const stored: StoredObject = {
      bytes,
      httpMetadata: options.httpMetadata,
      customMetadata: options.customMetadata,
      httpEtag: etag,
      size: bytes.byteLength,
    };
    this.objects.set(key, stored);
    return this.objectValue(key, stored, false);
  }

  async get(key: string) {
    const stored = this.objects.get(key);
    return stored ? this.objectValue(key, stored, true) : null;
  }

  async head(key: string) {
    const stored = this.objects.get(key);
    return stored ? this.objectValue(key, stored, false) : null;
  }

  keys(): string[] {
    return [...this.objects.keys()];
  }

  private objectValue(key: string, stored: StoredObject, withBody: boolean) {
    return {
      key,
      version: "1",
      size: stored.size,
      etag: stored.httpEtag.slice(1, -1),
      httpEtag: stored.httpEtag,
      uploaded: new Date(),
      httpMetadata: stored.httpMetadata,
      customMetadata: stored.customMetadata,
      checksums: {},
      ...(withBody
        ? {
            body: new Response(stored.bytes).body,
            async json<T>() {
              return JSON.parse(new TextDecoder().decode(stored.bytes)) as T;
            },
          }
        : {}),
    };
  }
}

async function bytesOf(value: Parameters<MemoryR2Bucket["put"]>[1]): Promise<Uint8Array> {
  if (value === null) return new Uint8Array();
  if (typeof value === "string") return new TextEncoder().encode(value);
  if (value instanceof ArrayBuffer) return new Uint8Array(value.slice(0));
  if (ArrayBuffer.isView(value)) {
    return new Uint8Array(
      value.buffer.slice(value.byteOffset, value.byteOffset + value.byteLength),
    );
  }
  if (value instanceof Blob) return new Uint8Array(await value.arrayBuffer());
  return new Uint8Array(await new Response(value).arrayBuffer());
}

const ADMIN_TOKEN = "test-release-admin-token";

function makeEnv() {
  const bucket = new MemoryR2Bucket();
  const env: Env = {
    ARTIFACTS: bucket as unknown as Env["ARTIFACTS"],
    PUBLIC_ORIGIN: "https://wxxyshall.mioc.cc",
    RELEASE_ADMIN_TOKEN: ADMIN_TOKEN,
  };
  return { bucket, env };
}

function request(
  path: string,
  options: RequestInit & { headers?: Record<string, string> } = {},
): Request {
  return new Request(`https://wxxyshall.mioc.cc${path}`, options);
}

function publishHeaders(bodyLength: number, contentType = "application/zip"): Record<string, string> {
  return {
    Authorization: `Bearer ${ADMIN_TOKEN}`,
    "Content-Type": contentType,
    "Content-Length": String(bodyLength),
  };
}

async function uploadArtifact(
  env: Env,
  component: "android" | "server",
  tag: string,
  name: string,
  bytes: Uint8Array,
  contentType: string,
) {
  return handleRequest(
    request(`/v1/admin/releases/${component}/${tag}/${name}`, {
      method: "PUT",
      headers: {
        ...publishHeaders(bytes.byteLength, contentType),
        "X-Wxxyshall-SHA256": sha256(bytes),
      },
      body: bytes,
    }),
    env,
  );
}

function manifestFor(
  component: "android" | "server",
  tag: string,
  artifacts: Array<{ name: string; bytes: Uint8Array; contentType: string }>,
) {
  return {
    schemaVersion: 1,
    component,
    tagName: tag,
    versionName: tag.replace(/^v/, ""),
    ...(component === "android" ? { versionCode: 11 } : {}),
    publishedAt: "2026-12-28T04:00:00.000Z",
    notes: "Security and update distribution improvements.",
    artifacts: artifacts.map((artifact) => ({
      name: artifact.name,
      sha256: sha256(artifact.bytes),
      size: artifact.bytes.byteLength,
      contentType: artifact.contentType,
    })),
  };
}

function sha256(bytes: Uint8Array): string {
  return createHash("sha256").update(bytes).digest("hex");
}

async function responseJson(response: Response): Promise<Record<string, any>> {
  return (await response.json()) as Record<string, any>;
}

test("health and service discovery stay public and explicit", async () => {
  const { env } = makeEnv();
  const health = await handleRequest(request("/health"), env);
  assert.equal(health.status, 200);
  assert.equal((await responseJson(health)).service, "wxxyshall-edge");

  const root = await handleRequest(request("/"), env);
  assert.equal(root.status, 200);
  const body = await responseJson(root);
  assert.equal(body.endpoints.updates, "/v1/updates/{android|server}");
});

test("admin endpoints reject missing or incorrect bearer tokens", async () => {
  const { env, bucket } = makeEnv();
  const unauthorized = await handleRequest(
    request("/v1/admin/releases/android", {
      method: "PUT",
      headers: {
        "Content-Type": "application/json",
        "Content-Length": "2",
      },
      body: "{}",
    }),
    env,
  );
  assert.equal(unauthorized.status, 401);

  const wrong = await handleRequest(
    request("/v1/admin/releases/android", {
      method: "PUT",
      headers: {
        Authorization: "Bearer wrong-token",
        "Content-Type": "application/json",
        "Content-Length": "2",
      },
      body: "{}",
    }),
    env,
  );
  assert.equal(wrong.status, 401);
  assert.deepEqual(bucket.keys(), []);
});

test("published release metadata and immutable artifact downloads round-trip", async () => {
  const { env } = makeEnv();
  const apk = new Uint8Array([0x50, 0x4b, 0x03, 0x04, 1, 2, 3, 4]);
  const artifact = {
    name: "elec-android-v0.7.1.apk",
    bytes: apk,
    contentType: "application/vnd.android.package-archive",
  };

  const uploaded = await uploadArtifact(
    env,
    "android",
    "v0.7.1",
    artifact.name,
    artifact.bytes,
    artifact.contentType,
  );
  assert.equal(uploaded.status, 201);

  const manifest = manifestFor("android", "v0.7.1", [artifact]);
  const manifestBody = JSON.stringify(manifest);
  const published = await handleRequest(
    request("/v1/admin/releases/android", {
      method: "PUT",
      headers: publishHeaders(
        new TextEncoder().encode(manifestBody).byteLength,
        "application/json",
      ),
      body: manifestBody,
    }),
    env,
  );
  assert.equal(published.status, 200);

  const latest = await handleRequest(request("/v1/updates/android"), env);
  assert.equal(latest.status, 200);
  const latestBody = await responseJson(latest);
  assert.equal(latestBody.tagName, "v0.7.1");
  assert.equal(latestBody.versionCode, 11);
  assert.equal(
    latestBody.artifacts[0].url,
    "https://wxxyshall.mioc.cc/downloads/releases/android/v0.7.1/elec-android-v0.7.1.apk",
  );

  const etag = latest.headers.get("etag") ?? "";
  assert.notEqual(etag, "");
  const notModified = await handleRequest(
    request("/v1/updates/android", { headers: { "If-None-Match": etag } }),
    env,
  );
  assert.equal(notModified.status, 304);

  const download = await handleRequest(
    request(`/downloads/releases/android/v0.7.1/${artifact.name}`),
    env,
  );
  assert.equal(download.status, 200);
  assert.equal(download.headers.get("cache-control"), "public, max-age=31536000, immutable");
  assert.equal(download.headers.get("content-disposition"), `attachment; filename="${artifact.name}"`);
  assert.deepEqual(new Uint8Array(await download.arrayBuffer()), apk);
});

test("manifest publishing rejects missing artifacts and keeps server releases multi-platform", async () => {
  const { env } = makeEnv();
  const linux = new Uint8Array([1, 2, 3, 4]);
  const windows = new Uint8Array([5, 6, 7, 8]);
  const manifest = manifestFor("server", "v0.7.1", [
    { name: "elec-linux-amd64-v0.7.1.gz", bytes: linux, contentType: "application/gzip" },
    { name: "elec-windows-amd64-v0.7.1.zip", bytes: windows, contentType: "application/zip" },
  ]);
  const body = JSON.stringify(manifest);

  const missing = await handleRequest(
    request("/v1/admin/releases/server", {
      method: "PUT",
      headers: publishHeaders(new TextEncoder().encode(body).byteLength, "application/json"),
      body,
    }),
    env,
  );
  assert.equal(missing.status, 409);

  for (const artifact of manifest.artifacts) {
    const bytes =
      artifact.name.endsWith(".gz") ? linux : windows;
    const uploaded = await uploadArtifact(
      env,
      "server",
      "v0.7.1",
      artifact.name,
      bytes,
      artifact.contentType,
    );
    assert.equal(uploaded.status, 201);
  }

  const published = await handleRequest(
    request("/v1/admin/releases/server", {
      method: "PUT",
      headers: publishHeaders(new TextEncoder().encode(body).byteLength, "application/json"),
      body,
    }),
    env,
  );
  assert.equal(published.status, 200);

  const latest = await handleRequest(request("/v1/updates/server"), env);
  assert.equal(latest.status, 200);
  const latestBody = await responseJson(latest);
  assert.equal(latestBody.artifacts.length, 2);
  assert.equal(
    latestBody.releaseUrl,
    "https://github.com/mico-v/wxxyshall_monitoring/releases/tag/v0.7.1",
  );
});

test("analytics upload validates format headers, size, package and zip signature", async () => {
  const { env, bucket } = makeEnv();
  const zip = new Uint8Array([0x50, 0x4b, 0x03, 0x04, 9, 8, 7, 6]);
  const headers = {
    "Content-Type": "application/zip",
    "Content-Length": String(zip.byteLength),
    "X-Wxxyshall-Format": "wxxyshall-anonymous-analytics-v1",
    "X-Wxxyshall-Package": "com.micov.wxxyshall",
    "X-Wxxyshall-App-Version": "0.7.0",
  };

  const uploaded = await handleRequest(
    request("/v1/analytics/forecast", { method: "POST", headers, body: zip }),
    env,
  );
  assert.equal(uploaded.status, 201);
  const uploadBody = await responseJson(uploaded);
  assert.match(uploadBody.requestId, /^[0-9a-f-]{36}$/);
  assert.equal(bucket.keys().length, 1);
  assert.match(bucket.keys()[0], /^analytics\/forecast\/v1\/\d{4}\/\d{2}\/\d{2}\//);

  const badSignature = await handleRequest(
    request("/v1/analytics/forecast", {
      method: "POST",
      headers,
      body: new Uint8Array([1, 2, 3, 4]),
    }),
    env,
  );
  assert.equal(badSignature.status, 400);

  const wrongPackage = await handleRequest(
    request("/v1/analytics/forecast", {
      method: "POST",
      headers: { ...headers, "X-Wxxyshall-Package": "com.example.app" },
      body: zip,
    }),
    env,
  );
  assert.equal(wrongPackage.status, 400);

  const tooLarge = await handleRequest(
    request("/v1/analytics/forecast", {
      method: "POST",
      headers: { ...headers, "Content-Length": String(16 * 1024 * 1024 + 1) },
      body: zip,
    }),
    env,
  );
  assert.equal(tooLarge.status, 411);
});

test("analytics upload returns 429 before reading the body when rate limited", async () => {
  const { env, bucket } = makeEnv();
  env.ANALYTICS_RATE_LIMITER = {
    limit: async () => ({ success: false }),
  } as unknown as Env["ANALYTICS_RATE_LIMITER"];

  const response = await handleRequest(
    request("/v1/analytics/forecast", {
      method: "POST",
      headers: {
        "Content-Type": "application/zip",
        "Content-Length": "4",
        "CF-Connecting-IP": "203.0.113.10",
      },
      body: new Uint8Array([0x50, 0x4b, 0x03, 0x04]),
    }),
    env,
  );

  assert.equal(response.status, 429);
  assert.equal(response.headers.get("retry-after"), "60");
  assert.deepEqual(bucket.keys(), []);
});

test("release paths reject traversal and analytics is not publicly listable", async () => {
  const { env } = makeEnv();
  const traversal = await handleRequest(
    request("/downloads/releases/android/v0.7.1/..%2Fsecret.zip"),
    env,
  );
  assert.equal(traversal.status, 400);

  const analyticsGet = await handleRequest(request("/v1/analytics/forecast"), env);
  assert.equal(analyticsGet.status, 405);
});
