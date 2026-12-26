// C wrapper over webrtc::AudioProcessing. API and contract: carlink_apm.h.
#include <cmath>
#include <memory>
#include <new>
#include <optional>
#include <vector>

#include "api/audio/audio_processing.h"
#include "api/audio/echo_canceller3_config.h"
#include "api/audio/echo_control.h"
#include "api/make_ref_counted.h"
#include "api/scoped_refptr.h"
#include "modules/audio_processing/aec3/echo_canceller3.h"
#include "modules/audio_processing/residual_echo_detector.h"

#pragma GCC visibility push(default)
#include "carlink_apm.h"
#pragma GCC visibility pop

namespace {

// Matched filters in AEC3's delay estimator. Each one past the first adds 96 ms of
// search range on top of 128 ms: the default 5 reaches 512 ms, 8 reaches 800 ms.
// Android Auto feeds render with an unknown output delay, so leave headroom.
constexpr size_t kDelayFilters = 8;

class Aec3Factory : public webrtc::EchoControlFactory {
 public:
  std::unique_ptr<webrtc::EchoControl> Create(int sample_rate_hz,
                                              int num_render_channels,
                                              int num_capture_channels) override {
    webrtc::EchoCanceller3Config config;
    config.delay.num_filters = kDelayFilters;
    webrtc::EchoCanceller3Config::Validate(&config);
    return std::make_unique<webrtc::EchoCanceller3>(
        config, std::nullopt, sample_rate_hz, num_render_channels, num_capture_channels);
  }
};

}  // namespace

struct cl_apm {
  rtc::scoped_refptr<webrtc::AudioProcessing> apm;
  webrtc::StreamConfig stream;
  std::vector<int16_t> render_out;  // APM wants somewhere to write the far end back.
  // Refreshed on every capture frame: APM hands statistics over through a one-slot
  // queue that drops new values while full, so reading only on demand returns stale ones.
  webrtc::AudioProcessingStats stats;
  bool echo_canceller = false;
  bool render_seen = false;
};

extern "C" {

cl_apm *cl_apm_create(int sample_rate, const cl_apm_config *config) {
  using Apm = webrtc::AudioProcessing;
  if (!config) return nullptr;
  if (sample_rate != 8000 && sample_rate != 16000 && sample_rate != 24000 &&
      sample_rate != 32000 && sample_rate != 48000) {
    return nullptr;
  }
  if (config->noise_suppression < -1 || config->noise_suppression > 3) return nullptr;

  Apm::Config c;
  c.high_pass_filter.enabled = config->enable_high_pass != 0;
  c.echo_canceller.enabled = config->enable_echo_canceller != 0;
  c.echo_canceller.mobile_mode = false;
  c.echo_canceller.enforce_high_pass_filtering = c.high_pass_filter.enabled;
  if (config->noise_suppression >= 0) {
    using Ns = Apm::Config::NoiseSuppression;
    const Ns::Level levels[] = {Ns::kLow, Ns::kModerate, Ns::kHigh, Ns::kVeryHigh};
    c.noise_suppression.enabled = true;
    c.noise_suppression.level = levels[config->noise_suppression];
  }
  c.gain_controller1.enabled = false;
  c.gain_controller2.enabled = config->enable_agc2 != 0;
  c.gain_controller2.adaptive_digital.enabled = config->enable_agc2 != 0;
  c.gain_controller2.input_volume_controller.enabled = false;

  webrtc::AudioProcessingBuilder builder;
  builder.SetConfig(c);
  if (c.echo_canceller.enabled) {
    builder.SetEchoControlFactory(std::make_unique<Aec3Factory>());
    // Only source of residual_echo_likelihood.
    builder.SetEchoDetector(rtc::make_ref_counted<webrtc::ResidualEchoDetector>());
  }

  std::unique_ptr<cl_apm> self(new (std::nothrow) cl_apm);
  if (!self) return nullptr;
  self->apm = builder.Create();
  if (!self->apm) return nullptr;
  self->stream = webrtc::StreamConfig(sample_rate, 1);
  self->render_out.resize(sample_rate / 100);
  self->echo_canceller = c.echo_canceller.enabled;
  return self.release();
}

int cl_apm_frame_samples(const cl_apm *apm) {
  return apm ? static_cast<int>(apm->stream.num_frames()) : 0;
}

int cl_apm_process_render(cl_apm *apm, const int16_t *frame) {
  if (!apm || !frame) return -1;
  apm->render_seen = true;
  return apm->apm->ProcessReverseStream(frame, apm->stream, apm->stream, apm->render_out.data());
}

int cl_apm_process_capture(cl_apm *apm, int16_t *frame, int stream_delay_ms) {
  if (!apm || !frame) return -1;
  if (stream_delay_ms >= 0) {
    // Out-of-range values are clamped and only reported as a warning.
    apm->apm->set_stream_delay_ms(stream_delay_ms);
  }
  const int error = apm->apm->ProcessStream(frame, apm->stream, apm->stream, frame);
  if (error == webrtc::AudioProcessing::kNoError) apm->stats = apm->apm->GetStatistics();
  return error;
}

int cl_apm_get_stats(cl_apm *apm, cl_apm_stats *out) {
  if (!apm || !out) return -1;
  const webrtc::AudioProcessingStats &stats = apm->stats;
  const bool echo = apm->echo_canceller && apm->render_seen;
  out->echo_return_loss_enhancement_db =
      echo && stats.echo_return_loss_enhancement
          ? static_cast<float>(*stats.echo_return_loss_enhancement)
          : NAN;
  // AEC3 reports 0 while it has no estimate.
  out->delay_ms = echo && stats.delay_ms && *stats.delay_ms > 0 ? *stats.delay_ms : -1;
  out->residual_echo_likelihood =
      echo && stats.residual_echo_likelihood
          ? static_cast<float>(*stats.residual_echo_likelihood)
          : NAN;
  return 0;
}

void cl_apm_destroy(cl_apm *apm) { delete apm; }

}  // extern "C"
