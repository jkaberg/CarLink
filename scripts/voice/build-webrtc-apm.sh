#!/usr/bin/env bash
# Builds libcarlink_apm.so (WebRTC AudioProcessing behind the C API in apm/carlink_apm.h)
# for the four Android ABIs plus a linux-x86_64 host build, runs the smoke test on the host
# build and copies the results into carlink-core.
#
# Needs: Linux, git, g++, python3 with venv, the Android NDK, network access.
# Environment: ANDROID_NDK_HOME, APM_SCRATCH (sources and build trees), JOBS.
set -euo pipefail

WEBRTC_APM_URL=https://gitlab.freedesktop.org/pulseaudio/webrtc-audio-processing.git
WEBRTC_APM_TAG=v2.1
WEBRTC_APM_COMMIT=846fe90a289f58b7c9303a635142aa2c7caa93e5
# Abseil 20240722.0 comes from that tree's meson wrap, which pins it by sha256.
MESON_VERSION=1.6.1
NINJA_VERSION=1.11.1.3
API=24

HERE=$(cd "$(dirname "$0")" && pwd)
REPO=$(cd "$HERE/../.." && pwd)
NDK=${ANDROID_NDK_HOME:-$HOME/android-sdk/ndk/28.2.13676358}
SCRATCH=${APM_SCRATCH:-$HOME/voice-work/apm}
JOBS=${JOBS:-3}
OUT=$REPO/carlink-core/src/main/cpp/third_party/webrtc-apm
TOOLS=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin
SRC=$SCRATCH/src

[ -x "$TOOLS/llvm-strip" ] || { echo "no NDK at $NDK" >&2; exit 1; }
mkdir -p "$SCRATCH"
rm -rf "$SRC" "$SCRATCH/build" "$SCRATCH/host" "$SCRATCH/venv"

python3 -m venv "$SCRATCH/venv"
"$SCRATCH/venv/bin/pip" install -q "meson==$MESON_VERSION" "ninja==$NINJA_VERSION"
export PATH="$SCRATCH/venv/bin:$PATH"

git -c advice.detachedHead=false clone -q --depth 1 -b "$WEBRTC_APM_TAG" "$WEBRTC_APM_URL" "$SRC"
[ "$(git -C "$SRC" rev-parse HEAD)" = "$WEBRTC_APM_COMMIT" ] ||
    { echo "$WEBRTC_APM_TAG moved, expected $WEBRTC_APM_COMMIT" >&2; exit 1; }
mkdir "$SRC/cl_apm"
cp "$HERE"/apm/{carlink_apm.cc,carlink_apm.h,exports.map,meson.build} "$SRC/cl_apm/"
echo "subdir('cl_apm')" >>"$SRC/meson.build"

# build <name> <extra meson setup args...>
build() {
    local dir=$SCRATCH/build/$1
    shift
    meson setup "$dir" "$SRC" --wrap-mode=forcefallback --default-library=static \
        -Dbuildtype=plain -Doptimization=2 -Db_ndebug=true -Dcpp_std=c++17 \
        -Dcpp_eh=none -Dcpp_rtti=false \
        -Dc_args="-ffunction-sections -fdata-sections" \
        -Dcpp_args="-ffunction-sections -fdata-sections" \
        "$@" >"$SCRATCH/meson-setup.log" || { cat "$SCRATCH/meson-setup.log" >&2; exit 1; }
    ninja -C "$dir" -j "$JOBS" cl_apm/libcarlink_apm.so
}

# android <abi> <clang triple> <meson cpu_family> <meson cpu> <neon feature>
android() {
    local abi=$1 triple=$2 family=$3 cpu=$4 neon=$5
    local cross=$SCRATCH/build/$abi.cross
    mkdir -p "$SCRATCH/build"
    cat >"$cross" <<CROSS
[binaries]
c = '$TOOLS/${triple}${API}-clang'
cpp = '$TOOLS/${triple}${API}-clang++'
ar = '$TOOLS/llvm-ar'
strip = '$TOOLS/llvm-strip'

[host_machine]
system = 'android'
cpu_family = '$family'
cpu = '$cpu'
endian = 'little'
CROSS
    build "$abi" --cross-file "$cross" -Dneon="$neon" -Dgnustl=disabled
    mkdir -p "$OUT/$abi"
    "$TOOLS/llvm-strip" --strip-unneeded -o "$OUT/$abi/libcarlink_apm.so" \
        "$SCRATCH/build/$abi/cl_apm/libcarlink_apm.so"
}

# Host build first: it is the one that can be tested.
build host -Dneon=disabled
mkdir -p "$SCRATCH/host"
strip --strip-unneeded -o "$SCRATCH/host/libcarlink_apm.so" "$SCRATCH/build/host/cl_apm/libcarlink_apm.so"
cp "$HERE/apm/carlink_apm.h" "$SCRATCH/host/"
cc -O2 -Wall -Wextra -o "$SCRATCH/build/smoke_test" "$HERE/apm/smoke_test.c" \
    -I"$SCRATCH/host" -L"$SCRATCH/host" -lcarlink_apm -lm -Wl,-rpath,"$SCRATCH/host"
"$SCRATCH/build/smoke_test"

android arm64-v8a aarch64-linux-android aarch64 armv8 enabled
android armeabi-v7a armv7a-linux-androideabi arm armv7 enabled
android x86 i686-linux-android x86 i686 disabled
android x86_64 x86_64-linux-android x86_64 x86_64 disabled

mkdir -p "$OUT/include"
cp "$HERE/apm/carlink_apm.h" "$OUT/include/"

# Notices for everything linked into the library.
ABSL=$(echo "$SRC"/subprojects/abseil-cpp-*/)
{
    for f in "$SRC/webrtc/LICENSE" "$SRC/webrtc/PATENTS" "${ABSL}LICENSE" \
        "$SRC"/webrtc/third_party/{pffft,rnnoise}/{LICENSE,COPYING}; do
        [ -f "$f" ] || continue
        printf '===== %s =====\n\n' "${f#"$SRC"/}"
        cat "$f"
        printf '\n'
    done
} >"$OUT/LICENSE"

# Fail on anything that would break packaging: extra exports, libc++_shared, 4 KB pages.
for abi in arm64-v8a armeabi-v7a x86 x86_64; do
    so=$OUT/$abi/libcarlink_apm.so
    exports=$("$TOOLS/llvm-nm" -D --defined-only "$so" | awk '{print $3}')
    [ "$(echo "$exports" | grep -c '^cl_apm_')" = 6 ] && ! echo "$exports" | grep -qv '^cl_apm_' ||
        { echo "$abi: unexpected exports: $exports" >&2; exit 1; }
    needed=$("$TOOLS/llvm-readelf" -d "$so" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p' | tr '\n' ' ')
    for lib in $needed; do
        case $lib in libc.so | libm.so | libdl.so | liblog.so) ;;
        *) echo "$abi: unexpected dependency $lib" >&2; exit 1 ;;
        esac
    done
    align=$("$TOOLS/llvm-readelf" -lW "$so" | awk '$1 == "LOAD" {print $NF}' | sort -u | tr '\n' ' ')
    [ "$align" = "0x4000 " ] || { echo "$abi: LOAD alignment $align" >&2; exit 1; }
    echo "$abi: $(stat -c %s "$so") bytes, needs $needed, align $align"
done
