#!/usr/bin/env bash
# Builds llama.xcframework (static, Metal on, iOS 16.4+) from the pinned submodule with
# llama.cpp's own script (design §5.3). Needs the full Xcode app. Output:
#   inference-llamacpp/third_party/llama.cpp/build-apple/llama.xcframework
set -euo pipefail
cd "$(dirname "$0")/../inference-llamacpp/third_party/llama.cpp"
git describe --tags --always
./build-xcframework.sh "$@"
ls -la build-apple/llama.xcframework
