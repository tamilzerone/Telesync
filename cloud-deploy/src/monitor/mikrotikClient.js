import net from "node:net";
import tls from "node:tls";
import { decryptSecret, isValidHostOrIp } from "./crypto.js";

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function makeError(code, message) {
  const err = new Error(message);
  err.code = code;
  return err;
}

// ---- RouterOS Binary API Protocol Framing (Ports 8728 / 8729) ----

function encodeWordLength(len) {
  if (len < 0x80) return Buffer.from([len]);
  if (len < 0x4000) return Buffer.from([(len >> 8) | 0x80, len & 0xff]);
  if (len < 0x200000) {
    return Buffer.from([(len >> 16) | 0xc0, (len >> 8) & 0xff, len & 0xff]);
  }
  if (len < 0x10000000) {
    return Buffer.from([
      (len >> 24) | 0xe0,
      (len >> 16) & 0xff,
      (len >> 8) & 0xff,
      len & 0xff
    ]);
  }
  return Buffer.from([
    0xf0,
    (len >> 24) & 0xff,
    (len >> 16) & 0xff,
    (len >> 8) & 0xff,
    len & 0xff
  ]);
}

function encodeSentence(words) {
  const chunks = [];
  for (const w of words) {
    const buf = Buffer.from(String(w), "utf8");
    chunks.push(encodeWordLength(buf.length), buf);
  }
  chunks.push(Buffer.from([0x00]));
  return Buffer.concat(chunks);
}

function decodeWordsFromBuffer(buffer) {
  const sentences = [];
  let current = [];
  let offset = 0;

  while (offset < buffer.length) {
    const first = buffer[offset];
    let len = 0;
    let headerLen = 1;

    if ((first & 0x80) === 0x00) {
      len = first;
      headerLen = 1;
    } else if ((first & 0xc0) === 0x80) {
      if (offset + 2 > buffer.length) break;
      len = ((first & 0x3f) << 8) + buffer[offset + 1];
      headerLen = 2;
    } else if ((first & 0xe0) === 0xc0) {
      if (offset + 3 > buffer.length) break;
      len = ((first & 0x1f) << 16) + (buffer[offset + 1] << 8) + buffer[offset + 2];
      headerLen = 3;
    } else if ((first & 0xf0) === 0xe0) {
      if (offset + 4 > buffer.length) break;
      len =
        ((first & 0x0f) << 24) +
        (buffer[offset + 1] << 16) +
        (buffer[offset + 2] << 8) +
        buffer[offset + 3];
      headerLen = 4;
    } else if (first === 0xf0) {
      if (offset + 5 > buffer.length) break;
      len =
        (buffer[offset + 1] << 24) +
        (buffer[offset + 2] << 16) +
        (buffer[offset + 3] << 8) +
        buffer[offset + 4];
      headerLen = 5;
    } else {
      break;
    }

    if (offset + headerLen + len > buffer.length) break;
    const word = buffer.subarray(offset + headerLen, offset + headerLen + len).toString("utf8");
    offset += headerLen + len;

    if (len === 0) {
      if (current.length > 0) {
        sentences.push(current);
        current = [];
      }
    } else {
      current.push(word);
    }
  }

  return { sentences, remaining: buffer.subarray(offset), partialWords: current };
}

function parseSentenceRecord(words) {
  const type = words[0] || "";
  const attrs = {};
  for (let i = 1; i < words.length; i++) {
    const w = words[i];
    if (w.startsWith("=")) {
      const idx = w.indexOf("=", 1);
      if (idx > 1) {
        attrs[w.slice(1, idx)] = w.slice(idx + 1);
      }
    }
  }
  return { type, attrs };
}

async function runNativeApiCommand({ host, port, useTls, username, password, commandWords, timeoutMs = 5000 }) {
  return new Promise((resolve, reject) => {
    let settled = false;
    let buf = Buffer.alloc(0);
    let loggedIn = false;
    const rows = [];

    const finish = (err, result) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      try { socket.destroy(); } catch {}
      if (err) reject(err);
      else resolve(result);
    };

    const socket = useTls
      ? tls.connect({ host, port, rejectUnauthorized: false })
      : net.createConnection({ host, port });

    const timer = setTimeout(() => {
      finish(makeError("ROUTER_UNREACHABLE", `RouterOS API timeout connecting to ${host}:${port}`));
    }, timeoutMs);

    socket.on("error", (err) => {
      finish(makeError("ROUTER_UNREACHABLE", `RouterOS API socket error: ${err.message}`));
    });

    const onConnected = () => {
      socket.write(encodeSentence(["/login", `=name=${username}`, `=password=${password}`]));
    };

    socket.on(useTls ? "secureConnect" : "connect", onConnected);

    socket.on("data", (chunk) => {
      buf = Buffer.concat([buf, chunk]);
      const decoded = decodeWordsFromBuffer(buf);
      buf = decoded.remaining;
      for (const words of decoded.sentences) {
        const { type, attrs } = parseSentenceRecord(words);
        if (!loggedIn) {
          if (type === "!done") {
            loggedIn = true;
            socket.write(encodeSentence(commandWords));
          } else if (type === "!trap" || type === "!fatal") {
            finish(makeError("AUTH_ERROR", attrs.message || "RouterOS API authentication failed"));
            return;
          }
        } else {
          if (type === "!re") {
            rows.push(attrs);
          } else if (type === "!done") {
            finish(null, rows);
            return;
          } else if (type === "!trap" || type === "!fatal") {
            finish(makeError("ROUTER_COMMAND_ERROR", attrs.message || "RouterOS command failed"));
            return;
          }
        }
      }
    });
  });
}

