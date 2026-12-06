import net from "node:net";
import { execFile } from "node:child_process";
import { promisify } from "node:util";
import { isMetadataOrLoopbackHost, isValidHostOrIp } from "./crypto.js";

const execFileAsync = promisify(execFile);

/**
 * Probes a TCP port from the Cloud backend.
 */
export async function probeTcp(host, port, timeoutMs = 4000) {
  if (!isValidHostOrIp(host) || isMetadataOrLoopbackHost(host)) {
    return { ok: false, latencyMs: null, detail: "Blocked or invalid TCP target host" };
  }
  const p = Number(port);
  if (!Number.isInteger(p) || p < 1 || p > 65535) {
    return { ok: false, latencyMs: null, detail: "Invalid TCP port (1–65535)" };
  }

  const started = Date.now();
  return new Promise((resolve) => {
    let done = false;
    const finish = (ok, detail) => {
      if (done) return;
      done = true;
      clearTimeout(timer);
      try { socket.destroy(); } catch {}
      resolve({ ok, latencyMs: ok ? Date.now() - started : null, detail });
    };

    const socket = net.createConnection({ host, port: p });
    const timer = setTimeout(() => finish(false, `TCP timeout (${host}:${p})`), timeoutMs);
    socket.on("connect", () => finish(true, `TCP ${host}:${p} open`));
    socket.on("error", (err) => finish(false, `TCP error: ${err.code || err.message}`));
  });
}

/**
 * Probes an HTTP or HTTPS URL from the Cloud backend.
 */
export async function probeHttp(rawAddress, protocol = "https", port = null, timeoutMs = 5000) {
  const s = String(rawAddress || "").trim();
  const scheme = String(protocol || "https").toLowerCase() === "http" ? "http" : "https";
  let url;
  try {
    const candidate = /^https?:\/\//i.test(s) ? s : `${scheme}://${s}${port ? `:${port}` : ""}`;
    url = new URL(candidate);
  } catch {
    return { ok: false, latencyMs: null, detail: "Invalid HTTP(S) target URL" };
  }

  if (url.protocol !== "http:" && url.protocol !== "https:") {
    return { ok: false, latencyMs: null, detail: "Unsupported protocol" };
  }
  if (isMetadataOrLoopbackHost(url.hostname)) {
    return { ok: false, latencyMs: null, detail: "Loopback/metadata targets are blocked" };
  }

  const started = Date.now();
  try {
    const res = await fetch(url.toString(), {
      method: "GET",
      redirect: "follow",
      signal: AbortSignal.timeout(timeoutMs)
    });
    const latencyMs = Date.now() - started;
    const ok = res.status >= 200 && res.status < 400;
    return {
      ok,
      latencyMs,
      statusCode: res.status,
      detail: `HTTP ${res.status} (${latencyMs}ms)`
    };
  } catch (err) {
    return {
      ok: false,
      latencyMs: null,
      detail: `HTTP error: ${err.message || "timeout"}`
    };
  }
}

/**
 * Probes an address via ICMP `ping` (using execFile with NO shell).
 * Note: In Cloud Run unprivileged containers (non-root), raw ICMP sockets can be denied
 * by the container sandbox; if EPERM/ENOENT occurs, we transparently fall back to TCP (port or 443/80).
 */
export async function probeIcmp(host, { fallbackPort = null, timeoutMs = 4000 } = {}) {
  const cleanHost = String(host || "").trim();
  if (!isValidHostOrIp(cleanHost) || isMetadataOrLoopbackHost(cleanHost)) {
    return { ok: false, latencyMs: null, detail: "Blocked or invalid ICMP target host" };
  }
  const timeoutSec = Math.max(1, Math.min(10, Math.ceil(timeoutMs / 1000)));
  const started = Date.now();

  try {
    const { stdout } = await execFileAsync("ping", ["-c", "1", "-W", String(timeoutSec), cleanHost], {
      timeout: timeoutMs + 1000
    });
    const m = String(stdout || "").match(/time[=<]\s*([0-9.]+)\s*ms/i);
    const latencyMs = m ? Math.round(parseFloat(m[1])) : Date.now() - started;
    return { ok: true, latencyMs, detail: `ICMP reply (${latencyMs}ms)` };
  } catch (err) {
    const stderr = String(err?.stderr || err?.message || "");
    const icmpRestricted =
      err?.code === "ENOENT" ||
      /operation not permitted|permission denied|socket: access denied/i.test(stderr);

    if (icmpRestricted) {
      const port = Number(fallbackPort) || 443;
      const tcpRes = await probeTcp(cleanHost, port, timeoutMs);
      return {
        ...tcpRes,
        detail: `${tcpRes.detail} [ICMP restricted in container; TCP:${port} fallback]`
      };
    }

    return {
      ok: false,
      latencyMs: null,
      detail: `ICMP timeout (${cleanHost})`
    };
  }
}

/**
 * Unified Cloud target probe dispatcher.
 */
export async function runCloudProbe(target) {
  const protocol = String(target?.protocol || "icmp").toLowerCase();
  const timeoutMs = Math.max(1000, Math.min(15000, Number(target?.timeoutMs || 4000)));
  const address = String(target?.address || "").trim();

  if (protocol === "tcp") {
    return probeTcp(address, Number(target?.port || 80), timeoutMs);
  }
  if (protocol === "http" || protocol === "https") {
    return probeHttp(address, protocol, target?.port ? Number(target.port) : null, timeoutMs);
  }
  return probeIcmp(address, { fallbackPort: target?.port ? Number(target.port) : null, timeoutMs });
}
