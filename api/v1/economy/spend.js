'use strict';
const crypto = require('crypto');
const { sendJson, getBody, requireMethod, handleServerError } = require('../../../lib/server/http');
const { requireSession } = require('../../../lib/server/auth');
const { mutateBalance } = require('../../../lib/server/economy');
module.exports = async function handler(req, res) {
  if (!requireMethod(req, res, ['POST'])) return;
  const session = requireSession(req, res);
  if (!session) return;
  const body = getBody(req);
  const amount = Number(body.amount);
  const purpose = typeof body.purpose === 'string' ? body.purpose.trim() : '';
  const idempotencyKey = typeof body.idempotencyKey === 'string' ? body.idempotencyKey : '';
  if (!Number.isSafeInteger(amount) || amount < 1 || amount > 10000000) {
    return sendJson(res, 400, { code: 0, message: 'amount_must_be_a_positive_integer' });
  }
  if (!/^[a-zA-Z0-9_-]{3,64}$/.test(purpose)) return sendJson(res, 400, { code: 0, message: 'invalid_purchase_purpose' });
  if (!/^[a-zA-Z0-9_-]{12,96}$/.test(idempotencyKey)) return sendJson(res, 400, { code: 0, message: 'idempotency_key_required' });
  try {
    const entry = {
      id: crypto.randomBytes(12).toString('hex'), type: 'debit', currency: 'gcubes',
      amount: -amount, purpose: purpose, createdAt: new Date().toISOString()
    };
    const result = await mutateBalance(session.sub, -amount, entry, 'spend-' + idempotencyKey);
    if (result.status === -1) return sendJson(res, 409, { code: 0, message: 'insufficient_gcubes', data: { amount: result.balance } });
    if (result.status === -2) return sendJson(res, 400, { code: 0, message: 'wallet_transaction_rejected' });
    return sendJson(res, 200, { code: 1, data: {
      currency: 'gcubes', amount: result.balance, transactionId: result.transactionId, duplicate: result.status === 2
    }});
  } catch (error) { return handleServerError(res, error); }
};
