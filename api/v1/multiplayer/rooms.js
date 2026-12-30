'use strict';
const crypto = require('crypto');
const { redisCommand } = require('../../../lib/server/redis');
const { sendJson, getBody, requireMethod, handleServerError } = require('../../../lib/server/http');
const { requireSession } = require('../../../lib/server/auth');

const JOIN_ROOM_SCRIPT = [
  "local raw = redis.call('GET', KEYS[1])",
  "if not raw then return {-2, 'missing'} end",
  'local room = cjson.decode(raw)',
  'for _, player in ipairs(room.players) do',
  "  if player.userId == ARGV[1] then return {2, tostring(#room.players)} end",
  'end',
  "if #room.players >= tonumber(room.maxPlayers) then return {-1, tostring(#room.players)} end",
  "table.insert(room.players, { userId=ARGV[1], username=ARGV[2], joinedAt=ARGV[3] })",
  "room.updatedAt = ARGV[3]",
  "redis.call('SET', KEYS[1], cjson.encode(room), 'EX', 1800)",
  "redis.call('ZADD', KEYS[2], tonumber(ARGV[4]), room.id)",
  'return {1, tostring(#room.players)}'
].join('\n');

const LEAVE_ROOM_SCRIPT = [
  "local raw = redis.call('GET', KEYS[1])",
  "if not raw then return -2 end",
  'local room = cjson.decode(raw)',
  'local found = false',
  'for index = #room.players, 1, -1 do',
  "  if room.players[index].userId == ARGV[1] then table.remove(room.players, index); found = true end",
  'end',
  'if not found then return 0 end',
  'if #room.players == 0 then redis.call("DEL", KEYS[1]); redis.call("ZREM", KEYS[2], room.id); return 3 end',
  "if room.ownerId == ARGV[1] then room.ownerId = room.players[1].userId; room.ownerUsername = room.players[1].username end",
  "room.updatedAt = ARGV[2]",
  "redis.call('SET', KEYS[1], cjson.encode(room), 'EX', 1800)",
  "redis.call('ZADD', KEYS[2], tonumber(ARGV[3]), room.id)",
  'return 1'
].join('\n');

function decodeRoom(raw) {
  if (typeof raw !== 'string') return null;
  try { return JSON.parse(raw); } catch (error) { return null; }
}

