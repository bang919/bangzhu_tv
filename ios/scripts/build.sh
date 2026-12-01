#!/bin/bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
PROJECT="$ROOT/ios/BangzhuTV.xcodeproj"
OUT="$ROOT/ios/.build"
case "${1:-simulator}" in
  simulator)
    # Building the target directly also works on SDK-only Macs without a simulator runtime.
    xcodebuild -project "$PROJECT" -target BangzhuTV -configuration Debug \
      -sdk iphonesimulator CONFIGURATION_BUILD_DIR="$OUT/Simulator" \
      OBJROOT="$OUT/Objects" CODE_SIGNING_ALLOWED=NO build
    ;;
  device-unsigned)
    xcodebuild -project "$PROJECT" -target BangzhuTV -configuration Release \
      -sdk iphoneos CONFIGURATION_BUILD_DIR="$OUT/Device" \
      OBJROOT="$OUT/DeviceObjects" CODE_SIGNING_ALLOWED=NO build
    ;;
  archive-unsigned)
    xcodebuild -project "$PROJECT" -scheme BangzhuTV -configuration Release \
      -destination 'generic/platform=iOS' -archivePath "$OUT/BangzhuTV-unsigned.xcarchive" \
      -derivedDataPath "$OUT/DeviceDerivedData" CODE_SIGNING_ALLOWED=NO archive
    ;;
  package-unsigned)
    bash "$0" device-unsigned
    /usr/bin/python3 "$ROOT/ios/scripts/package_unsigned.py"
    ;;
  archive)
    xcodebuild -project "$PROJECT" -scheme BangzhuTV -configuration Release \
      -destination 'generic/platform=iOS' -archivePath "$OUT/BangzhuTV.xcarchive" \
      -derivedDataPath "$OUT/DeviceDerivedData" -allowProvisioningUpdates archive
    ;;
  export)
    if [ "$#" -ne 2 ] || [ ! -f "$2" ]; then
      echo 'Usage: bash ios/scripts/build.sh export /absolute/path/ExportOptions.plist' >&2
      exit 2
    fi
    xcodebuild -exportArchive -archivePath "$OUT/BangzhuTV.xcarchive" \
      -exportOptionsPlist "$2" -exportPath "$OUT/export" -allowProvisioningUpdates
    ;;
  *) echo 'Usage: build.sh simulator|device-unsigned|package-unsigned|archive-unsigned|archive|export options.plist' >&2; exit 2 ;;
esac
