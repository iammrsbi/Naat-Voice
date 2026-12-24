# Naat Voice implementation scope

Implemented in source:
- Main Delay Pedal screen with E.Level, Feedback and Time controls
- Seven delay modes, Tap Tempo, lock and bypass
- Live phone microphone engine with stereo output, delay feedback, HOLD loop, reverb, five-band EQ, compressor, noise gate and master gain
- Speaker / Bluetooth communication output selector with runtime Bluetooth permission request
- Preset rack with 23 selectable setups
- Four visual theme choices
- File Echo import for Android-supported audio formats, playback, seek, loop, track volume and effect-processed stereo WAV export

Still required before calling the app finished:
- Successful clean Android build and APK artifact
- Runtime testing on a physical phone, especially mic feedback, audio latency, Bluetooth routing and audio quality
- Verification of processed WAV output on several MP3, M4A and WAV samples
