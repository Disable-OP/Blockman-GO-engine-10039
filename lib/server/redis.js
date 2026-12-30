'use strict';
const REST_URL = String(process.env.UPSTASH_REDIS_REST_URL || '').replace(/\/+$/, '');
const REST_TOKEN = String(process.env.UPSTASH_REDIS_REST_TOKEN || '');

function storageConfigured() { return Boolean(REST_URL && REST_TOKEN); }
async function redisCommand() {
  const command = Array.prototype.slice.call(arguments);
  if (!storageConfigured()) {
    const error = new Error('Persistent Redis storage is not configured.');
    error.code = 'STORAGE_UNAVAILABLE';
    throw error;
  }
  let response;
  try {
    response = await fetch(REST_URL, {
      method: 'POST',
      headers: { Authorization: 'Bearer ' + REST_TOKEN, 'Content-Type': 'application/json' },
      body: JSON.stringify(command)
    });
  } catch (cause) {
    const error = new Error('Persistent storage request failed.');
    error.code = 'STORAGE_COMMAND_FAILED';
    throw error;
  }
  let payload;
  try { payload = await response.json(); } catch (cause) { payload = null; }
  if (!response.ok || !payload || payload.error) {
    const error = new Error('Persistent storage command failed.');
    error.code = 'STORAGE_COMMAND_FAILED';
    throw error;
  }
  return payload.result;
}
function decodeHash(value) {
  if (!value) return {};
  if (!Array.isArray(value)) return typeof value === 'object' ? value : {};
  const result = {};
  for (let index = 0; index + 1 < value.length; index += 2) result[String(value[index])] = value[index + 1];
  return result;
}
module.exports = { redisCommand, decodeHash, storageConfigured };
