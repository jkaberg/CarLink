# Appended to the pinned webrtc-audio-processing tree as cl_apm/meson.build by
# build-webrtc-apm.sh, so the wrapper gets the same defines as the library.
version_script = meson.current_source_dir() / 'exports.map'

link_args = [
  '-Wl,--version-script=' + version_script,
  '-Wl,--exclude-libs,ALL',
  '-Wl,--no-undefined',
  '-Wl,--gc-sections',
  '-static-libstdc++',
]
if host_system == 'android'
  link_args += ['-Wl,-z,max-page-size=16384', '-Wl,-z,common-page-size=16384']
else
  link_args += ['-static-libgcc']
endif

shared_library('carlink_apm', 'carlink_apm.cc',
  link_with: libwebrtc_audio_processing,
  dependencies: common_deps,
  include_directories: [webrtc_inc],
  cpp_args: common_cxxflags + apm_flags,
  link_args: link_args,
  link_depends: 'exports.map',
  gnu_symbol_visibility: 'hidden',
)
