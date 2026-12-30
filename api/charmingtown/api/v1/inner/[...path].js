// Vercel catch-all for the ManorRequest Inner API routes identified in
// engine-main/server/src/Network/ManorRequest.cpp.
// Read routes return schema-shaped empty/default data for standalone mode.
// Mutations intentionally fail closed until durable storage is configured.
const send = (res, status, payload) =>
  res.status(status).setHeader("Cache-Control", "no-store").json(payload);
const ok = (data = {}) => ({ code: 1, data });
const unsupported = (operation) => ({
  code: 0,
  message: operation + "_requires_persistent_backend"
});

module.exports = function handler(req, res) {
  res.setHeader("Content-Type", "application/json; charset=utf-8");
  const parts = Array.isArray(req.query.path) ? req.query.path : [];
  const path = parts.join("/");
  const method = req.method || "GET";

  if (method !== "GET" && method !== "POST") {
    res.setHeader("Allow", "GET, POST");
    return send(res, 405, { code: 0, message: "method_not_allowed" });
  }

  // Money. loadGameMoney's callback reads data.amount.
  if (method === "GET" && /^user\/money\/\d+$/.test(path)) {
    return send(res, 200, ok({ amount: 0 }));
  }

  // Manor read APIs.
  if (method === "GET" && path === "manor/level/config") {
    return send(res, 200, ok({ levels: [], standalone: true }));
  }
  if (method === "GET" && path === "manor/charm") {
    // This route is also used for rankings; empty list is safe for both.
    return send(res, 200, ok([]));
  }
  if (method === "GET" && path === "manor/potential") {
    return send(res, 200, ok([]));
  }
  if (method === "GET" && /^manor\/cost\/\d+$/.test(path)) {
    return send(res, 200, ok({ value: 0 }));
  }
  if (method === "GET" && /^manor\/find\/\d+$/.test(path)) {
    return send(res, 200, ok({ exists: false, manorId: "" }));
  }
  if (method === "GET" && /^manor\/receive\/\d+$/.test(path)) {
    return send(res, 200, ok({ exists: false, items: [] }));
  }
  if (method === "GET" && /^manor\/sale\/\d+$/.test(path)) {
    return send(res, 200, ok({ amount: 0 }));
  }
  if (method === "GET" && /^manor\/ranking\/\d+$/.test(path)) {
    return send(res, 200, ok({ rank: 0, score: 0 }));
  }

  // Read-only collections. These are empty until storage/data is implemented.
  if (method === "GET" && /^furniture\/[^/]+$/.test(path)) {
    return send(res, 200, ok([]));
  }
  if (method === "GET" && /^house\/[^/]+$/.test(path)) {
    return send(res, 200, ok([]));
  }
  if (method === "GET" && /^plough\/[^/]+$/.test(path)) {
    return send(res, 200, ok([]));
  }
  if (method === "GET" && /^manor\/backpack\/[^/]+$/.test(path)) {
    return send(res, 200, ok({}));
  }
  if (method === "GET" && /^block\/[^/]+$/.test(path)) {
    return send(res, 200, ok({}));
  }
  if (method === "GET" && /^message\/\d+$/.test(path)) {
    return send(res, 200, ok({ records: [], list: [], total: 0 }));
  }

  // These routes mutate player/world state. Do not report false success.
  if (method === "POST") {
    const knownMutations = new Set([
      "user/money/trade", "manor/receive", "manor/praise", "manor/visit",
      "furniture/buy", "furniture/put", "house/unlock", "house/build",
      "plough/crop", "plough/plucking"
    ]);
    if (knownMutations.has(path) ||
        /^manor\/(upgrade|backpack|block)\//.test(path) ||
        /^block\//.test(path) ||
        /^message\/remove\//.test(path)) {
      return send(res, 501, unsupported(path.replace(/[^a-zA-Z0-9_-]/g, "_")));
    }
  }

  return send(res, 404, { code: 0, message: "unknown_inner_api_route", path });
};