// ---- RouterOS v7 REST API Helper ----

async function runRestCommand({ host, port, useHttps, username, password, method, restPath, body = null, timeoutMs = 5000 }) {
  const scheme = useHttps ? "https" : "http";
  const defaultPort = useHttps ? 443 : 80;
  const portSegment = port && Number(port) !== defaultPort ? `:${port}` : "";
  const url = `${scheme}://${host}${portSegment}/rest${restPath}`;
  const basicAuth = Buffer.from(`${username}:${password}`, "utf8").toString("base64");

  try {
    const res = await fetch(url, {
      method,
      headers: {
        Authorization: `Basic ${basicAuth}`,
        "Content-Type": "application/json",
        Accept: "application/json"
      },
      body: body ? JSON.stringify(body) : undefined,
      signal: AbortSignal.timeout(timeoutMs)
    });

    if (res.status === 401 || res.status === 403) {
      throw makeError("AUTH_ERROR", `RouterOS REST auth failed (${res.status})`);
    }
    if (!res.ok) {
      const txt = await res.text().catch(() => "");
      throw makeError("ROUTER_COMMAND_ERROR", `RouterOS REST error (${res.status}): ${txt.slice(0, 140)}`);
    }
    return await res.json();
  } catch (err) {
    if (err.code === "AUTH_ERROR" || err.code === "ROUTER_COMMAND_ERROR") throw err;
    throw makeError("ROUTER_UNREACHABLE", `Cannot reach MikroTik REST API at ${host}: ${err.message || "timeout"}`);
  }
}

async function withRetries(fn, { retries = 2, baseDelayMs = 250 } = {}) {
  let lastErr;
  for (let attempt = 0; attempt <= retries; attempt++) {
    try {
      return await fn();
    } catch (err) {
      lastErr = err;
      // Do not retry authentication failures
      if (err.code === "AUTH_ERROR") throw err;
      if (attempt < retries) {
        await sleep(baseDelayMs * Math.pow(2, attempt));
      }
    }
  }
  throw lastErr;
}

function resolveRouterAuth(router) {
  const host = String(router?.host || "").trim();
  if (!isValidHostOrIp(host)) {
    throw makeError("ROUTER_UNREACHABLE", "Invalid router host/IP.");
  }
  const apiMode = String(router?.apiMode || "rest_https").toLowerCase();
  const defaultPort =
    apiMode === "rest_https" ? 443 : apiMode === "rest_http" ? 80 : apiMode === "api_tls" ? 8729 : 8728;
  const port = Number(router?.apiPort || defaultPort);
  const username = String(router?.username || "admin").trim();
  const password =
    typeof router?.plaintextPassword === "string"
      ? router.plaintextPassword
      : decryptSecret(router?.encryptedPassword);

  return { host, port, apiMode, username, password };
}

/**
 * Tests connectivity and credentials against a MikroTik router.
 */
export async function testMikroTikRouter(router, { timeoutMs = 5000 } = {}) {
  const { host, port, apiMode, username, password } = resolveRouterAuth(router);
  const started = Date.now();

  const data = await withRetries(async () => {
    if (apiMode === "rest_https" || apiMode === "rest_http") {
      return runRestCommand({
        host,
        port,
        useHttps: apiMode === "rest_https",
        username,
        password,
        method: "GET",
        restPath: "/system/identity",
        timeoutMs
      });
    }
    return runNativeApiCommand({
      host,
      port,
      useTls: apiMode === "api_tls",
      username,
      password,
      commandWords: ["/system/identity/print"],
      timeoutMs
    });
  }, { retries: 1, baseDelayMs: 250 });

  const identity = Array.isArray(data) ? data[0]?.name : data?.name;
  return {
    ok: true,
    identity: identity || host,
    latencyMs: Date.now() - started
  };
}

/**
 * Runs `/ping` from a MikroTik router to a target address.
 * Returns { ok, routerUnreachable, latencyMs, packetLossPct, detail }.
 */
