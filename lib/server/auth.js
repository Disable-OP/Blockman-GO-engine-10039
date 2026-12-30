'use strict';
const crypto = require('crypto');
const { sendJson, safeEqual } = require('./http');
const TOKEN_LIFETIME_SECONDS = 7 * 24 * 60 * 60;

function secretConfigured() {
  return typeof process.env.BMG_AUTH_SECRET === 'string' &&
    Buffer.byteLength(process.env.BMG_AUTH_SECRET, 'utf8') >= 32;
}
function authSecret() {
  if (!secretConfigured()) {
    const error = new Error('BMG_AUTH_SECRET must be configured and at least 32 bytes long.');
    error.code = 'AUTH_SECRET_UNCONFIGURED';
    throw error;
  }
  return process.env.BMG_AUTH_SECRET;
}
function base64Url(input) {
  return Buffer.from(input).toString('base64').replace(/=/g, '').replace(/\+/g, '-').replace(/\//g, '_');
}
function hmac(input, secret) {
  return crypto.createHmac('sha256', secret).update(input).digest('base64').replace(/=/g, '').replace(/\+/g, '-').replace(/\//g, '_');
}
function issueSessionToken(userId, username) {
  const now = Math.floor(Date.now() / 1000);
  const claims = { iss: 'blockman-go-standalone', sub: String(userId), username: String(username), iat: now, exp: now + TOKEN_LIFETIME_SECONDS };
  const encoded = base64Url(JSON.stringify(claims));
  return { token: encoded + '.' + hmac(encoded, authSecret()), expiresAt: claims.exp };
}
function verifySessionToken(token) {
  if (!secretConfigured() || typeof token !== 'string' || token.length > 4096) return null;
  const parts = token.split('.');
  if (parts.length !== 2) return null;
  if (!safeEqual(parts[1], hmac(parts[0], process.env.BMG_AUTH_SECRET))) return null;
  let claims;
  try {
    const normalized = parts[0].replace(/-/g, '+').replace(/_/g, '/');
    claims = JSON.parse(Buffer.from(normalized, 'base64').toString('utf8'));
  } catch (error) { return null; }
  const now = Math.floor(Date.now() / 1000);
  if (!claims || claims.iss !== 'blockman-go-standalone' ||
      typeof claims.sub !== 'string' || !/^[a-f0-9]{32}$/i.test(claims.sub) ||
      typeof claims.username !== 'string' || !Number.isInteger(claims.exp) || claims.exp <= now ||
      !Number.isInteger(claims.iat) || claims.iat > now + 60) return null;
  return claims;
}
function requireSession(req, res) {
  if (!secretConfigured()) {
    sendJson(res, 503, { code: 0, message: 'auth_secret_unconfigured' });
    return null;
  }
  const header = req.headers && req.headers.authorization;
  const match = typeof header === 'string' ? /^Bearer\s+(.+)$/i.exec(header) : null;
  const claims = match ? verifySessionToken(match[1]) : null;
  if (!claims) {
    sendJson(res, 401, { code: 0, message: 'authentication_required' });
    return null;
  }
  return claims;
}
function passwordHash(password, saltHex) {
  return crypto.scryptSync(password, Buffer.from(saltHex, 'hex'), 64,
    { N: 16384, r: 8, p: 1, maxmem: 64 * 1024 * 1024 }).toString('hex');
}
function passwordMatches(password, saltHex, expectedHex) {
  if (typeof expectedHex !== 'string' || !/^[a-f0-9]{128}$/i.test(expectedHex) ||
      typeof saltHex !== 'string' || !/^[a-f0-9]{32}$/i.test(saltHex)) return false;
  const actual = Buffer.from(passwordHash(password, saltHex), 'hex'), expected = Buffer.from(expectedHex, 'hex');
  return actual.length === expected.length && crypto.timingSafeEqual(actual, expected);
}
module.exports = { TOKEN_LIFETIME_SECONDS, secretConfigured, issueSessionToken, verifySessionToken, requireSession, passwordHash, passwordMatches };
