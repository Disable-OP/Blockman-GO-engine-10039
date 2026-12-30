'use strict';
const crypto = require('crypto');

function sendJson(res, status, payload) {
  res.setHeader('Cache-Control', 'no-store');
  res.setHeader('Content-Type', 'application/json; charset=utf-8');
  res.setHeader('X-Content-Type-Options', 'nosniff');
  return res.status(status).json(payload);
}
function getBody(req) {
  return req && req.body && typeof req.body === 'object' && !Array.isArray(req.body) ? req.body : {};
}
function requireMethod(req, res, allowed) {
  if (allowed.indexOf(req.method || 'GET') !== -1) return true;
  res.setHeader('Allow', allowed.join(', '));
  sendJson(res, 405, { code: 0, message: 'method_not_allowed' });
  return false;
}
function safeEqual(a, b) {
  if (typeof a !== 'string' || typeof b !== 'string') return false;
  const left = Buffer.from(a, 'utf8'), right = Buffer.from(b, 'utf8');
  return left.length === right.length && crypto.timingSafeEqual(left, right);
}
function clientAddress(req) {
  const real = req.headers && req.headers['x-real-ip'];
  const forwarded = req.headers && req.headers['x-forwarded-for'];
  const raw = (typeof real === 'string' && real) ||
    (typeof forwarded === 'string' && forwarded.split(',')[0]) || 'unknown';
  return String(raw).slice(0, 128);
}
function handleServerError(res, error) {
  if (error && ['STORAGE_UNAVAILABLE', 'AUTH_SECRET_UNCONFIGURED', 'ECONOMY_SECRET_UNCONFIGURED'].indexOf(error.code) !== -1) {
    return sendJson(res, 503, { code: 0, message: error.code.toLowerCase(), detail: 'Configure the documented Vercel environment variables before enabling persistent services.' });
  }
  if (error && error.code === 'STORAGE_COMMAND_FAILED') {
    console.error('[standalone-api] durable storage command failed');
    return sendJson(res, 503, { code: 0, message: 'persistent_storage_temporarily_unavailable' });
  }
  console.error('[standalone-api] request failed:', error && error.message ? error.message : 'unknown_error');
  return sendJson(res, 500, { code: 0, message: 'internal_server_error' });
}
module.exports = { sendJson, getBody, requireMethod, safeEqual, clientAddress, handleServerError };
