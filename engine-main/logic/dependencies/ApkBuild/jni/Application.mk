# Default Android native ABI: 64-bit ARM (modern Android phones).
APP_MODULES := raknet
APP_ABI := arm64-v8a
APP_PLATFORM := android-15
APP_STL := gnustl_static
APP_CPPFLAGS := -std=c++11 -pthread -fexceptions -frtti
ifeq ($(NDK_DEBUG), 1)
APP_OPTIM := debug
else
APP_OPTIM := release
endif
