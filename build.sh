#!/usr/bin/env bash
# Build all development artifacts and run checks; device tests are opt-in.
set -Eeuo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")"

device_tests=false
for arg in "$@"; do
    case "$arg" in
        --device-tests) device_tests=true ;;
        -h|--help)
            printf 'Usage: ./build.sh [--device-tests]\n\nBuild both Xposed adapters, launcher, test APKs, bridge AAR and KernelSU ZIP.\nRuns native/JVM tests, lint and packaging checks.\n--device-tests installs with -r and runs launcher/hook tests without uninstalling HOME.\nUse ANDROID_SERIAL when multiple devices are connected.\n'
            exit 0 ;;
        *) printf 'Unknown argument: %s\nUse ./build.sh --help\n' "$arg" >&2; exit 2 ;;
    esac
done

stage=prerequisites
build_error() {
    local result=$?
    printf '\nBuild failed during %s (exit %s).\n' "$stage" "$result" >&2
    exit "$result"
}
trap build_error ERR
for tool in java cmake ctest python3 shellcheck sha256sum; do
    if ! command -v "$tool" >/dev/null 2>&1; then
        printf 'Missing required tool: %s\n' "$tool" >&2
        exit 1
    fi
done
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -f local.properties ]]; then
    local_sdk=$(python3 - <<'PY'
from pathlib import Path
import re
for line in reversed(Path('local.properties').read_text().splitlines()):
    match = re.match(r'\s*sdk\.dir\s*[=:]\s*(.*)', line)
    if match:
        print(re.sub(r'\\([\\: =])', r'\1', match[1]))
        break
PY
    )
    sdk="${local_sdk:-$sdk}"
fi
if [[ -z "$sdk" || ! -d "$sdk" ]]; then
    printf 'Set sdk.dir in local.properties or ANDROID_HOME to an installed Android SDK.\n' >&2
    exit 1
fi
export ANDROID_HOME="$sdk" ANDROID_SDK_ROOT="$sdk"
if "$device_tests"; then
    if [[ ! -x "$sdk/platform-tools/adb" ]]; then
        printf 'Missing SDK platform-tools/adb. Install platform-tools first.\n' >&2
        exit 1
    fi
    "$sdk/platform-tools/adb" get-state
fi

stage='script and installer checks'
printf '\n== %s ==\n' "$stage"
shellcheck build.sh
shellcheck -s sh packaging/kernelsu/*.sh
python3 -m unittest discover -s tools/tests -v

stage='native build and tests'
printf '\n== %s ==\n' "$stage"
cmake -S native -B out/native -DCMAKE_BUILD_TYPE=Debug
cmake --build out/native --parallel
ctest --test-dir out/native --output-on-failure

stage='Android APKs, AAR, JVM tests and lint'
printf '\n== %s ==\n' "$stage"
tasks=(
    :launcher:assembleDebug :launcher:assembleDebugAndroidTest
    :systemui-hook:assembleLegacyDebug :systemui-hook:assembleModernDebug
    :systemui-hook:assembleLegacyDebugAndroidTest
    :bridge-api:assembleDebug
    :quickstep-provider:assembleDebug :quickstep-provider:assembleDebugAndroidTest
    :quickstep-overlay:assembleDebug
    :launcher:testDebugUnitTest :bridge-api:testDebugUnitTest
    :systemui-hook:testLegacyDebugUnitTest :systemui-hook:testModernDebugUnitTest
    :launcher:lintDebug :bridge-api:lintDebug
    :systemui-hook:lintLegacyDebug :systemui-hook:lintModernDebug
    :quickstep-provider:lintDebug :quickstep-overlay:lintDebug
)
./gradlew "${tasks[@]}" --console=plain

if "$device_tests"; then
    stage='Android device tests (preserve installed HOME and workspace)'
    printf '\n== %s ==\n' "$stage"
    python3 tools/run_device_tests.py --adb "$sdk/platform-tools/adb"
fi

stage='KernelSU packaging and artifact verification'
printf '\n== %s ==\n' "$stage"
python3 tools/package_module.py
python3 tools/verify_artifacts.py
(cd dist && sha256sum --check SHA256SUMS)
printf '\nBuild complete: %s/dist/\n' "$PWD"
