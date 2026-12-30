'use strict';
const { redisCommand, decodeHash } = require('../../../lib/server/redis');
const { sendJson, requireMethod, handleServerError } = require('../../../lib/server/http');
const { requireSession } = require('../../../lib/server/auth');
const { getBalance } = require('../../../lib/server/economy');

module.exports = async function handler(req, res) {
  if (!requireMethod(req, res, ['GET'])) return;
  const session = requireSession(req, res);
  if (!session) return;
  try {
    const user = decodeHash(await redisCommand('HGETALL', 'bmg:user:' + session.sub));
    if (!user.username) return sendJson(res, 404, { code: 0, message: 'account_not_found' });
    return sendJson(res, 200, { code: 1, data: {
      userId: user.id, username: user.username, createdAt: user.createdAt,
      gcubes: await getBalance(session.sub), sessionType: 'online'
    }});
  } catch (error) { return handleServerError(res, error); }
};
