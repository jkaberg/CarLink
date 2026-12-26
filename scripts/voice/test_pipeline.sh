#!/usr/bin/env bash
# Host test of Enhanced voice's pipeline (docs/ENHANCED_VOICE.md): builds voice_pipeline.c + GTCRN against the
# host libcarlink_apm from scripts/voice/build-webrtc-apm.sh and runs scripts/voice/test_pipeline.c.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
cpp=$(cd "$here/../../carlink-core/src/main/cpp" && pwd)
host=${APM_HOST_DIR:-$HOME/voice-work/apm/host}
out=${VOICE_TEST_OUT:-$HOME/voice-work/pipeline-test}
mkdir -p "$out"
[ -f "$host/libcarlink_apm.so" ] || { echo "no host libcarlink_apm.so in $host: run build-webrtc-apm.sh first" >&2; exit 2; }
inc=$host
[ -f "$host/carlink_apm.h" ] || inc=$cpp/third_party/webrtc-apm/include
gcc -std=c99 -D_POSIX_C_SOURCE=200809L -O2 -Wall -Wextra -Werror \
    -I"$cpp" -I"$cpp/gtcrn" -I"$inc" \
    "$here/test_pipeline.c" "$cpp/voice_pipeline.c" "$cpp/gtcrn/gtcrn.c" \
    -L"$host" -lcarlink_apm -Wl,-rpath,"$host" -lm -lpthread -o "$out/test_pipeline"
"$out/test_pipeline"
