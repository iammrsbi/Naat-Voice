# Naat Voice implementation scope

## Implemented in source
- Main Delay Pedal screen with three primary knobs raised/enlarged and the fourth MODE knob in a separate lower row.
- Removed the three progress meters above IN / LEVEL / OUT while retaining the labels.
- Delay modes, Tap Tempo, lock, bypass, HOLD loop, reverb, five-band EQ, compressor, noise gate and master gain.
- Ping-Pong stereo DSP routing and a visible Ping-Pong toggle in FX and File Echo.
- Live phone microphone processing with device-supported Android NoiseSuppressor and AcousticEchoCanceler.
- Foreground microphone service started before audio capture, with a persistent notification.
- Two output choices only: Mobile Speaker and BT CONNECT.
- Preset rack with 23 selectable setups and four visual themes.
- Hindi/English labels across the main pedal, live, FX, preset, file and navigation screens.
- File Echo import, playback, seek, loop, track volume, processed preview and effect-processed stereo WAV export.
- WAV export renders the final delay/reverb tail.
- Automatic push-triggered APK builds disabled; the APK workflow is manual-only.

## Validation boundary
- The latest confirmed successful compile was Build #91, before the source-only refinements listed above. Those refinements have not yet been compile-verified.
- Physical-device testing is still required to verify mic feedback/latency, 30-minute background continuity, real stereo ping-pong, noise suppression and Bluetooth output. Results depend partly on Android version, handset audio hardware and Bluetooth device.
- Noise reduction is device-supported and cannot guarantee removal of 100% of environmental noise without affecting voice quality.
