package com.andrerinas.openheadunit.aap

import com.andrerinas.openheadunit.HostIntegration
import com.andrerinas.openheadunit.aap.protocol.Channel

/**
 * CarLink: what the performance experiments (docs/perf/LEDGER.md) change in the service discovery
 * answer and in how audio is decoded. Pure functions of the experiment set, so they are tested
 * without a device; [mediaAac] is the one piece of session state, set when the answer is built.
 */
internal object SessionExperiments {
    /**
     * Experiment `aa-aac-media-audio`: media audio (the music stream only) is offered as AAC-LC
     * 48 kHz stereo instead of PCM, on wireless only. BYD's receiver does this; it cuts the audio
     * the Wi-Fi link carries from about 1.5 Mbit/s to about 0.1. A driver who already chose AAC for
     * every stream (the user setting) keeps that.
     */
    fun mediaAacWanted(experiments: Set<String>, wireless: Boolean, userAac: Boolean): Boolean =
        wireless && !userAac && HostIntegration.EXPERIMENT_AAC_MEDIA_AUDIO in experiments

    /**
     * Experiment `aa-video-config-byd`: the video configuration also carries `real_density` and
     * `decoder_additional_depth = 1`, as BYD's receiver sends them.
     */
    fun videoConfigExtras(experiments: Set<String>): Boolean = HostIntegration.EXPERIMENT_VIDEO_CONFIG_BYD in experiments

    /** Set while a session offers AAC media audio; read by the audio decoder start. */
    @Volatile var mediaAac: Boolean = false

    /** Whether [channel]'s decoder expects AAC: the user setting for every stream, or the experiment for media. */
    fun isAac(channel: Int, userAac: Boolean): Boolean = userAac || (channel == Channel.ID_AUD && mediaAac)
}
