#!/bin/bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
OUT="$ROOT/ios/.build/tests"
mkdir -p "$OUT"
SDK="$(xcrun --sdk macosx --show-sdk-path)"
xcrun swiftc -parse-as-library \
  -import-objc-header "$ROOT/ios/BangzhuTV/Bridge.h" \
  -Xcc "-I$SDK/usr/include/libxml2" -lxml2 \
  "$ROOT/ios/BangzhuTV/Models.swift" \
  "$ROOT/ios/BangzhuTV/HTMLParser.swift" \
  "$ROOT/ios/BangzhuTV/SiteClient.swift" \
  "$ROOT/ios/Tests/ParserTests.swift" -o "$OUT/parser-tests"
"$OUT/parser-tests" "$ROOT"
