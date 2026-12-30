'use strict';
const crypto = require('crypto');
const { redisCommand } = require('./redis');
const { clientAddress } = require('./http');
const INCREMENT_WITH_TTL = [
  "local count = redis.call('INCR', KEYS[1])",
  "if count == 1 then redis.call('EXPIRE', KEYS[1], tonumber(ARGV[1])) end",
  'return count'
].join('\n');
async function allowRequest(req, operation, limit, windowSeconds) {
  const address = clientAddress(req);
  const digest = crypto.createHash('sha256').update(address).digest('hex').slice(0, 32);
  const key = 'bmg:rate:' + operation + ':' + digest;
  const count = Number(await redisCommand('EVAL', INCREMENT_WITH_TTL, 1, key, windowSeconds));
  return Number.isFinite(count) && count <= limit;
}
module.exports = { allowRequest };
