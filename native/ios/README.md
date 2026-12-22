# AI engine and offline voice on iOS

The Kotlin code (`shared/src/iosMain`) only knows two small C headers, through cinterop:

- `native/pico_llama.h`: llama.cpp, the same bridge as Android and desktop
- `native/ios/pico_sherpa.h`: sherpa-onnx (Whisper and Piper voices)

Their sources are compiled by the Xcode project, which links the prebuilt libraries. `xcodegen generate` first runs
`fetch-frameworks.sh`, which downloads them into `native/ios/frameworks` (not committed).

The llama.cpp release has no iOS simulator library: the app builds for real devices only.
