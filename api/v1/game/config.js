module.exports = function handler(req, res) {
  res.setHeader("Cache-Control", "no-store");
  res.setHeader("Content-Type", "application/json; charset=utf-8");
  if (req.method !== "GET") {
    res.setHeader("Allow", "GET");
    return res.status(405).json({ code: 0, message: "method_not_allowed" });
  }
  return res.status(200).json({
    code: 1,
    data: {
      apiVersion: 1,
      mode: "standalone",
      gameId: "g_local",
      displayName: "Player",
      transport: {
        protocol: "raknet-udp",
        host: "127.0.0.1",
        port: 19130,
        authoritative: true
      },
      features: {
        localWorld: true,
        localInventoryPersistence: false,
        accounts: Boolean(process.env.UPSTASH_REDIS_REST_URL && process.env.UPSTASH_REDIS_REST_TOKEN && process.env.BMG_AUTH_SECRET),
        gcubesWallet: Boolean(process.env.UPSTASH_REDIS_REST_URL && process.env.UPSTASH_REDIS_REST_TOKEN && process.env.BMG_AUTH_SECRET),
        lobbyMetadata: Boolean(process.env.UPSTASH_REDIS_REST_URL && process.env.UPSTASH_REDIS_REST_TOKEN && process.env.BMG_AUTH_SECRET),
        nativeRakNetServerConfigured: Boolean(process.env.BMG_RAKNET_HOST && process.env.BMG_RAKNET_PORT),
        matchmaking: false,
        purchases: false
      }
    }
  });
};
