# Standalone account, GCubes, map catalog, and lobby APIs

These endpoints provide the first persistent-service layer for the Android standalone client. They fail closed rather than pretending to save data when storage or secrets have not been configured.

## Required Vercel environment variables

Set these in the Vercel project's Production and Preview environments, then redeploy:

- \`UPSTASH_REDIS_REST_URL\` — HTTPS REST URL for an Upstash Redis database.
- \`UPSTASH_REDIS_REST_TOKEN\` — write-enabled token for that database.
- \`BMG_AUTH_SECRET\` — a random secret with at least 32 bytes.
- \`BMG_ECONOMY_SERVICE_SECRET\` — a separate random secret with at least 32 bytes, used only by trusted server-side reward callers.

Optional settings:

- \`BMG_INITIAL_GCUBES\` — initial account wallet amount (integer from 0 to 1,000,000; default 100).
- \`BMG_RAKNET_HOST\` and \`BMG_RAKNET_PORT\` — public address and UDP port of a native RakNet server. Do not set these to the phone's loopback address.
- \`BMG_MAP_URL_G1046\`, \`BMG_MAP_URL_G1061\`, \`BMG_MAP_URL_G1062\`, \`BMG_MAP_URL_G1063\`, \`BMG_MAP_URL_G1065\`, \`BMG_MAP_URL_G1048\`, \`BMG_MAP_URL_G1049\`, \`BMG_MAP_URL_G1014\` — optional public map archive URLs. Each must end in \`.zip\` before query parameters and the archive must contain the engine's expected files, including \`checksums.md5\`.

Never put an Upstash token, auth signing secret, or economy service secret into the APK, client-side JavaScript, or public map catalog.

## Endpoints

- \`POST /api/v1/accounts/register\` — validates a username/password, stores a scrypt password hash and random salt, creates a signed seven-day bearer token, and initializes a persistent GCubes wallet.
- \`POST /api/v1/accounts/login\` — verifies credentials and returns a bearer token.
- \`GET /api/v1/accounts/profile\` — authenticated public profile and current wallet amount.
- \`GET /api/v1/economy/balance\` — authenticated wallet balance.
- \`GET /api/v1/economy/transactions\` — last 25 ledger entries.
- \`POST /api/v1/economy/spend\` — atomic, idempotent wallet debit; use only after a real purchase flow and server-side purchase validation exist.
- \`POST /api/v1/economy/award\` — trusted server-to-server credit endpoint. Requires \`Authorization: Bearer <BMG_ECONOMY_SERVICE_SECRET>\`. Never call this endpoint directly from the APK.
- \`GET /api/v1/maps/catalog\` — lists map IDs and only those map URLs configured in Vercel.
- \`GET /api/v1/multiplayer/rooms\` — lists persistent lobby room metadata.
- \`POST /api/v1/multiplayer/rooms\` with \`action=create|join|leave\` — manages lobby records and membership.

## Important native-game boundary

These APIs provide persistent account and wallet operations when configured with Redis. That is not equivalent to a complete in-game economy or multiplayer server. The native Android client speaks RakNet over UDP on port 19130; these Vercel endpoints manage HTTP control-plane data and do not accept that native UDP protocol. Set \`BMG_RAKNET_HOST\` and \`BMG_RAKNET_PORT\` only when a real, reachable native game server is deployed. The room endpoint deliberately reports when the native transport is not configured.

The native client map downloader expects a Blockman-native ZIP, extracts the archive, and checks \`checksums.md5\`. It is not safe to treat the imported \`minigames-pack.zip\` (scripts/resources) as a native world-map archive. The current Android in-process server generates and persists its own Anvil chunks; downloading a client map ZIP alone does not make the server load the map's blocks or make every map's minigame rules operational. Map URL selection is being connected separately, and world/chunk-format compatibility still needs validation with real archives.

## Android client base URL

Compile the Android app with the public Vercel deployment URL through Gradle as \`-PstandaloneApiBaseUrl=https://YOUR-PROJECT.vercel.app\`. The client must use HTTPS. The default is intentionally blank so a build cannot silently send credentials to an invented host. When blank, the app continues to use its device-local SQLite account store; those accounts are not synced with the online API.

## Abuse and deployment hardening

Use Vercel Firewall/rate limiting in addition to the API's per-IP registration/login counters. Configure Redis backups/retention. The service reward endpoint must only be invoked by trusted gameplay code. Don't allow the client to choose its own award amount. Add moderation, account deletion, session revocation, and monitoring before making this public to players.
