'use strict';
const { redisCommand, decodeHash } = require('../../../lib/server/redis');
const { sendJson, getBody, requireMethod, handleServerError } = require('../../../lib/server/http');
const { secretConfigured, issueSessionToken, passwordMatches } = require('../../../lib/server/auth');
const { allowRequest } = require('../../../lib/server/rate-limit');

module.exports = async function handler(req, res) {
  if (!requireMethod(req, res, ['POST'])) return;
  if (!secretConfigured()) return sendJson(res, 503, { code: 0, message: 'auth_secret_unconfigured' });
  try {
    if (!await allowRequest(req, 'login', 12, 900)) return sendJson(res, 429, { code: 0, message: 'rate_limit_exceeded' });
    const body = getBody(req);
    const username = typeof body.username === 'string' ? body.username.trim() : '';
    const password = typeof body.password === 'string' ? body.password : '';
    if (!/^[A-Za-z0-9_]{3,24}$/.test(username) || password.length < 1 || password.length > 128) {
      return sendJson(res, 401, { code: 0, message: 'invalid_username_or_password' });
    }
    const userId = await redisCommand('GET', 'bmg:username:' + username.toLowerCase());
    if (typeof userId !== 'string' || !/^[a-f0-9]{32}$/i.test(userId)) {
      return sendJson(res, 401, { code: 0, message: 'invalid_username_or_password' });
    }
    const user = decodeHash(await redisCommand('HGETALL', 'bmg:user:' + userId));
    if (user.usernameKey !== username.toLowerCase() ||
        !passwordMatches(password, String(user.passwordSalt || ''), String(user.passwordHash || ''))) {
      return sendJson(res, 401, { code: 0, message: 'invalid_username_or_password' });
    }
    const session = issueSessionToken(userId, user.username);
    const balanceRaw = await redisCommand('GET', 'bmg:wallet:' + userId);
    return sendJson(res, 200, { code: 1, data: {
      userId: userId, username: user.username, token: session.token, expiresAt: session.expiresAt,
      gcubes: Math.max(0, Number(balanceRaw == null ? 0 : balanceRaw) || 0), sessionType: 'online'
    }});
  } catch (error) { return handleServerError(res, error); }
};
