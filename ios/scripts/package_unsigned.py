#!/usr/bin/env python3
"""Package an SDK-built device app for subsequent signing; never claims installation readiness."""
import plistlib
import subprocess
import zipfile
from pathlib import Path

root = Path(__file__).resolve().parents[2]
app = root / "ios/.build/Device/BangzhuTV.app"
output = root / "ios/.build/BangzhuTV-unsigned.ipa"
if not app.is_dir() or app.is_symlink():
    raise SystemExit("Build the device app first: bash ios/scripts/build.sh device-unsigned")
with (app / "Info.plist").open("rb") as file:
    info = plistlib.load(file)
if info.get("DTPlatformName") != "iphoneos":
    raise SystemExit("Refusing to package a non-device build")
architectures = subprocess.check_output(
    ["xcrun", "lipo", "-archs", str(app / info["CFBundleExecutable"])], text=True
).strip()
if architectures != "arm64":
    raise SystemExit("Expected arm64 device executable, got " + architectures)
with zipfile.ZipFile(output, "w", zipfile.ZIP_DEFLATED) as archive:
    for file in sorted(app.rglob("*")):
        archive.write(file, "Payload/BangzhuTV.app/" + file.relative_to(app).as_posix())
with zipfile.ZipFile(output) as archive:
    if archive.testzip() is not None:
        raise SystemExit("IPA ZIP integrity check failed")
print(str(output))
print("UNSIGNED: requires Apple signing and provisioning before installation on iPhone.")
