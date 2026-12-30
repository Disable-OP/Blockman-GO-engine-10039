-- Shared local administration for the installed game servers.
require "base.task.LuaTimer"
GMHelper = GMHelper or {}
local inbox = "./gmhelper/command.txt"
local reply = "./gmhelper/reply.txt"

local function clean(value)
    return (tostring(value or ""):gsub("[%c]", " "))
end

local function respond(id, ok, text)
    -- Each request has its own reply, so refreshes cannot overwrite grants.
    local destination = "./gmhelper/reply-" .. id .. ".txt"
    local temporary = destination .. ".tmp"
    local f = io.open(temporary, "w")
    if not f then HostApi.log("[GMHelper] Cannot write reply " .. id); return end
    f:write(id, "\t", ok and "ok" or "error", "\n", text or "")
    f:close()
    local renamed, err = os.rename(temporary, destination)
    if not renamed then HostApi.log("[GMHelper] Reply failed: " .. clean(err)) end
end

local bots = {}

local function selectedPlayer(id)
    if not id or not id:match("^%d+$") then error("Invalid player ID") end
    local player = PlayerManager:getPlayerByUserId(id)
    if not player then error("Player not found") end
    return player
end

local function process()
    local f = io.open(inbox, "r")
    if not f then return end
    local line = f:read("*l") or ""
    f:close()
    os.remove(inbox)
    local id, action, value = line:match("^([%w%-]+)\t([%a]+)\t?(.*)$")
    if not id then return end
    local ok, result = pcall(function()
        if action == "status" then
            local rows = { "Players\t" .. tostring(PlayerManager:getPlayerCount()) }
            for _, player in ipairs(PlayerManager.Players) do
                table.insert(rows, clean(player.userId) .. "\t" .. clean(player:getDisplayName()))
            end
            return table.concat(rows, "\n")
        elseif action == "announce" then
            if #value < 1 or #value > 160 then error("Announcement must be 1-160 bytes") end
            HostApi.broadCastMsg(0, 0, 5, value)
            return "Announcement sent."
        elseif action == "rename" then
            local uid, name = value:match("^(%d+) (.+)$")
            if not uid or not name then error("Enter a player ID and display name") end
            name = name:gsub("^%s+", ""):gsub("%s+$", "")
            if #name < 1 or #name > 24 or name:find("[%c]") then
                error("Display name must be 1-24 characters without control characters")
            end
            local player = selectedPlayer(uid)
            player.name = name
            player:setShowName(player:buildShowName())
            return "Display name changed for player " .. uid .. "."        elseif action == "give" then
            local uid, item, count = value:match("^(%d+) (%d+) (%d+)$")
            local itemId, amount = tonumber(item), tonumber(count)
            if not itemId or itemId < 1 or itemId >= 10000 then error("Invalid item ID") end
            if not amount or amount < 1 or amount > 9999 then error("Amount must be 1-9999") end
            local itemDef = Item and Item.getItemById(itemId)
            if not itemDef then error("Unknown item ID for this game") end
            local player = selectedPlayer(uid)
            if not player.entityPlayerMP then error("Player is not in the world") end
            local limit = itemDef:getItemStackLimit()
            if not limit or limit < 1 then error("Invalid item stack limit") end
            local before = player:getItemNumById(itemId)
            local remaining = amount
            while remaining > 0 do
                local count = math.min(remaining, limit)
                local previous = player:getItemNumById(itemId)
                player:addItem(itemId, count, 0)
                local current = player:getItemNumById(itemId)
                local added = math.max(0, current - previous)
                if added == 0 then break end
                remaining = remaining - math.min(added, count)
            end
            local added = math.max(0, player:getItemNumById(itemId) - before)
            if added == 0 then error("No items added. Inventory may be full or this item is unsupported.") end
            return "Added " .. tostring(added) .. " of item " .. tostring(itemId) ..
                " (requested " .. tostring(amount) .. ")."

        elseif action == "bot" then
            local player = selectedPlayer(value)
            if #bots >= 8 then error("Bot limit reached; clear bots first") end
            local world = EngineWorld and EngineWorld:getWorld()
            if not world then error("World is not ready") end
            local pos = player:getPosition()
            local entityId = EngineWorld:addActorNpc(pos, player:getYaw(), "boy.actor", "GM Bot", "idle")
            if not entityId then error("This mode could not create an NPC") end
            table.insert(bots, entityId)
            return "Player-shaped NPC spawned near player."
        elseif action == "clearbots" then
            local world = EngineWorld and EngineWorld:getWorld()
            if not world then error("World is not ready") end
            for i = #bots, 1, -1 do
                world:removeEntity(bots[i])
                table.remove(bots, i)
            end
            return "GMHelper robots removed."
        elseif action == "kick" then
            if not value:match("^%d+$") then error("Invalid player ID") end
            local player = PlayerManager:getPlayerByUserId(value)
            if not player then error("Player not found") end
            HostApi.sendGameover(player.rakssid, IMessages:msgGameOver(), GameOverCode.GameOver)
            return "Player disconnected."
        end
        error("Unknown action")
    end)
    respond(id, ok, ok and result or clean(result))
end

-- Keep status rows intact while reporting errors safely.
local function tick()
    local ok, err = pcall(process)
    if not ok then HostApi.log("[GMHelper] " .. clean(err)) end
end
LuaTimer:scheduleTimer(tick, 1)
