"use strict";
/* Serverless in-browser API bridge for GitHub Pages deployment of Jarvis Companion HUD.
   Intercepts /api/* requests so the exact amber holographic HUD runs cleanly with zero server. */
(function () {
  const realFetch = window.fetch.bind(window);
  const STORAGE_KEY = "jarvis_companion_serverless_v221";
  const nowSec = () => Date.now() / 1000;
  const uid = (prefix) => prefix + "_" + Math.random().toString(36).slice(2, 10);

  const defaultState = () => ({
    loggedIn: true,
    sessionStart: nowSec(),
    sessionDuration: 3600,
    revision: 0,
    paused: false,
    killed: false,
    auto: true,
    openjarvis_url: "",
    google_client_id: "",
    voice: { muted: false, wake: "Hey Jarvis", waiting: null },
    requests: [],
    audit: [],
    action_requests: [],
    action_log: [],
    workspaces: [],
    projects: [],
    records: [],
    webhooks: [],
    mcp: [],
    plugins: [
      { id: "clock-alarm", name: "Clock alarm", version: "1.0.0", description: "Propose a phone alarm. The Clock app still opens on the device after you approve.", permissions: ["phone.alarm"], actions: [{ id: "set", label: "Set an alarm", permission: "phone.alarm", risk: "low", params: { hour: "int", minute: "int" } }], enabled: true },
      { id: "local-note", name: "Local note", version: "1.0.0", description: "Propose a short note for the owner desk (workspace memory). Nothing is written until you approve.", permissions: ["memory.write"], actions: [{ id: "add", label: "Add a local note", permission: "memory.write", risk: "low", params: { text: "string" } }], enabled: true },
      { id: "webhook-ping", name: "Webhook ping", version: "1.0.0", description: "Propose a GET or POST to a webhook connector you already added. Every call still needs approval.", permissions: ["webhook.http"], actions: [{ id: "ping", label: "Ping a webhook", permission: "webhook.http", risk: "high", params: { connector_id: "id" } }], enabled: true }
    ]
  });

  function loadDb() {
    try {
      const raw = localStorage.getItem(STORAGE_KEY);
      if (raw) return Object.assign(defaultState(), JSON.parse(raw));
    } catch (_) {}
    return defaultState();
  }
  const db = loadDb();
  function saveDb() {
    try { localStorage.setItem(STORAGE_KEY, JSON.stringify(db)); } catch (_) {}
  }

  const CATALOG = [
    { action: "read_file", target: "demo-note", label: "Read demo note" },
    { action: "read_calendar", target: "demo-event", label: "Read demo calendar event" }
  ];
  const ACTION_CATALOG = [
    { kind: "phone.open_app", label: "Open an app", family: "phone", runs_on: "device", risk: "low" },
    { kind: "phone.set_alarm", label: "Set an alarm", family: "phone", runs_on: "device", risk: "low" },
    { kind: "phone.open_settings", label: "Open settings", family: "phone", runs_on: "device", risk: "low" },
    { kind: "google.gmail.read", label: "Read Gmail", family: "google", runs_on: "desk", risk: "low" },
    { kind: "google.calendar.read", label: "Read Calendar", family: "google", runs_on: "desk", risk: "low" },
    { kind: "google.drive.read", label: "Read Drive", family: "google", runs_on: "desk", risk: "low" },
    { kind: "plugin.run", label: "Run a plugin action", family: "plugin", runs_on: "desk", risk: "low" }
  ];

  function addAudit(event, requestId, detail) {
    db.audit.unshift({ id: db.audit.length + 1, event, request_id: requestId || null, at: nowSec(), detail: detail || "" });
  }
  function sessionLeft() {
    const left = Math.max(0, Math.round(db.sessionDuration - (nowSec() - db.sessionStart)));
    if (left <= 0) { db.sessionStart = nowSec(); return db.sessionDuration; }
    return left;
  }
  function googleSummary() {
    return {
      configured: Boolean(db.google_client_id),
      client_id_set: Boolean(db.google_client_id),
      services: {
        gmail: { connected: false, scopes: [] },
        calendar: { connected: false, scopes: [] },
        drive: { connected: false, scopes: [] },
        contacts: { connected: false, scopes: [] },
        tasks: { connected: false, scopes: [] }
      }
    };
  }
  function jsonResponse(payload, status = 200) {
    return new Response(JSON.stringify(payload), {
      status,
      headers: { "Content-Type": "application/json; charset=utf-8" }
    });
  }

  function handleApi(urlStr, options) {
    const url = new URL(urlStr, window.location.origin);
    const path = url.pathname.replace(/^\/api\//, "");
    const method = (options && options.method ? options.method : "GET").toUpperCase();
    let body = {};
    if (options && options.body && typeof options.body === "string") {
      try { body = JSON.parse(options.body); } catch (_) { body = {}; }
    }

    if (path === "login" && method === "POST") {
      db.loggedIn = true;
      db.sessionStart = nowSec();
      saveDb();
      return jsonResponse({ ok: true });
    }
    if (path === "logout" && method === "POST") {
      db.loggedIn = false;
      saveDb();
      return jsonResponse({ ok: true });
    }
    if (!db.loggedIn) {
      return jsonResponse({ error: "owner_required" }, 401);
    }

    const pending = db.requests.filter((r) => r.status === "pending").length;
    const approved = db.requests.filter((r) => r.status === "approved").length;
    const base = {
      revision: db.revision,
      paused: db.paused,
      pending,
      approved,
      server_time: nowSec(),
      auto: db.auto,
      worker: db.paused || db.killed ? "off" : "running",
      memory: true,
      session_expires_in: sessionLeft(),
      version: "2.2.1",
      brain: Boolean(db.openjarvis_url),
      openjarvis_url: db.openjarvis_url,
      killed: db.killed,
      voice: db.voice,
      google: googleSummary()
    };

    if (path === "status") return jsonResponse(base);
    if (path === "state") {
      return jsonResponse(Object.assign({}, base, {
        ttl_seconds: 300,
        catalog: CATALOG,
        requests: db.requests,
        audit: db.audit.slice(0, 40),
        memory_kinds: ["task", "lesson", "evidence", "decision", "run", "artifact"],
        action_requests: db.action_requests,
        action_log: db.action_log,
        action_catalog: ACTION_CATALOG,
        device: null,
        plugins: db.plugins,
        webhooks: db.webhooks,
        mcp: db.mcp
      }));
    }
    if (path === "history") {
      const closed = db.requests.filter((r) => ["consumed", "denied", "expired", "revoked"].includes(r.status));
      const st = url.searchParams.get("status") || "";
      const act = url.searchParams.get("action") || "";
      const filtered = closed.filter((r) => (!st || r.status === st) && (!act || r.action === act));
      return jsonResponse({ items: filtered, next_cursor: null, total: closed.length });
    }
    if (path === "audit") {
      const ev = url.searchParams.get("event") || "";
      const filtered = db.audit.filter((a) => !ev || a.event === ev);
      return jsonResponse({ items: filtered, next_cursor: null });
    }
    if (path === "propose" && method === "POST") {
      if (db.killed) return jsonResponse({ error: "killed" }, 409);
      if (db.paused) return jsonResponse({ error: "paused" }, 409);
      const item = CATALOG.find((c) => c.action === body.action && c.target === body.target) || CATALOG[0];
      const req = {
        id: uid("req"),
        action: item.action,
        target: item.target,
        label: item.label,
        reason: (body.reason || "Requested from HUD").slice(0, 240),
        status: "pending",
        created_at: nowSec(),
        expires_at: nowSec() + 300,
        completed_at: null,
        result: null
      };
      db.requests.unshift(req);
      addAudit("proposed", req.id, req.label);
      db.revision++;
      saveDb();
      return jsonResponse({ ok: true, request: req });
    }
    if (path === "approve" && method === "POST") {
      const req = db.requests.find((r) => r.id === body.id);
      if (!req || req.status !== "pending") return jsonResponse({ error: "invalid_state" }, 409);
      req.status = "consumed";
      req.completed_at = nowSec();
      req.result = { text: `Approved once and completed (${req.label}).` };
      addAudit("approved", req.id, req.label);
      addAudit("consumed", req.id, req.label);
      db.revision++;
      saveDb();
      return jsonResponse({ ok: true });
    }
    if (path === "deny" && method === "POST") {
      const req = db.requests.find((r) => r.id === body.id);
      if (!req) return jsonResponse({ error: "not_found" }, 404);
      req.status = req.status === "approved" ? "revoked" : "denied";
      req.completed_at = nowSec();
      addAudit(req.status, req.id, req.label);
      db.revision++;
      saveDb();
      return jsonResponse({ ok: true });
    }
    if (path === "execute" && method === "POST") {
      const req = db.requests.find((r) => r.id === body.id);
      if (!req) return jsonResponse({ error: "not_found" }, 404);
      req.status = "consumed";
      req.completed_at = nowSec();
      req.result = { text: `Executed (${req.label}).` };
      addAudit("consumed", req.id, req.label);
      db.revision++;
      saveDb();
      return jsonResponse({ ok: true });
    }
    if (path === "pause" && method === "POST") {
      db.paused = Boolean(body.paused);
      if (db.paused) {
        db.requests.forEach((r) => {
          if (r.status === "pending" || r.status === "approved") {
            r.status = "revoked";
            r.completed_at = nowSec();
          }
        });
      }
      addAudit(db.paused ? "paused" : "resumed", null, "");
      db.revision++;
      saveDb();
      return jsonResponse({ ok: true });
    }
    if (path === "kill" && method === "POST") {
      db.killed = Boolean(body.killed);
      if (db.killed) db.paused = true;
      db.revision++;
      saveDb();
      return jsonResponse({ ok: true });
    }
    if (path === "voice/mute" && method === "POST") {
      db.voice.muted = Boolean(body.muted);
      db.revision++;
      saveDb();
      return jsonResponse({ ok: true });
    }
    if (path === "plugins/enable" && method === "POST") {
      const pl = db.plugins.find((p) => p.id === body.id);
      if (pl) pl.enabled = Boolean(body.enabled);
      db.revision++;
      saveDb();
      return jsonResponse({ ok: true });
    }
    if (path === "memory/workspaces") {
      if (method === "POST") {
        const ws = { id: uid("ws"), title: (body.title || "Workspace").trim(), created_at: nowSec() };
        db.workspaces.push(ws);
        saveDb();
        return jsonResponse(ws);
      }
      return jsonResponse({ items: db.workspaces });
    }
    if (path === "memory/projects") {
      if (method === "POST") {
        const p = { id: uid("prj"), workspace_id: body.workspace, title: (body.title || "Project").trim(), created_at: nowSec() };
        db.projects.push(p);
        saveDb();
        return jsonResponse(p);
      }
      const ws = url.searchParams.get("workspace");
      return jsonResponse({ items: db.projects.filter((p) => p.workspace_id === ws) });
    }
    if (path === "memory/records") {
      if (method === "POST") {
        const r = {
          id: uid("rec"), workspace_id: body.workspace, project_id: body.project,
          kind: body.kind || "task", title: (body.title || "Note").trim(),
          body: (body.body || "").trim(), updated_at: nowSec()
        };
        db.records.unshift(r);
        saveDb();
        return jsonResponse(r);
      }
      const ws = url.searchParams.get("workspace");
      const prj = url.searchParams.get("project");
      const q = (url.searchParams.get("q") || "").toLowerCase();
      const kind = url.searchParams.get("kind") || "";
      const items = db.records.filter((r) =>
        r.workspace_id === ws && r.project_id === prj &&
        (!kind || r.kind === kind) &&
        (!q || r.title.toLowerCase().includes(q) || r.body.toLowerCase().includes(q))
      );
      return jsonResponse({ items });
    }
    if (path === "memory/records/delete" && method === "POST") {
      db.records = db.records.filter((r) => r.id !== body.id);
      saveDb();
      return jsonResponse({ ok: true });
    }
    if (path === "webhooks/add" && method === "POST") {
      db.webhooks.push({ id: uid("wh"), name: body.name || "Webhook", url: body.url || "" });
      db.revision++;
      saveDb();
      return jsonResponse({ ok: true });
    }
    if (path === "webhooks/remove" && method === "POST") {
      db.webhooks = db.webhooks.filter((w) => w.id !== body.id);
      db.revision++;
      saveDb();
      return jsonResponse({ ok: true });
    }
    if (path === "mcp/add" && method === "POST") {
      db.mcp.push({ id: uid("mcp"), name: body.name || "MCP", url: body.url || "", tools: [] });
      db.revision++;
      saveDb();
      return jsonResponse({ ok: true });
    }
    if (path === "mcp/remove" && method === "POST") {
      db.mcp = db.mcp.filter((m) => m.id !== body.id);
      db.revision++;
      saveDb();
      return jsonResponse({ ok: true });
    }
    if (path === "google/config" && method === "POST") {
      db.google_client_id = (body.client_id || "").trim();
      db.revision++;
      saveDb();
      return jsonResponse({ ok: true });
    }
    if (path === "brain/config" && method === "POST") {
      db.openjarvis_url = (body.url || "").trim();
      db.revision++;
      saveDb();
      return jsonResponse({ ok: true, enabled: Boolean(db.openjarvis_url), url: db.openjarvis_url });
    }
    if (path === "brain/status") {
      return jsonResponse({ enabled: Boolean(db.openjarvis_url), reachable: false, url: db.openjarvis_url, message: "Serverless web preview mode (no local OpenJarvis daemon connected)." });
    }
    if (path === "brain/ask" && method === "POST") {
      return jsonResponse({ reply: "Jarvis Companion is running in serverless GitHub Pages HUD mode. Tap APK in the top bar to download the Android app." });
    }

    return jsonResponse({ ok: true });
  }

  window.fetch = function (input, init) {
    const urlStr = typeof input === "string" ? input : (input && input.url ? input.url : "");
    if (urlStr.startsWith("/api/") || urlStr.includes("/api/")) {
      return Promise.resolve(handleApi(urlStr, init));
    }
    return realFetch(input, init);
  };
})();
