// EventManagerStaticDef.cpp — Android/server fallback definition for debug
// event-subscription tracking. EventManager is intentionally not declared in
// Release builds, where TRACK_EVENT_SUBSCRIPTION is disabled.
#include "Core.h"
#include "Util/Event.h"

#ifdef TRACK_EVENT_SUBSCRIPTION
namespace BLOCKMAN { namespace EVENT {
vector<EventManager::EventInfo>::type EventManager::eventInfos;
}}
#endif
