/**
 * Per-user Server-Sent Events (SSE) broadcaster for real-time Monitor dashboard
 * and mobile session synchronization (status changes, incidents, acknowledgements, snoozes).
 */

const clientsByUid = new Map();

export function registerSseClient(uid, res) {
  res.setHeader("Content-Type", "text/event-stream; charset=utf-8");
  res.setHeader("Cache-Control", "no-store, no-cache, must-revalidate");
  res.setHeader("Connection", "keep-alive");
  res.setHeader("X-Accel-Buffering", "no");
  if (typeof res.flushHeaders === "function") res.flushHeaders();

  if (!clientsByUid.has(uid)) clientsByUid.set(uid, new Set());
  const set = clientsByUid.get(uid);
  set.add(res);

  writeSseFrame(res, "connected", { ok: true, serverTimeMs: Date.now() });

  const heartbeat = setInterval(() => {
    try {
      res.write(`: ping ${Date.now()}\n\n`);
    } catch {
      cleanup();
    }
  }, 20_000);

  const cleanup = () => {
    clearInterval(heartbeat);
    const s = clientsByUid.get(uid);
    if (s) {
      s.delete(res);
      if (s.size === 0) clientsByUid.delete(uid);
    }
  };

  res.on("close", cleanup);
  res.on("error", cleanup);
  return cleanup;
}

function writeSseFrame(res, eventName, data) {
  try {
    res.write(`event: ${eventName}\ndata: ${JSON.stringify(data)}\n\n`);
  } catch {
    // Client closed stream; cleaned up on close/error
  }
}

export function broadcastMonitorEvent(uid, eventName, data) {
  const set = clientsByUid.get(uid);
  if (!set || set.size === 0) return 0;
  let delivered = 0;
  for (const res of set) {
    writeSseFrame(res, eventName, { ...data, serverTimeMs: Date.now() });
    delivered++;
  }
  return delivered;
}

export function getActiveSseClientCount(uid = null) {
  if (uid) return clientsByUid.get(uid)?.size || 0;
  let total = 0;
  for (const s of clientsByUid.values()) total += s.size;
  return total;
}
