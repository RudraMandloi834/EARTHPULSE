"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import {
  buildCricketEventsUrl,
  createEventDeduplicator,
  MAX_SSE_RECONNECT_ATTEMPTS,
  nextReconnectDelay,
  parseConnectedEvent,
  parseCricketEventPayload,
  parseHeartbeatEvent,
  parseResyncEvent,
  SSE_STABLE_CONNECTION_MS,
  type CricketSseStatus,
} from "./cricketSse";
import type { CricketEventPayload } from "./cricketTypes";

export interface CricketSseEventContext {
  /** Named SSE event (`match.created`, `match.updated`, `score.updated`, ...). */
  name: string;
}

export interface UseCricketEventsOptions {
  enabled: boolean;
  onEvent: (payload: CricketEventPayload, context: CricketSseEventContext) => void;
  /** Called when the server reports the replay buffer no longer has the last id. */
  onResync?: () => void;
  /** Called once when bounded reconnects are exhausted and polling fallback starts. */
  onFallback?: () => void;
}

export interface UseCricketEventsResult {
  status: CricketSseStatus;
  lastEventId: string | null;
  lastHeartbeatAt: string | null;
  /** ISO timestamp of the most recent material (non-heartbeat) event, if any. */
  lastMaterialEventAt: string | null;
  reconnectCount: number;
  retryNow: () => void;
}

/**
 * One bounded EventSource connection per mounted Cricket Centre view.
 *
 * - Native EventSource auto-reconnect is deliberately disabled by closing on
 *   error, so retries can never loop forever.
 * - Manual reconnects use bounded exponential backoff and forward the last
 *   event id through the same-origin proxy.
 * - After `MAX_SSE_RECONNECT_ATTEMPTS` the status becomes `polling`; callers
 *   may then run one bounded list refresh instead of one request per match.
 * - The connection is closed while the tab is hidden and on unmount.
 */
export function useCricketEvents({
  enabled,
  onEvent,
  onResync,
  onFallback,
}: UseCricketEventsOptions): UseCricketEventsResult {
  const [status, setStatus] = useState<CricketSseStatus>("idle");
  const [lastEventId, setLastEventId] = useState<string | null>(null);
  const [lastHeartbeatAt, setLastHeartbeatAt] = useState<string | null>(null);
  const [lastMaterialEventAt, setLastMaterialEventAt] = useState<string | null>(null);
  const [reconnectCount, setReconnectCount] = useState(0);
  const [retryNonce, setRetryNonce] = useState(0);

  const onEventRef = useRef(onEvent);
  onEventRef.current = onEvent;
  const onResyncRef = useRef(onResync);
  onResyncRef.current = onResync;
  const onFallbackRef = useRef(onFallback);
  onFallbackRef.current = onFallback;
  const lastIdRef = useRef<string | null>(null);
  const seenRef = useRef(createEventDeduplicator());

  const retryNow = useCallback(() => {
    setReconnectCount(0);
    setRetryNonce((value) => value + 1);
  }, []);

  useEffect(() => {
    if (!enabled) {
      setStatus("idle");
      return;
    }
    if (typeof window === "undefined" || typeof EventSource === "undefined") {
      setStatus("unavailable");
      return;
    }

    let disposed = false;
    let source: EventSource | null = null;
    let retryTimer: number | null = null;
    let attempt = 0;
    let connectedForThisSocket = false;
    let connectedAtMs = 0;

    const clearRetryTimer = () => {
      if (retryTimer !== null) {
        window.clearTimeout(retryTimer);
        retryTimer = null;
      }
    };

    const closeSource = () => {
      if (source) {
        source.close();
        source = null;
      }
    };

    const scheduleReconnect = () => {
      if (disposed) return;
      clearRetryTimer();
      closeSource();

      if (attempt >= MAX_SSE_RECONNECT_ATTEMPTS) {
        setStatus("polling");
        onFallbackRef.current?.();
        return;
      }

      const delay = nextReconnectDelay(attempt);
      attempt += 1;
      setReconnectCount(attempt);
      setStatus("reconnecting");
      retryTimer = window.setTimeout(connect, delay);
    };

    const handleNamedEvent = (event: MessageEvent<string>, name: string) => {
      if (disposed) return;
      const payload = parseCricketEventPayload(event.data);
      if (!payload) return;
      const id = event.lastEventId || null;
      if (!seenRef.current.accept(id)) return;
      if (id) {
        lastIdRef.current = id;
        setLastEventId(id);
      }
      setLastMaterialEventAt(new Date().toISOString());
      onEventRef.current(payload, { name });
    };

    const connect = () => {
      if (disposed) return;
      clearRetryTimer();
      closeSource();
      connectedForThisSocket = false;
      // A brand-new stream has produced no material event yet; heartbeats on a
      // silent stream must not be mistaken for fresh live data.
      setLastMaterialEventAt(null);
      setStatus(attempt === 0 ? "connecting" : "reconnecting");

      let nextSource: EventSource;
      try {
        nextSource = new EventSource(buildCricketEventsUrl(lastIdRef.current));
      } catch {
        scheduleReconnect();
        return;
      }
      source = nextSource;

      nextSource.addEventListener("open", () => {
        if (disposed) return;
        setStatus("connected");
      });

      nextSource.addEventListener("connected", (event) => {
        if (disposed) return;
        connectedForThisSocket = true;
        connectedAtMs = Date.now();
        setReconnectCount(0);
        setStatus("connected");
        const connected = parseConnectedEvent((event as MessageEvent<string>).data);
        if (connected?.timestamp) {
          setLastHeartbeatAt(connected.timestamp);
        }
      });

      nextSource.addEventListener("heartbeat", (event) => {
        if (disposed) return;
        const timestamp = parseHeartbeatEvent((event as MessageEvent<string>).data);
        if (timestamp) setLastHeartbeatAt(timestamp);
      });

      nextSource.addEventListener("resync", (event) => {
        if (disposed) return;
        parseResyncEvent((event as MessageEvent<string>).data);
        // The replay buffer no longer contains the previous id. Keeping it
        // would make every future reconnect request the same expired offset.
        lastIdRef.current = null;
        setLastEventId(null);
        onResyncRef.current?.();
      });

      for (const name of [
        "match.created",
        "match.started",
        "match.updated",
        "score.updated",
        "scorecard.updated",
      ]) {
        nextSource.addEventListener(name, ((event: MessageEvent<string>) =>
          handleNamedEvent(event, name)) as EventListener);
      }

      nextSource.addEventListener("error", () => {
        if (disposed) return;
        if (!connectedForThisSocket) {
          scheduleReconnect();
          return;
        }
        // A previously healthy stream dropped. Only a connection that stayed
        // up long enough earns a fresh retry budget; otherwise repeated
        // connect/drop cycles still terminate in the bounded fallback.
        if (connectedAtMs > 0 && Date.now() - connectedAtMs >= SSE_STABLE_CONNECTION_MS) {
          attempt = 0;
          setReconnectCount(0);
        }
        scheduleReconnect();
      });
    };

    const handleVisibility = () => {
      if (document.visibilityState === "hidden") {
        clearRetryTimer();
        closeSource();
        setStatus("idle");
      } else if (!source) {
        attempt = 0;
        connect();
      }
    };

    connect();
    document.addEventListener("visibilitychange", handleVisibility);

    return () => {
      disposed = true;
      clearRetryTimer();
      closeSource();
      document.removeEventListener("visibilitychange", handleVisibility);
    };
  }, [enabled, retryNonce]);

  return { status, lastEventId, lastHeartbeatAt, lastMaterialEventAt, reconnectCount, retryNow };
}
