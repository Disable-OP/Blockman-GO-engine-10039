'use strict';
const { sendJson, requireMethod, handleServerError } = require('../../../lib/server/http');
const { requireSession } = require('../../../lib/server/auth');
const { getTransactions } = require('../../../lib/server/economy');
module.exports = async function handler(req, res) {
  if (!requireMethod(req, res, ['GET'])) return;
  const session = requireSession(req, res);
  if (!session) return;
  try {
    return sendJson(res, 200, { code: 1, data: { transactions: await getTransactions(session.sub, 25) } });
  } catch (error) { return handleServerError(res, error); }
};
