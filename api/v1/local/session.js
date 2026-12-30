module.exports = function handler(req, res) {
  res.setHeader("Cache-Control", "no-store");
  res.setHeader("Content-Type", "application/json; charset=utf-8");
  if (req.method !== "POST") {
    res.setHeader("Allow", "POST");
    return res.status(405).json({ code: 0, message: "method_not_allowed" });
  }

  const body = req.body && typeof req.body === "object" ? req.body : {};
  const requestedName = typeof body.displayName === "string" ? body.displayName.trim() : "";
  const displayName = requestedName.replace(/[^\p{L}\p{N}_ -]/gu, "").slice(0, 20) || "Player";

  // Guest sessions are intentionally stateless and carry no account privileges.
  return res.status(200).json({
    code: 1,
    data: {
      userId: 1,
      displayName,
      sessionType: "guest",
      token: "local-guest",
      gameId: "g_local",
      server: { host: "127.0.0.1", port: 19130, protocol: "raknet-udp" }
    }
  });
};
