#!/bin/sh
# Builds gtcrn.c with the host compiler and checks it against the official PyTorch streaming model.
# Needs git, python3 with venv, gcc; the NDK build check runs when the NDK is found.
# GTCRN_WORK sets the scratch directory (clone, venv, signals); it is never inside the repository.
set -eu

here=$(cd "$(dirname "$0")" && pwd)
src=$(cd "$here/../../../carlink-core/src/main/cpp/gtcrn" && pwd)
work=${GTCRN_WORK:-$HOME/voice-work/gtcrn}
commit=502ebfab64da7c4a9af78dcb9c6ceef1ebb01c73
ndk=${ANDROID_NDK_HOME:-/root/android-sdk/ndk/28.2.13676358}
flags="-std=c99 -Wall -Wextra -Werror"

mkdir -p "$work/out"
[ -d "$work/gtcrn" ] || git clone -q https://github.com/Xiaobin-Rong/gtcrn "$work/gtcrn"
git -C "$work/gtcrn" checkout -q "$commit"
if [ ! -x "$work/venv/bin/python" ]; then
    python3 -m venv "$work/venv"
    "$work/venv/bin/pip" install -q torch --index-url https://download.pytorch.org/whl/cpu
    "$work/venv/bin/pip" install -q numpy einops
fi
py="$work/venv/bin/python"
export PYTHONDONTWRITEBYTECODE=1

"$py" "$here/export.py" "$work/gtcrn" "$work/out/gtcrn_weights.h"
cmp "$work/out/gtcrn_weights.h" "$src/gtcrn_weights.h" && echo "committed weights: match the export"
"$py" "$here/reference.py" run "$work/gtcrn" "$work/out"

gcc $flags -O2 -I"$src" "$src/gtcrn.c" "$here/test_gtcrn.c" -lm -o "$work/out/test_gtcrn"
"$work/out/test_gtcrn" "$work/out/input.f32" "$work/out/c.f32"
"$py" "$here/reference.py" compare "$work/out"

bin="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
if [ -d "$bin" ]; then
    for target in armv7a-linux-androideabi24 aarch64-linux-android24 i686-linux-android24 x86_64-linux-android24; do
        "$bin/$target-clang" $flags -O2 -c "$src/gtcrn.c" -o "$work/out/$target.o"
        echo "NDK $target: ok"
    done
fi