module.exports = async function handler(req, res) {
  if (!requireMethod(req, res, ['GET', 'POST'])) return;
  const session = requireSession(req, res);
  if (!session) return;
  try {
    const indexKey = 'bmg:rooms:index';
    const nativeHost = typeof process.env.BMG_RAKNET_HOST === 'string' ? process.env.BMG_RAKNET_HOST.trim() : '';
    const nativePortValue = Number(process.env.BMG_RAKNET_PORT || '0');
    const nativePort = Number.isInteger(nativePortValue) && nativePortValue >= 1 && nativePortValue <= 65535 ? nativePortValue : null;
    const transportConfigured = Boolean(nativeHost && nativePort);

    if (req.method === 'GET') {
      await redisCommand('ZREMRANGEBYSCORE', indexKey, '-inf', Date.now() - 30 * 60 * 1000);
      const ids = await redisCommand('ZREVRANGE', indexKey, 0, 24);
      const roomIds = Array.isArray(ids) ? ids : [];
      if (roomIds.length === 0) return sendJson(res, 200, { code: 1, data: { rooms: [], transportConfigured: transportConfigured } });
      const values = await redisCommand.apply(null, ['MGET'].concat(roomIds.map(function (id) { return 'bmg:room:' + id; })));
      const rooms = (Array.isArray(values) ? values : []).map(decodeRoom).filter(Boolean).map(function (room) {
        return { id: room.id, ownerUsername: room.ownerUsername, gameType: room.gameType,
          playerCount: room.players.length, maxPlayers: room.maxPlayers, state: room.state,
          createdAt: room.createdAt, transport: room.transport,
          host: room.host || null, port: room.port || null,
          transportReady: Boolean(room.host && room.port) };
      });
      return sendJson(res, 200, { code: 1, data: { rooms: rooms, transportConfigured: transportConfigured } });
    }

    const body = getBody(req);
    const action = typeof body.action === 'string' ? body.action : '';
    const now = new Date().toISOString();
    if (action === 'create') {
      const gameType = typeof body.gameType === 'string' ? body.gameType : '';
      const parsedCap = Number(body.maxPlayers);
      const maxPlayers = Number.isSafeInteger(parsedCap) ? Math.min(16, Math.max(2, parsedCap)) : 8;
      if (!/^g(?:[0-9]{3,5}|_local)$/.test(gameType)) return sendJson(res, 400, { code: 0, message: 'invalid_game_type' });
      const id = crypto.randomBytes(8).toString('hex');
      const room = {
        id: id, ownerId: session.sub, ownerUsername: session.username,
        gameType: gameType, maxPlayers: maxPlayers,
        players: [{ userId: session.sub, username: session.username, joinedAt: now }],
        state: transportConfigured ? 'waiting_for_players' : 'waiting_for_native_server',
        transport: 'raknet-udp', host: nativeHost || null, port: nativePort,
        createdAt: now, updatedAt: now
      };
      const stored = await redisCommand('SET', 'bmg:room:' + id, JSON.stringify(room), 'EX', 1800, 'NX');
      if (stored !== 'OK') return sendJson(res, 503, { code: 0, message: 'room_creation_retry_required' });
      await redisCommand('ZADD', indexKey, Date.now(), id);
      return sendJson(res, 201, { code: 1, data: {
        room: { id: id, gameType: gameType, playerCount: 1, maxPlayers: maxPlayers, state: room.state },
        transport: { protocol: 'raknet-udp', host: room.host, port: room.port, configured: transportConfigured, ready: transportConfigured },
        note: 'This endpoint manages lobby metadata only; it does not host native RakNet gameplay.'
      }});
    }
    if (action === 'join') {
      const roomId = typeof body.roomId === 'string' ? body.roomId : '';
      if (!/^[a-f0-9]{16}$/i.test(roomId)) return sendJson(res, 400, { code: 0, message: 'invalid_room_id' });
      const result = await redisCommand('EVAL', JOIN_ROOM_SCRIPT, 2, 'bmg:room:' + roomId, indexKey,
        session.sub, session.username, now, Date.now());
      const status = Number(result && result[0]);
      if (status === -2) return sendJson(res, 404, { code: 0, message: 'room_not_found_or_expired' });
      if (status === -1) return sendJson(res, 409, { code: 0, message: 'room_full' });
      const joinedRoom = decodeRoom(await redisCommand('GET', 'bmg:room:' + roomId));
      if (!joinedRoom) return sendJson(res, 404, { code: 0, message: 'room_expired_after_join' });
      return sendJson(res, 200, { code: 1, data: {
        roomId: roomId, playerCount: Number(result[1]), alreadyJoined: status === 2,
        gameType: joinedRoom.gameType,
        transport: { protocol: joinedRoom.transport, host: joinedRoom.host || null,
          port: joinedRoom.port || null, ready: Boolean(joinedRoom.host && joinedRoom.port) }
      } });
    }
    if (action === 'leave') {
      const roomId = typeof body.roomId === 'string' ? body.roomId : '';
      if (!/^[a-f0-9]{16}$/i.test(roomId)) return sendJson(res, 400, { code: 0, message: 'invalid_room_id' });
      const result = Number(await redisCommand('EVAL', LEAVE_ROOM_SCRIPT, 2, 'bmg:room:' + roomId, indexKey, session.sub, now, Date.now()));
      if (result === -2) return sendJson(res, 404, { code: 0, message: 'room_not_found_or_expired' });
      return sendJson(res, 200, { code: 1, data: { roomId: roomId, removed: result === 1 || result === 3, closed: result === 3 } });
    }
    return sendJson(res, 400, { code: 0, message: 'unknown_room_action' });
  } catch (error) { return handleServerError(res, error); }
};
