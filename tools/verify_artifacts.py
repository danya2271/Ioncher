#!/usr/bin/env python3
"""Check built entry points, API metadata, signatures and KernelSU payloads."""
from pathlib import Path
import hashlib
import json
import os
import re
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parents[1]
DIST = ROOT / "dist"


def run(*args):
    return subprocess.check_output([str(arg) for arg in args], text=True, stderr=subprocess.STDOUT)


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def signer_digests(output):
    # Build-tools can label by number, SDK range (rotation), or signature scheme.
    # Source-stamp certificates are deliberately excluded.
    labels = r"(?:Signer (?:#\d+|\([^\r\n]+\))|V[1-4](?:\.\d+)? Signer(?: #\d+)?:)"
    return frozenset(digest.lower() for digest in re.findall(
        rf"^{labels} certificate SHA-256 digest: ([0-9a-fA-F]{{64}})\s*$",
        output, re.MULTILINE))


def inspect_apk(apk, tools, entry=None, modern=False):
    signature = run(tools / "apksigner", "verify", "--verbose", "--print-certs", apk)
    digests = signer_digests(signature)
    require(digests, f"Missing signing certificate: {apk}\n{signature}")
    run(tools / "zipalign", "-c", "-P", "16", "4", apk)
    badging = run(tools / "aapt2", "dump", "badging", apk)
    require(re.search(r"^(?:minSdkVersion|sdkVersion):'34'$", badging, re.MULTILINE),
            f"Unexpected minimum SDK: {apk}")
    manifest = run(tools / "aapt2", "dump", "xmltree", apk, "--file", "AndroidManifest.xml")
    with zipfile.ZipFile(apk) as archive:
        require(archive.testzip() is None, f"APK CRC failure: {apk}")
        names = set(archive.namelist())
        if entry is not None:
            marker = "META-INF/xposed/java_init.list" if modern else "assets/xposed_init"
            other = "assets/xposed_init" if modern else "META-INF/xposed/java_init.list"
            require(archive.read(marker).decode().strip() == entry, f"Wrong entry point: {apk}")
            require(other not in names, f"Mixed legacy/modern entry points: {apk}")
            dex = b"".join(archive.read(name) for name in names if re.fullmatch(r"classes\d*\.dex", name))
            require(b"Lcom/android/quickstep/inputconsumers/OtherActivityInputConsumer;" not in dex,
                    f"Quickstep test fixture leaked into production APK: {apk}")
            require(b"Ldev/ioncher/hook/QuickstepOwnershipTest;" not in dex,
                    f"Instrumentation test leaked into production APK: {apk}")
            require(entry.replace(".", "/").encode() in dex, f"Entry class absent from DEX: {apk}")
            for provider_class in ("StandaloneQuickstep", "StockInputLease", "ProviderInput", "OverviewProvider",
                                   "HistoryOverview", "TaskCatalogue", "QuickSwitchOrder", "ConfiguredQuickstep", "ConfiguredEndpoint"):
                require(f"Ldev/ioncher/hook/{provider_class};".encode() in dex,
                        f"Quickstep provider component absent: {provider_class} in {apk}")
            for abi in ("arm64-v8a", "x86_64"):
                library = f"lib/{abi}/libioncher.so"
                require(library in names, f"Native policy library absent: {library} in {apk}")
                require(b"Java_dev_ioncher_bridge_QuickstepHandoff_step" in archive.read(library),
                        f"Native handoff JNI symbol absent: {library} in {apk}")
                for method in ("beginNative", "updateNative"):
                    require(f"Java_dev_ioncher_bridge_NavigationGesture_{method}".encode() in archive.read(library),
                            f"Native navigation JNI symbol absent: {method} in {library} in {apk}")
                for method in ("nativeSpringStep", "nativeQuadraticFrame", "nativeOverlapFrame"):
                    require(f"Java_dev_ioncher_bridge_NativeMotion_{method}".encode() in archive.read(library),
                            f"Native window JNI symbol absent: {method} in {library} in {apk}")
            require(b"Lde/robv/android/xposed/XposedBridge;" not in dex or not modern,
                    f"Modern APK references legacy API: {apk}")
            require(b"Lio/github/libxposed/api/XposedModule;" not in dex or modern,
                    f"Legacy APK references modern API: {apk}")
            if modern:
                props = archive.read("META-INF/xposed/module.prop").decode()
                require("minApiVersion=101" in props, "Modern API requirement changed unexpectedly")
                require(archive.read("META-INF/xposed/scope.list").decode().split() ==
                        ["com.android.systemui", "com.android.launcher3"],
                        "Modern scope must contain only SystemUI and Quickstep")
                require('"xposedminversion"' not in manifest, "Modern APK has legacy metadata")
            else:
                require(re.search(r'"xposedminversion"[^\n]*\n\s+A: [^\n]*:value\([^\n]*?\)=(?:82|0x52)\s*$',
                                  manifest, re.MULTILINE),
                        "Legacy APK must declare Xposed API 82")
                require('"xposedmodule"' in manifest and '"xposedscope"' in manifest,
                        "Missing legacy module metadata/scope")
                resources = run(tools / "aapt2", "dump", "resources", apk)
                require("com.android.systemui" in resources, "Legacy SystemUI scope absent")
                require("com.android.launcher3" in resources, "Legacy Quickstep scope absent")
    return digests


