#!/usr/bin/env python3
"""Create a deterministic KernelSU installer without touching tracked APKs."""
from pathlib import Path
import hashlib
import json
import shutil
import zipfile

ROOT = Path(__file__).resolve().parents[1]
DIST = ROOT / "dist"
APKS = {
    "launcher.apk": ROOT / "launcher/build/outputs/apk/debug/launcher-debug.apk",
    "systemui-hook.apk": ROOT / "systemui-hook/build/outputs/apk/legacy/debug/systemui-hook-legacy-debug.apk",
}
MODERN_APK = ROOT / "systemui-hook/build/outputs/apk/modern/debug/systemui-hook-modern-debug.apk"
OTHER_ARTIFACTS = {
    "systemui-hook-modern.apk": MODERN_APK,
    "launcher-androidTest.apk": ROOT / "launcher/build/outputs/apk/androidTest/debug/launcher-debug-androidTest.apk",
    "systemui-hook-androidTest.apk": ROOT / "systemui-hook/build/outputs/apk/androidTest/legacy/debug/systemui-hook-legacy-debug-androidTest.apk",
    "bridge-api.aar": ROOT / "bridge-api/build/outputs/aar/bridge-api-debug.aar",
    "quickstep-provider.apk": ROOT / "quickstep-provider/build/outputs/apk/debug/quickstep-provider-debug.apk",
    "quickstep-config.apk": ROOT / "quickstep-overlay/build/outputs/apk/debug/quickstep-overlay-debug.apk",
    "quickstep-provider-androidTest.apk": ROOT / "quickstep-provider/build/outputs/apk/androidTest/debug/quickstep-provider-debug-androidTest.apk",
}


def main():
    artifacts = APKS | OTHER_ARTIFACTS
    for artifact in artifacts.values():
        if not artifact.is_file():
            raise SystemExit(f"Build the debug artifact first: {artifact.relative_to(ROOT)}")
    DIST.mkdir(exist_ok=True)
    files = {p.name: p.read_bytes() for p in sorted((ROOT / "packaging/kernelsu").iterdir()) if p.is_file()}
    files.update({f"apks/{name}": path.read_bytes() for name, path in APKS.items()})
    files["system/product/app/IoncherQuickstep/IoncherQuickstep.apk"] = OTHER_ARTIFACTS["quickstep-provider.apk"].read_bytes()
    files["system/product/overlay/IoncherQuickstepConfig.apk"] = OTHER_ARTIFACTS["quickstep-config.apk"].read_bytes()
    files["checksums.json"] = json.dumps({name: hashlib.sha256(data).hexdigest()
        for name, data in sorted(files.items())}, indent=2).encode()
    properties = dict(line.split("=", 1) for line in
        (ROOT / "packaging/kernelsu/module.prop").read_text().splitlines()
        if line and not line.startswith("#"))
    output = DIST / f"Ioncher-{properties['version']}-kernelsu.zip"
    with zipfile.ZipFile(output, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for name, data in sorted(files.items()):
            info = zipfile.ZipInfo(name, (2026, 12, 2, 0, 0, 0))
            mode = 0o755 if name.endswith(".sh") else 0o644
            info.external_attr = (0o100000 | mode) << 16
            info.compress_type = zipfile.ZIP_DEFLATED
            archive.writestr(info, data)
    for name, source in artifacts.items():
        shutil.copy2(source, DIST / name)
    checksums = [f"{hashlib.sha256(p.read_bytes()).hexdigest()}  {p.name}"
                 for p in sorted([output, *(DIST / name for name in artifacts)])]
    (DIST / "SHA256SUMS").write_text("\n".join(checksums) + "\n")
    print(f"Built {output.relative_to(ROOT)} ({output.stat().st_size:,} bytes)")


if __name__ == "__main__":
    main()
