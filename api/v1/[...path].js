'use strict';

const { sendJson } = require('../../lib/server/http');

// Keep the externally visible REST URLs stable while packaging all standalone
// account/economy/map/multiplayer routes into one Vercel Serverless Function.
// Vercel Hobby currently limits the number of functions in a deployment; the
// route implementations live under lib/ and are loaded as ordinary modules.
const ROUTES = Object.freeze({
  'accounts/register': require('../../lib/server/routes/accounts/register'),
  'accounts/login': require('../../lib/server/routes/accounts/login'),
  'accounts/profile': require('../../lib/server/routes/accounts/profile'),

  'economy/balance': require('../../lib/server/routes/economy/balance'),
  'economy/transactions': require('../../lib/server/routes/economy/transactions'),
  'economy/spend': require('../../lib/server/routes/economy/spend'),
  'economy/award': require('../../lib/server/routes/economy/award'),

  'maps/catalog': require('../../lib/server/routes/maps/catalog'),
  'multiplayer/rooms': require('../../lib/server/routes/multiplayer/rooms')
});

function resolveRoute(req) {
  const queryPath = req && req.query ? req.query.path : null;
  let segments = [];

  if (Array.isArray(queryPath)) {
    segments = queryPath;
  } else if (typeof queryPath === 'string') {
    segments = queryPath.split('/');
  } else {
    const rawUrl = req && typeof req.url === 'string' ? req.url : '';
    const pathname = rawUrl.split('?')[0];
    const prefix = '/api/v1/';
    if (pathname.indexOf(prefix) === 0) {
      segments = pathname.slice(prefix.length).split('/');
    }
  }

  return segments
    .map(function normalize(part) { return String(part || '').trim(); })
    .filter(function keep(part) { return part.length > 0; })
    .join('/');
}

module.exports = async function standaloneV1Router(req, res) {
  const route = resolveRoute(req);
  const handler = ROUTES[route];

  if (typeof handler !== 'function') {
    return sendJson(res, 404, {
      code: 0,
      message: 'route_not_found',
      route: route
    });
  }

  try {
    return await handler(req, res);
  } catch (error) {
    console.error('[standalone-v1-router] unhandled route exception:', error && error.message
      ? error.message : 'unknown_error');
    return sendJson(res, 500, {
      code: 0,
      message: 'internal_server_error'
    });
  }
};
