// JNI for com.carlink.core.voice.VoiceNative (Enhanced voice).
#include <jni.h>
#include <stdint.h>

#include "voice_pipeline.h"

#define FN(name) Java_com_carlink_core_voice_VoiceNative_##name

JNIEXPORT jlong JNICALL FN(nativeCreate)(JNIEnv *env, jclass clazz, jint rate, jint mode, jint frameHint, jboolean neural) {
    (void) env;
    (void) clazz;
    return (jlong) (intptr_t) voice_pipeline_create(rate, mode, frameHint, neural ? 1 : 0);
}

JNIEXPORT jint JNICALL FN(nativeLatency)(JNIEnv *env, jclass clazz, jlong handle) {
    (void) env;
    (void) clazz;
    return voice_pipeline_latency_samples((voice_pipeline *) (intptr_t) handle);
}

/* pcm: PCM16 little-endian bytes (Android is little-endian on every ABI), processed in place. */
JNIEXPORT jboolean JNICALL FN(nativeProcess)(JNIEnv *env, jclass clazz, jlong handle, jbyteArray pcm, jint offset,
                                             jint length, jshortArray reference) {
    (void) clazz;
    voice_pipeline *p = (voice_pipeline *) (intptr_t) handle;
    if (p == NULL || pcm == NULL || offset < 0 || length < 2 || (offset & 1) != 0) return JNI_FALSE;
    if (offset + length > (*env)->GetArrayLength(env, pcm)) return JNI_FALSE;
    int count = length / 2;
    if (reference != NULL && (*env)->GetArrayLength(env, reference) < count) return JNI_FALSE;
    jbyte *bytes = (*env)->GetPrimitiveArrayCritical(env, pcm, NULL);
    if (bytes == NULL) return JNI_FALSE;
    jshort *ref = reference != NULL ? (*env)->GetPrimitiveArrayCritical(env, reference, NULL) : NULL;
    int result = -1;
    if (reference == NULL || ref != NULL) {
        result = voice_pipeline_process(p, (int16_t *) (bytes + offset), count, (const int16_t *) ref);
    }
    if (ref != NULL) (*env)->ReleasePrimitiveArrayCritical(env, reference, ref, JNI_ABORT);
    (*env)->ReleasePrimitiveArrayCritical(env, pcm, bytes, 0);
    return result == 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL FN(nativePushRender)(JNIEnv *env, jclass clazz, jlong handle, jbyteArray pcm, jint offset,
                                            jint length, jint channels) {
    (void) clazz;
    voice_pipeline *p = (voice_pipeline *) (intptr_t) handle;
    if (p == NULL || pcm == NULL || channels <= 0 || offset < 0 || (offset & 1) != 0) return;
    if (offset + length > (*env)->GetArrayLength(env, pcm)) return;
    int frames = length / (2 * channels);
    if (frames <= 0) return;
    jbyte *bytes = (*env)->GetPrimitiveArrayCritical(env, pcm, NULL);
    if (bytes == NULL) return;
    voice_pipeline_push_render(p, (const int16_t *) (bytes + offset), frames, channels);
    (*env)->ReleasePrimitiveArrayCritical(env, pcm, bytes, JNI_ABORT);
}

/* out: erle dB, delay ms, echo likelihood, captured, render missing, render dropped, underruns, neural, echo. */
JNIEXPORT void JNICALL FN(nativeStats)(JNIEnv *env, jclass clazz, jlong handle, jdoubleArray out) {
    (void) clazz;
    voice_pipeline *p = (voice_pipeline *) (intptr_t) handle;
    if (p == NULL || out == NULL || (*env)->GetArrayLength(env, out) < 9) return;
    voice_stats s;
    voice_pipeline_stats(p, &s);
    jdouble values[9] = {s.erle_db, s.delay_ms, s.echo_likelihood, (jdouble) s.captured, (jdouble) s.render_missing,
                         (jdouble) s.render_dropped, (jdouble) s.underruns, s.neural, s.echo};
    (*env)->SetDoubleArrayRegion(env, out, 0, 9, values);
}

JNIEXPORT void JNICALL FN(nativeDestroy)(JNIEnv *env, jclass clazz, jlong handle) {
    (void) env;
    (void) clazz;
    voice_pipeline_destroy((voice_pipeline *) (intptr_t) handle);
}
