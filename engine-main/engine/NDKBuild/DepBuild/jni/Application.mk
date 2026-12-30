# Default Android native ABI: 64-bit ARM (modern Android phones).
APP_MODULES := libFreeImage libFreeType libzlib libLua

#APP_ABI := armeabi
APP_ABI := arm64-v8a
# Other ABIs can be selected explicitly by the build workflow.

APP_PLATFORM := android-15
APP_STL := gnustl_static
APP_CPPFLAGS := -std=c++11 -frtti -fexceptions
ifeq ($(NDK_DEBUG), 1)
APP_OPTIM := debug
else
APP_OPTIM := release
endif