export async function runMikroTikPing(router, targetAddress, { count = 2, timeoutMs = 6000 } = {}) {
  const addr = String(targetAddress || "").trim();
  if (!isValidHostOrIp(addr)) {
    return {
      ok: false,
      routerUnreachable: false,
      latencyMs: null,
      packetLossPct: 100,
      detail: "Invalid ping target address"
    };
  }

  try {
    const { host, port, apiMode, username, password } = resolveRouterAuth(router);
    const rows = await withRetries(async () => {
      if (apiMode === "rest_https" || apiMode === "rest_http") {
        const res = await runRestCommand({
          host,
          port,
          useHttps: apiMode === "rest_https",
          username,
          password,
          method: "POST",
          restPath: "/ping",
          body: { address: addr, count: String(count) },
          timeoutMs
        });
        return Array.isArray(res) ? res : [];
      }
      return runNativeApiCommand({
        host,
        port,
        useTls: apiMode === "api_tls",
        username,
        password,
        commandWords: ["/ping", `=address=${addr}`, `=count=${count}`],
        timeoutMs
      });
    }, { retries: 2, baseDelayMs: 300 });

    const received = rows.filter((r) => Number(r.received || 0) > 0 || (r.time && !r.status));
    const ok = received.length > 0;
    const lastRtt = received.length
      ? parseFloat(String(received[received.length - 1]["avg-rtt"] || received[received.length - 1].time || "0").replace(/[^0-9.]/g, ""))
      : null;
    const lossPct = rows.length ? Math.round(((rows.length - received.length) / rows.length) * 100) : 100;

    return {
      ok,
      routerUnreachable: false,
      latencyMs: Number.isFinite(lastRtt) ? Math.round(lastRtt) : null,
      packetLossPct: lossPct,
      detail: ok ? `MikroTik ping OK (${received.length}/${rows.length})` : `MikroTik ping timeout (${addr})`
    };
  } catch (err) {
    const isUnreachable = err.code === "ROUTER_UNREACHABLE" || err.code === "AUTH_ERROR";
    return {
      ok: false,
      routerUnreachable: isUnreachable,
      errorCode: err.code || "ROUTER_UNREACHABLE",
      latencyMs: null,
      packetLossPct: 100,
      detail: err.message || "Router unreachable"
    };
  }
}

/**
 * Fetches `/ppp/active` and `/ppp/secret` from a MikroTik router.
 * Returns { ok, routerUnreachable, active: [...], secrets: [...], errorCode, detail }.
 */
export async function fetchMikroTikPppState(router, { timeoutMs = 6000 } = {}) {
  try {
    const { host, port, apiMode, username, password } = resolveRouterAuth(router);
    const [activeRows, secretRows] = await withRetries(async () => {
      if (apiMode === "rest_https" || apiMode === "rest_http") {
        const [active, secrets] = await Promise.all([
          runRestCommand({
            host,
            port,
            useHttps: apiMode === "rest_https",
            username,
            password,
            method: "GET",
            restPath: "/ppp/active",
            timeoutMs
          }),
          runRestCommand({
            host,
            port,
            useHttps: apiMode === "rest_https",
            username,
            password,
            method: "GET",
            restPath: "/ppp/secret",
            timeoutMs
          })
        ]);
        return [Array.isArray(active) ? active : [], Array.isArray(secrets) ? secrets : []];
      }
      const [active, secrets] = await Promise.all([
        runNativeApiCommand({
          host,
          port,
          useTls: apiMode === "api_tls",
          username,
          password,
          commandWords: ["/ppp/active/print"],
          timeoutMs
        }),
        runNativeApiCommand({
          host,
          port,
          useTls: apiMode === "api_tls",
          username,
          password,
          commandWords: ["/ppp/secret/print"],
          timeoutMs
        })
      ]);
      return [active, secrets];
    }, { retries: 2, baseDelayMs: 300 });

    const active = activeRows.map((a) => ({
      name: String(a.name || "").trim(),
      address: String(a.address || ""),
      uptime: String(a.uptime || ""),
      callerId: String(a["caller-id"] || ""),
      service: String(a.service || "pppoe")
    })).filter((a) => a.name);

    const secrets = secretRows.map((s) => ({
      name: String(s.name || "").trim(),
      service: String(s.service || "any"),
      profile: String(s.profile || "default"),
      disabled: String(s.disabled || "false") === "true" || s.disabled === true,
      comment: String(s.comment || "")
    })).filter((s) => s.name);

    return {
      ok: true,
      routerUnreachable: false,
      active,
      secrets,
      detail: `Fetched ${active.length} active / ${secrets.length} secrets`
    };
  } catch (err) {
    return {
      ok: false,
      routerUnreachable: true,
      errorCode: err.code || "ROUTER_UNREACHABLE",
      active: [],
      secrets: [],
      detail: err.message || "Router unreachable"
    };
  }
}
