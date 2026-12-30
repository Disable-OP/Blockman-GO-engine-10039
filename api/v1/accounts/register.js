'use strict';
const crypto = require('crypto');
const { redisCommand } = require('../../../lib/server/redis');
const { sendJson, getBody, requireMethod, handleServerError } = require('../../../lib/server/http');
const { secretConfigured, issueSessionToken, passwordHash } = require('../../../lib/server/auth');
const { allowRequest } = require('../../../lib/server/rate-limit');

const REGISTER_SCRIPT = [
  "if redis.call('EXISTS', KEYS[1]) == 1 then return 0 end",
  "redis.call('HSET', KEYS[2], 'id', ARGV[1], 'username', ARGV[2], 'usernameKey', ARGV[3], 'passwordHash', ARGV[4], 'passwordSalt', ARGV[5], 'createdAt', ARGV[6])",
  "redis.call('SET', KEYS[1], ARGV[1])",
  "redis.call('SET', KEYS[3], ARGV[7])",
  'return 1'
].join('\n');

module.exports = async function handler(req, res) {
  if (!requireMethod(req, res, ['POST'])) return;
  if (!secretConfigured()) return sendJson(res, 503, { code: 0, message: 'auth_secret_unconfigured' });
  try {
    if (!await allowRequest(req, 'register', 8, 900)) return sendJson(res, 429, { code: 0, message: 'rate_limit_exceeded' });
    const body = getBody(req);
    const username = typeof body.username === 'string' ? body.username.trim() : '';
    const password = typeof body.password === 'string' ? body.password : '';
    if (!/^[A-Za-z0-9_]{3,24}$/.test(username)) return sendJson(res, 400, { code: 0, message: 'username_must_be_3_to_24_ascii_letters_digits_or_underscores' });
    if (password.length < 8 || password.length > 128) return sendJson(res, 400, { code: 0, message: 'password_must_be_8_to_128_characters' });

    const userId = crypto.randomBytes(16).toString('hex');
    const salt = crypto.randomBytes(16).toString('hex');
    const hash = passwordHash(password, salt);
    const usernameKey = username.toLowerCase();
    const createdAt = new Date().toISOString();
    const configuredInitial = Number.parseInt(process.env.BMG_INITIAL_GCUBES || '100', 10);
    const initialBalance = Number.isSafeInteger(configuredInitial) && configuredInitial >= 0 && configuredInitial <= 1000000 ? configuredInitial : 100;
    const created = Number(await redisCommand(
      'EVAL', REGISTER_SCRIPT, 3, 'bmg:username:' + usernameKey,
      'bmg:user:' + userId, 'bmg:wallet:' + userId,
      userId, username, usernameKey, hash, salt, createdAt, String(initialBalance)
    ));
    if (created !== 1) return sendJson(res, 409, { code: 0, message: 'username_already_registered' });
    const session = issueSessionToken(userId, username);
    return sendJson(res, 201, { code: 1, data: {
      userId: userId, username: username, token: session.token,
      expiresAt: session.expiresAt, gcubes: initialBalance, sessionType: 'online'
    }});
  } catch (error) { return handleServerError(res, error); }
};
