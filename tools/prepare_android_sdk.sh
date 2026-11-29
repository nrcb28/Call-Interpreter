#!/usr/bin/env bash
# Reuse the runner SDK rather than invoking an unqualified sdkmanager.
set -euo pipefail
mode="base"
if [[ $# -gt 1 ]]; then echo "Usage: $0 [--native]" >&2; exit 2; fi
if [[ $# -eq 1 ]]; then
    [[ "$1" == "--native" ]] || { echo "Unknown argument: $1" >&2; exit 2; }
    mode="native"
fi
sdk=""
for candidate in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" /usr/local/lib/android/sdk; do
    if [[ -n "$candidate" && -d "$candidate" ]]; then
        sdk="$(cd "$candidate" && pwd -P)"
        break
    fi
done
if [[ -z "$sdk" ]]; then
    echo "::error::Android SDK directory not found; use the GitHub-hosted Ubuntu 24.04 x64 image or configure ANDROID_HOME."
    exit 1
fi
export ANDROID_HOME="$sdk" ANDROID_SDK_ROOT="$sdk"
echo "Android SDK: $sdk"
echo "Gradle JDK:"
java -version
missing=()
[[ -s "$sdk/platforms/android-35/android.jar" ]] || missing+=("platforms;android-35")
for tool in aapt aapt2 apksigner zipalign; do
    if [[ ! -x "$sdk/build-tools/35.0.0/$tool" ]]; then missing+=("build-tools;35.0.0"); break; fi
done
if [[ "$mode" == native ]]; then
    [[ -s "$sdk/ndk/28.2.13676358/source.properties" && -x "$sdk/ndk/28.2.13676358/toolchains/llvm/prebuilt/linux-x86_64/bin/clang" ]] || missing+=("ndk;28.2.13676358")
    [[ -x "$sdk/cmake/3.22.1/bin/cmake" ]] || missing+=("cmake;3.22.1")
fi
if (( ${#missing[@]} )); then
    manager=""
    for path in "$sdk/cmdline-tools/latest/bin/sdkmanager" "$sdk"/cmdline-tools/*/bin/sdkmanager "$sdk/tools/bin/sdkmanager"; do
        if [[ -x "$path" ]]; then manager="$path"; break; fi
    done
    if [[ -z "$manager" ]]; then
        echo "::error::SDK packages missing and Android command-line tools not installed at $sdk/cmdline-tools."
        printf 'Missing package: %s\n' "${missing[@]}"
        exit 1
    fi
    # Keep Gradle on JDK 17; use the runner JDK 21 for SDK tooling if available.
    sdk_java="${JAVA_HOME:-}"
    if [[ -x "${JAVA_HOME_21_X64:-/nonexistent}/bin/java" ]]; then sdk_java="$JAVA_HOME_21_X64"; fi
    run_manager() {
        JAVA_HOME="$sdk_java" PATH="$sdk_java/bin:$PATH" "$manager" --sdk_root="$sdk" "$@"
    }
    echo "SDK manager: $manager"
    run_manager --version
    echo "Missing packages: ${missing[*]}"
    # Only the sdkmanager exit status matters: yes may receive SIGPIPE after the final prompt.
    set +e
    yes | run_manager --licenses
    license_status=${PIPESTATUS[1]}
    set -e
    if (( license_status != 0 )); then
        echo "::error::Android SDK license processing failed ($license_status)."
        exit "$license_status"
    fi
    run_manager --install "${missing[@]}"
else
    echo "Required SDK packages already present; skipping sdkmanager."
fi
test -s "$sdk/platforms/android-35/android.jar"
for tool in aapt aapt2 apksigner zipalign; do test -x "$sdk/build-tools/35.0.0/$tool"; done
if [[ "$mode" == native ]]; then
    test -s "$sdk/ndk/28.2.13676358/source.properties"
    test -x "$sdk/ndk/28.2.13676358/toolchains/llvm/prebuilt/linux-x86_64/bin/clang"
    test -x "$sdk/cmake/3.22.1/bin/cmake"
fi
if [[ -n "${GITHUB_ENV:-}" ]]; then
    printf 'ANDROID_HOME=%s\nANDROID_SDK_ROOT=%s\n' "$sdk" "$sdk" >> "$GITHUB_ENV"
fi
if [[ -n "${GITHUB_PATH:-}" ]]; then
    printf '%s\n' "$sdk/platform-tools" "$sdk/build-tools/35.0.0" >> "$GITHUB_PATH"
fi
echo "Android SDK preparation complete."
