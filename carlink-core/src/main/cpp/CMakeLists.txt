# CarLink Enhanced voice (docs/ENHANCED_VOICE.md): libcarlink_voice = JNI + pipeline + GTCRN, linked against the
# prebuilt WebRTC audio processing library (third_party/webrtc-apm, rebuilt by scripts/voice/build-webrtc-apm.sh).
cmake_minimum_required(VERSION 3.22.1)
project(carlink_voice C)

set(APM_DIR ${CMAKE_CURRENT_SOURCE_DIR}/third_party/webrtc-apm)
add_library(carlink_apm SHARED IMPORTED)
set_target_properties(carlink_apm PROPERTIES IMPORTED_LOCATION ${APM_DIR}/${ANDROID_ABI}/libcarlink_apm.so)

add_library(carlink_voice SHARED voice_jni.c voice_pipeline.c gtcrn/gtcrn.c)
target_include_directories(carlink_voice PRIVATE ${APM_DIR}/include gtcrn)
target_compile_options(carlink_voice PRIVATE -std=c99 -O2 -Wall -Wextra)
target_link_options(carlink_voice PRIVATE -Wl,-z,max-page-size=16384)
target_link_libraries(carlink_voice carlink_apm log m)
