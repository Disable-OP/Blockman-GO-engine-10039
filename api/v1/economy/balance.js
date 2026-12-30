'use strict';
const { sendJson, requireMethod, handleServerError } = require('../../../lib/server/http');
const { requireSession } = require('../../../lib/server/auth');
const { getBalance } = require('../../../lib/server/economy');
module.exports = async function handler(req, res) {
  if (!requireMethod(req, res, ['GET'])) return;
  const session = requireSession(req, res);
  if (!session) return;
  try {
    return sendJson(res, 200, { code: 1, data: { userId: session.sub, currency: 'gcubes', amount: await getBalance(session.sub) } });
  } catch (error) { return handleServerError(res, error); }
};
