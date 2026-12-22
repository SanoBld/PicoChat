#!/usr/bin/env bash
# Downloads the prebuilt libraries of the iOS app into native/ios/frameworks (called by XcodeGen, see iosApp/project.yml):
#   llama.xcframework        AI engine, version in native/llama-version.txt
#   sherpa-onnx.xcframework  offline voice, version in gradle/libs.versions.toml, with onnxruntime.xcframework
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
root="$here/../.."
llama="$(tr -d '[:space:]' < "$root/native/llama-version.txt")"
sherpa="$(sed -n 's/^sherpa = "\(.*\)"/\1/p' "$root/gradle/libs.versions.toml")"
out="$here/frameworks"
stamp="llama $llama, sherpa-onnx $sherpa"
if [ -f "$out/.version" ] && [ "$(cat "$out/.version")" = "$stamp" ]; then exit 0; fi

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
rm -rf "$out"
mkdir -p "$out"

get() { curl -fL --retry 4 --retry-delay 3 -sS -o "$2" "$1"; }
get "https://github.com/ggml-org/llama.cpp/releases/download/$llama/llama-$llama-xcframework.zip" "$work/llama.zip"
get "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpa/sherpa-onnx-v$sherpa-ios.tar.bz2" "$work/sherpa.tar.bz2"
unzip -q "$work/llama.zip" -d "$work"
tar -xjf "$work/sherpa.tar.bz2" -C "$work"
mv "$work/build-apple/llama.xcframework" "$out/"
mv "$work/build-ios/sherpa-onnx.xcframework" "$out/"
mv "$work"/build-ios/ios-onnxruntime/[0-9]*/onnxruntime.xcframework "$out/"
echo "$stamp" > "$out/.version"
echo "Ready: $stamp"
