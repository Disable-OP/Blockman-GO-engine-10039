-- GameMain
-- Local standalone profile: no external DB/Redis services required.
JailBreakLocalMode = true
package.path = package.path ..';..\\?.lua'

require "Match"
require "base.BaseMain"
require "task.GameTimeTask"
require "config.GameConfig"
require "listener.GameListener"
require "listener.PlayerListener"
require "listener.BlockListener"
require "listener.ChestListener"
require "listener.RankListener"
require "listener.LogicListener"

ScriptMain = {}

function ScriptMain.init()
    HostApi.log("ScriptMain.init")
    GameListener:init()
    PlayerListener:init()
    ChestListener:init()
    BlockListener:init()
    RankListener:init()
    LogicListener:init()
    BaseMain:setGameType(GameMatch.gameType)
    HostApi.setAttackCoefficientX(0.03)
end

ScriptMain:init()