// Vercel Function target for the legacy /charmingtown/api/v1/inner/* rewrite.
const send = (res, status, payload) =>
  res.status(status).setHeader("Cache-Control", "no-store").json(payload);
const ok = (data = {}) => ({ code: 1, data });
const unsupported = (operation) => ({
  code: 0,
  message: operation + "_requires_persistent_backend"
});

module.exports = function handler(req, res) {
  res.setHeader("Content-Type", "application/json; charset=utf-8");
  const rawPath = req.query.path;
  const path = (Array.isArray(rawPath) ? rawPath.join("/") : String(rawPath || ""))
    .replace(/^\/+|\/+$/g, "");
  const method = req.method || "GET";

  if (method !== "GET" && method !== "POST") {
    res.setHeader("Allow", "GET, POST");
    return send(res, 405, { code: 0, message: "method_not_allowed" });
  }
  if (method === "GET" && /^user\/money\/\d+$/.test(path)) return send(res, 200, ok({ amount: 0 }));
  if (method === "GET" && path === "manor/level/config") return send(res, 200, ok({ levels: [], standalone: true }));
  if (method === "GET" && path === "manor/charm") return send(res, 200, ok({ content: [] }));
  if (method === "GET" && path === "manor/potential") return send(res, 200, ok({ content: [] }));
  if (method === "GET" && /^manor\/cost\/\d+$/.test(path)) return send(res, 200, ok({ value: 0 }));
  if (method === "GET" && /^manor\/find\/\d+$/.test(path)) return send(res, 200, ok({ exists: false, manorId: "" }));
  if (method === "GET" && /^manor\/receive\/\d+$/.test(path)) return send(res, 200, ok({ exists: false, items: [] }));
  if (method === "GET" && /^manor\/sale\/\d+$/.test(path)) return send(res, 200, ok({ amount: 0 }));
  if (method === "GET" && /^manor\/ranking\/\d+$/.test(path)) return send(res, 200, ok({ rank: 0, score: 0 }));
  if (method === "GET" && /^furniture\/[^/]+$/.test(path)) return send(res, 200, ok([]));
  if (method === "GET" && /^house\/[^/]+$/.test(path)) return send(res, 200, ok([]));
  if (method === "GET" && /^plough\/[^/]+$/.test(path)) return send(res, 200, ok([]));
  if (method === "GET" && /^manor\/backpack\/[^/]+$/.test(path)) return send(res, 200, ok({}));
  if (method === "GET" && /^block\/[^/]+$/.test(path)) return send(res, 200, ok({}));
  if (method === "GET" && /^message\/\d+$/.test(path)) return send(res, 200, ok({ content: [], number: 0 }));

  if (method === "POST") {
    const knownMutations = new Set([
      "user/money/trade", "manor/receive", "manor/praise", "manor/visit",
      "furniture/buy", "furniture/put", "house/unlock", "house/build",
      "plough/crop", "plough/plucking"
    ]);
    if (knownMutations.has(path) || /^manor\/(upgrade|backpack|block)\//.test(path) ||
        /^block\//.test(path) || /^message\/remove\//.test(path)) {
      return send(res, 501, unsupported(path.replace(/[^a-zA-Z0-9_-]/g, "_")));
    }
  }
  return send(res, 404, { code: 0, message: "unknown_inner_api_route", path });
};
