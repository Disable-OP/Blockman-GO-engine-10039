'use strict';
const { redisCommand } = require('./redis');

const MUTATE_BALANCE_SCRIPT = [
  "local previous = redis.call('GET', KEYS[3])",
  "if previous then local receipt = cjson.decode(previous); return {2, tostring(receipt.balance), receipt.transactionId} end",
  "local balance = tonumber(redis.call('GET', KEYS[1]) or '0')",
  'local delta = tonumber(ARGV[1])',
  "if not balance or not delta then return {-2, '0', ''} end",
  "if delta < 0 and balance < -delta then return {-1, tostring(balance), ''} end",
  'local nextBalance = balance + delta',
  "if nextBalance < 0 or nextBalance > 9007199254740991 then return {-2, tostring(balance), ''} end",
  "local entry = cjson.decode(ARGV[2])",
  'entry.balanceAfter = nextBalance',
  'local encodedEntry = cjson.encode(entry)',
  "redis.call('SET', KEYS[1], tostring(nextBalance))",
  "redis.call('LPUSH', KEYS[2], encodedEntry)",
  "redis.call('LTRIM', KEYS[2], 0, 99)",
  "redis.call('SET', KEYS[3], cjson.encode({balance=nextBalance, transactionId=entry.id}), 'EX', tonumber(ARGV[3]))",
  'return {1, tostring(nextBalance), entry.id}'
].join('\n');

async function mutateBalance(userId, delta, entry, idempotencyKey) {
  const result = await redisCommand(
    'EVAL', MUTATE_BALANCE_SCRIPT, 3,
    'bmg:wallet:' + userId, 'bmg:ledger:' + userId,
    'bmg:economy:receipt:' + userId + ':' + idempotencyKey,
    String(delta), JSON.stringify(entry), 2592000
  );
  if (!Array.isArray(result) || result.length < 2) throw new Error('Unexpected wallet transaction result.');
  return { status: Number(result[0]), balance: Number(result[1]), transactionId: result[2] == null ? null : String(result[2]) };
}
async function getBalance(userId) {
  const raw = await redisCommand('GET', 'bmg:wallet:' + userId);
  const balance = Number(raw == null ? 0 : raw);
  return Number.isSafeInteger(balance) && balance >= 0 ? balance : 0;
}
async function getTransactions(userId, count) {
  const rows = await redisCommand('LRANGE', 'bmg:ledger:' + userId, 0, Math.max(0, count - 1));
  if (!Array.isArray(rows)) return [];
  return rows.map(function parseRow(row) {
    try { return JSON.parse(row); } catch (error) { return null; }
  }).filter(Boolean);
}
module.exports = { mutateBalance, getBalance, getTransactions };
