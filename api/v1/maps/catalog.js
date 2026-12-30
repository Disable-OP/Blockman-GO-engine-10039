'use strict';
const { sendJson, requireMethod } = require('../../../lib/server/http');
const MAPS = [
  ['g1046', 'BedWars lobby', 'BMG_MAP_URL_G1046'],
  ['g1061', 'BedWars single', 'BMG_MAP_URL_G1061'],
  ['g1062', 'BedWars two-player', 'BMG_MAP_URL_G1062'],
  ['g1063', 'BedWars 4v4v4v4', 'BMG_MAP_URL_G1063'],
  ['g1065', 'BedWars 10v10', 'BMG_MAP_URL_G1065'],
  ['g1048', 'SkyBlock island', 'BMG_MAP_URL_G1048'],
  ['g1049', 'SkyBlock mining area', 'BMG_MAP_URL_G1049'],
  ['g1014', 'Jail Break', 'BMG_MAP_URL_G1014']
];
function publicArchiveUrl(value) {
  if (typeof value !== 'string' || value.length > 2048) return null;
  try {
    const parsed = new URL(value);
    if ((parsed.protocol !== 'https:' && parsed.protocol !== 'http:') || !parsed.hostname ||
        parsed.username || parsed.password || !parsed.pathname.toLowerCase().endsWith('.zip')) return null;
    return parsed.toString();
  } catch (error) { return null; }
}
module.exports = function handler(req, res) {
  if (!requireMethod(req, res, ['GET'])) return;
  const maps = MAPS.map(function (entry) {
    const url = publicArchiveUrl(process.env[entry[2]]);
    return { id: entry[0], name: entry[1], url: url, configured: Boolean(url),
      archiveType: 'blockman-native-map-zip', requiredChecksum: 'checksums.md5' };
  });
  return sendJson(res, 200, { code: 1, data: { maps: maps,
    message: 'Only configured native map archives are listed. Imported minigame script/resource ZIPs are not automatically compatible with the native map loader.' } });
};