def main():
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    require(sdk, "Set ANDROID_HOME to verify built APKs")
    candidates = sorted((Path(sdk) / "build-tools").glob("*"),
                        key=lambda path: [int(n) for n in re.findall(r"\d+", path.name)], reverse=True)
    tools = next((path for path in candidates if all((path / tool).is_file()
                 for tool in ("aapt2", "apksigner", "zipalign"))), None)
    require(tools is not None, "Android build-tools (aapt2, apksigner, zipalign) are required")
    launcher_cert = inspect_apk(DIST / "launcher.apk", tools)
    for name in ("quickstep-provider.apk", "quickstep-config.apk"):
        require(inspect_apk(DIST / name, tools) == launcher_cert, f"Signer differs from launcher: {name}")
    provider_manifest = run(tools / "aapt2", "dump", "xmltree", DIST / "quickstep-provider.apk", "--file", "AndroidManifest.xml")
    require("android.intent.action.QUICKSTEP_SERVICE" in provider_manifest and "STATUS_BAR_SERVICE" in provider_manifest,
            "Configured Quickstep service missing or unprotected")
    config_manifest = run(tools / "aapt2", "dump", "xmltree", DIST / "quickstep-config.apk", "--file", "AndroidManifest.xml")
    require("E: overlay" in config_manifest and '"android"' in config_manifest, "Framework Quickstep overlay absent")
    for name, entry, modern in (
        ("systemui-hook.apk", "dev.ioncher.hook.LegacyIoncherModule", False),
        ("systemui-hook-modern.apk", "dev.ioncher.hook.IoncherModule", True),
    ):
        require(inspect_apk(DIST / name, tools, entry, modern) == launcher_cert,
                f"Signer differs from launcher: {name}")
    properties = dict(line.split("=", 1) for line in
                      (ROOT / "packaging/kernelsu/module.prop").read_text().splitlines()
                      if line and not line.startswith("#"))
    bundle = DIST / f"Ioncher-{properties['version']}-kernelsu.zip"
    with zipfile.ZipFile(bundle) as archive:
        require(archive.testzip() is None, "KernelSU ZIP CRC failure")
        checksums = json.loads(archive.read("checksums.json"))
        require(set(checksums) == set(archive.namelist()) - {"checksums.json"}, "Incomplete ZIP checksums")
        for name, expected in checksums.items():
            require(hashlib.sha256(archive.read(name)).hexdigest() == expected, f"Payload hash mismatch: {name}")
            if name.endswith(".sh"):
                require((archive.getinfo(name).external_attr >> 16) & 0o111, f"Non-executable script: {name}")
        for name in ("launcher.apk", "systemui-hook.apk"):
            require(archive.read(f"apks/{name}") == (DIST / name).read_bytes(), f"Stale payload: {name}")
        for name, payload in (("quickstep-provider.apk", "system/product/app/IoncherQuickstep/IoncherQuickstep.apk"),
                              ("quickstep-config.apk", "system/product/overlay/IoncherQuickstepConfig.apk")):
            require(archive.read(payload) == (DIST / name).read_bytes(), f"Stale system payload: {name}")
        require("skip_mount" not in archive.namelist(), "System provider cannot be installed with skip_mount")
    print("Verified: legacy/API 82 and modern/API 101 entry points, min SDK 34, matching signers, zipalign and KernelSU payloads")


if __name__ == "__main__":
    main()
