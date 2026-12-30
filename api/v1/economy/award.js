'use strict';
const crypto = require('crypto');
const { sendJson, getBody, requireMethod, safeEqual, handleServerError } = require('../../../lib/server/http');
const { mutateBalance } = require('../../../lib/server/economy');
module.exports = async function handler(req, res) {
  if (!requireMethod(req, res, ['POST'])) return;
  const serviceSecret = process.env.BMG_ECONOMY_SERVICE_SECRET;
  if (typeof serviceSecret !== 'string' || Buffer.byteLength(serviceSecret, 'utf8') < 32) {
    const error = new Error('BMG_ECONOMY_SERVICE_SECRET is not configured.');
    error.code = 'ECONOMY_SECRET_UNCONFIGURED';
    return handleServerError(res, error);
  }
  const header = req.headers && req.headers.authorization;
  const match = typeof header === 'string' ? /^Bearer\s+(.+)$/i.exec(header) : null;
  if (!match || !safeEqual(match[1], serviceSecret)) return sendJson(res, 401, { code: 0, message: 'service_authentication_required' });
  const body = getBody(req);
  const userId = typeof body.userId === 'string' ? body.userId : '';
  const amount = Number(body.amount);
  const requestId = typeof body.requestId === 'string' ? body.requestId : '';
  const reason = typeof body.reason === 'string' ? body.reason.trim() : '';
  if (!/^[a-f0-9]{32}$/i.test(userId) || !Number.isSafeInteger(amount) || amount < 1 || amount > 10000000 ||
      !/^[a-zA-Z0-9_-]{12,96}$/.test(requestId) || !/^[a-zA-Z0-9_.:-]{3,80}$/.test(reason)) {
    return sendJson(res, 400, { code: 0, message: 'invalid_reward_payload' });
  }
  try {
    const entry = {
      id: crypto.randomBytes(12).toString('hex'), type: 'credit', currency: 'gcubes',
      amount: amount, reason: reason, createdAt: new Date().toISOString()
    };
    const result = await mutateBalance(userId, amount, entry, 'award-' + requestId);
    if (result.status === -2) return sendJson(res, 400, { code: 0, message: 'wallet_transaction_rejected' });
    return sendJson(res, 200, { code: 1, data: {
      userId: userId, currency: 'gcubes', amount: result.balance, transactionId: result.transactionId, duplicate: result.status === 2
    }});
  } catch (error) { return handleServerError(res, error); }
};
