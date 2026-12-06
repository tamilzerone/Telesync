import crypto from "node:crypto";
import net from "node:net";

const ALGO = "aes-256-gcm";
const IV_BYTES = 12;

let ephemeralFallbackKey = null;

/**
 * Derives a 32-byte AES-256 key from MONITOR_ENCRYPTION_KEY (recommended),
 * or falls back to SHA-256(CRON_SECRET) when MONITOR_ENCRYPTION_KEY is not yet provisioned,
 * or a process-local random key for local unit testing.
 */
function resolveMasterKey(explicitKey = null) {
  const raw =
    (typeof explicitKey === "string" && explicitKey.trim()) ||
    (process.env.MONITOR_ENCRYPTION_KEY || "").trim() ||
    (process.env.CRON_SECRET || "").trim();

  if (raw) {
    // Support raw 64-char hex key directly, otherwise hash to 32 bytes
    if (/^[0-9a-fA-F]{64}$/.test(raw)) {
      return Buffer.from(raw, "hex");
    }
    return crypto.createHash("sha256").update(raw, "utf8").digest();
  }

  if (!ephemeralFallbackKey) {
    ephemeralFallbackKey = crypto.randomBytes(32);
  }
  return ephemeralFallbackKey;
}

/**
 * Encrypts a plaintext router credential with AES-256-GCM.
 * Returns { v: 1, iv, tag, ciphertext } (all base64).
 */
export function encryptSecret(plaintext, explicitKey = null) {
  const text = String(plaintext ?? "");
  if (!text) return null;
  const key = resolveMasterKey(explicitKey);
  const iv = crypto.randomBytes(IV_BYTES);
  const cipher = crypto.createCipheriv(ALGO, key, iv);
  const encrypted = Buffer.concat([cipher.update(text, "utf8"), cipher.final()]);
  const tag = cipher.getAuthTag();
  return {
    v: 1,
    iv: iv.toString("base64"),
    tag: tag.toString("base64"),
    ciphertext: encrypted.toString("base64")
  };
}

/**
 * Decrypts an AES-256-GCM credential object back to plaintext.
 */
export function decryptSecret(envelope, explicitKey = null) {
  if (!envelope || typeof envelope !== "object") return "";
  if (!envelope.iv || !envelope.tag || !envelope.ciphertext) return "";
  const key = resolveMasterKey(explicitKey);
  const iv = Buffer.from(String(envelope.iv), "base64");
  const tag = Buffer.from(String(envelope.tag), "base64");
  const ciphertext = Buffer.from(String(envelope.ciphertext), "base64");
  const decipher = crypto.createDecipheriv(ALGO, key, iv);
  decipher.setAuthTag(tag);
  const plain = Buffer.concat([decipher.update(ciphertext), decipher.final()]);
  return plain.toString("utf8");
}

/**
 * Strips encrypted credential blobs before returning a router record to any client or SSE stream.
 */
export function sanitizeRouterForClient(router) {
  if (!router || typeof router !== "object") return router;
  const {
    encryptedPassword,
    password,
    ...safe
  } = router;
  return {
    ...safe,
    hasPassword: Boolean(encryptedPassword && encryptedPassword.ciphertext)
  };
}

// ---- Network / SSRF Validation Helpers ----

const HOSTNAME_REGEX = /^(?=.{1,253}$)(?:[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\.)*[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?$/;

export function isValidHostOrIp(value) {
  const s = String(value || "").trim();
  if (!s || s.length > 253) return false;
  if (isMetadataOrLoopbackHost(s)) return false;
  if (net.isIP(s) !== 0) return true;
  return HOSTNAME_REGEX.test(s);
}

export function isMetadataOrLoopbackHost(host) {
  const h = String(host || "").trim().toLowerCase().replace(/^\[|\]$/g, "");
  if (!h) return true;
  if (
    h === "localhost" ||
    h === "metadata.google.internal" ||
    h === "metadata" ||
    h.endsWith(".localhost") ||
    h === "::1" ||
    h === "0:0:0:0:0:0:0:1"
  ) {
    return true;
  }
  if (net.isIPv4(h)) {
    const parts = h.split(".").map(Number);
    if (parts[0] === 127) return true; // 127.0.0.0/8 loopback
    if (parts[0] === 0) return true; // 0.0.0.0/8
    if (parts[0] === 169 && parts[1] === 254) return true; // Cloud metadata / link-local
  }
  if (net.isIPv6(h)) {
    if (h.startsWith("fe80:") || h.startsWith("::ffff:127.") || h.startsWith("::ffff:169.254.")) {
      return true;
    }
  }
  return false;
}

export function isPrivateIp(host) {
  const h = String(host || "").trim().toLowerCase().replace(/^\[|\]$/g, "");
  if (isMetadataOrLoopbackHost(h)) return true;
  if (net.isIPv4(h)) {
    const [a, b] = h.split(".").map(Number);
    if (a === 10) return true;
    if (a === 172 && b >= 16 && b <= 31) return true;
    if (a === 192 && b === 168) return true;
    if (a === 100 && b >= 64 && b <= 127) return true; // CGNAT
  }
  if (net.isIPv6(h)) {
    if (h.startsWith("fc") || h.startsWith("fd")) return true;
  }
  return false;
}

/**
 * Validates outbound webhook URLs (Generic Webhook, Discord, Slack).
 * Requires https:// and blocks loopback, link-local, metadata, and RFC1918 private networks.
 */
export function isSafeWebhookUrl(rawUrl) {
  const s = String(rawUrl || "").trim();
  if (!s) return true; // empty = disabled
  try {
    const u = new URL(s);
    if (u.protocol !== "https:") return false;
    if (!u.hostname || isPrivateIp(u.hostname)) return false;
    return true;
  } catch {
    return false;
  }
}

/**
 * Validates a target address for Cloud checks (blocks loopback & cloud metadata,
 * while allowing public IPs/domains and HTTP(S) URLs for HTTP checks).
 */
export function isValidTargetAddress(address, protocol = "icmp", checkSource = "cloud") {
  const s = String(address || "").trim();
  if (!s || s.length > 512) return false;
  const proto = String(protocol || "icmp").toLowerCase();

  if (proto === "http" || proto === "https") {
    try {
      const candidate = /^https?:\/\//i.test(s) ? s : `${proto}://${s}`;
      const u = new URL(candidate);
      if (u.protocol !== "http:" && u.protocol !== "https:") return false;
      if (checkSource !== "mikrotik" && isPrivateIp(u.hostname)) return false;
      return isValidHostOrIp(u.hostname);
    } catch {
      return false;
    }
  }

  if (!isValidHostOrIp(s)) return false;
  if (checkSource !== "mikrotik" && isMetadataOrLoopbackHost(s)) return false;
  return true;
}
