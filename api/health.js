module.exports = function handler(req, res) {
  res.setHeader("Cache-Control", "no-store");
  res.setHeader("Content-Type", "application/json; charset=utf-8");
  if (req.method !== "GET" && req.method !== "HEAD") {
    res.setHeader("Allow", "GET, HEAD");
    return res.status(405).json({ ok: false, error: "method_not_allowed" });
  }
  return res.status(200).json({
    ok: true,
    service: "blockman-go-engine-api",
    apiVersion: 1,
    capabilities: {
      health: true,
      localSessions: true,
      gameConfig: true,
      persistentAccounts: Boolean(process.env.UPSTASH_REDIS_REST_URL && process.env.UPSTASH_REDIS_REST_TOKEN && process.env.BMG_AUTH_SECRET),
      persistentGcubesWallet: Boolean(process.env.UPSTASH_REDIS_REST_URL && process.env.UPSTASH_REDIS_REST_TOKEN && process.env.BMG_AUTH_SECRET),
      multiplayerLobbyMetadata: Boolean(process.env.UPSTASH_REDIS_REST_URL && process.env.UPSTASH_REDIS_REST_TOKEN && process.env.BMG_AUTH_SECRET),
      raknetTransport: false
    },
    note: "HTTP API only. Game traffic uses the native RakNet server, not this endpoint."
  });
};
