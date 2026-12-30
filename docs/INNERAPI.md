# InnerAPI compatibility layer

The route at `api/charmingtown/api/v1/inner/[...path].js` exposes the URL shape used by `engine-main/server/src/Network/ManorRequest.cpp` through the rewrite in `vercel.json`.

## Read-only routes implemented

- `GET /charmingtown/api/v1/inner/user/money/:userId`
- `GET /charmingtown/api/v1/inner/manor/level/config`
- `GET /charmingtown/api/v1/inner/manor/charm`
- `GET /charmingtown/api/v1/inner/manor/cost/:userId`
- `GET /charmingtown/api/v1/inner/manor/find/:userId`
- `GET /charmingtown/api/v1/inner/manor/receive/:userId`
- `GET /charmingtown/api/v1/inner/manor/sale/:userId`
- `GET /charmingtown/api/v1/inner/furniture/:manorId`
- `GET /charmingtown/api/v1/inner/house/:manorId`

Responses use the `{ code: 1, data: ... }` envelope consumed by `ManorRequest::parseResponse`.

## Explicit limitations

This is a compatibility scaffold, not the complete original backend. It returns safe empty/default values for read-only manor data. Mutations such as purchases, trades, saving furniture/blocks/crops/inventory, and social actions return HTTP 501 and `code: 0` until durable storage and exact payload/response contracts are implemented. It must not be described as a complete InnerAPI or as proof that the prebuilt client-native InnerAPI has been mapped.
