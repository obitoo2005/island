#!/usr/bin/env bash
# Build the framework-only test APK with the installed SDK. No network or CI runner needed.
set -euo pipefail
cd "$(dirname "$0")/.."
tools="${BUILD_TOOLS:-${ANDROID_HOME:-}/build-tools/37.0.0}"
platform="${PLATFORM_JAR:-${ANDROID_HOME:-}/platforms/android-37.0/android.jar}"
if [[ ! -x "$tools/aapt2" || ! -s "$platform" ]]; then
    echo 'Set ANDROID_HOME to an SDK with Android 37 and Build Tools 37.0.0.' >&2
    exit 1
fi
version=$(awk -F"'" '/versionName /{print $2}' app/build.gradle)
code=$(awk '/versionCode /{print $2}' app/build.gradle)
package=$(awk -F"'" '/applicationId /{print $2}' app/build.gradle)
minimum=$(awk '/minSdk /{print $2}' app/build.gradle)
target=$(awk '/targetSdk /{print $2}' app/build.gradle)
test "$package" = dev.island.astra
out="$PWD/app/build/outputs/local"
mkdir -p "$out"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp"/{generated,classes,dex}
res=app/src/main/res
key="$HOME/.android/astra-local-test.keystore"
apk="Andronymic-$version.apk"
label="Andronymic"
case "${1:-}" in
  --preview)
    # A separate install lets users test without uninstalling a differently signed build.
    package=dev.island.andronymic.preview
    key="${ANDRONYMIC_PREVIEW_KEY:-$HOME/.android/andronymic-preview.keystore}"
    apk="Andronymic-Preview-$version.apk"
    label="Andronymic Preview"
    cp -R "$res" "$tmp/res"
    res="$tmp/res"
    # Keep the brand short in the UI. Distinguish installations in the launcher and Android settings.
    sed -i -e '/name="app_name"\|name="action_\|name="privacy_tile"\|name="recovery_/s/Andronymic/Andronymic Preview/g' \
        -e 's/If you use the original Island, turn off its overlay first./Turn off the previous overlay before enabling Preview. You can keep both apps installed./' \
        "$res/values/strings.xml"
    ;;
  "") ;;
  *) echo "Usage: $0 [--preview]" >&2; exit 2 ;;
esac
bash scripts/test-core.sh
# All manifest components use fully qualified class names. Preserve the Java resource namespace.
sed "s/<manifest /<manifest package=\"$package\" /" app/src/main/AndroidManifest.xml > "$tmp/AndroidManifest.xml"
"$tools/aapt2" compile --dir "$res" -o "$tmp/res.zip"
"$tools/aapt2" link -I "$platform" --manifest "$tmp/AndroidManifest.xml" --custom-package dev.island \
    --min-sdk-version "$minimum" --target-sdk-version "$target" --version-name "$version" \
    --version-code "$code" --java "$tmp/generated" -o "$tmp/unsigned.apk" "$tmp/res.zip"
find app/src/main/java "$tmp/generated" -name '*.java' > "$tmp/src"
javac -encoding UTF-8 -source 17 -target 17 -Xlint:-options -cp "$platform" -d "$tmp/classes" @"$tmp/src"
mapfile -t classes < <(find "$tmp/classes" -name '*.class' | sort)
"$tools/d8" --release --lib "$platform" --min-api "$minimum" --output "$tmp/dex" "${classes[@]}"
zip -qj "$tmp/unsigned.apk" "$tmp/dex"/*.dex
"$tools/zipalign" -f 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
# Dedicated test key, kept outside the checkout. Never use this key for public distribution.
if [[ ! -f "$key" ]]; then
    (umask 077
     mkdir -p "$(dirname "$key")"
     keytool -genkeypair -keystore "$key" -storepass android -keypass android -alias androiddebugkey \
         -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Andronymic Local Test")
fi
"$tools/apksigner" sign --ks "$key" --ks-key-alias androiddebugkey --ks-pass pass:android \
    --out "$tmp/$apk" "$tmp/aligned.apk"
"$tools/apksigner" verify --verbose --print-certs "$tmp/$apk"
"$tools/zipalign" -c 4 "$tmp/$apk"
"$tools/aapt" dump badging "$tmp/$apk" > "$tmp/badging"
grep -F "package: name='$package' versionCode='$code' versionName='$version'" "$tmp/badging"
grep -Fx "application-label:'$label'" "$tmp/badging"
grep -F "launchable-activity: name='dev.island.MainActivity'" "$tmp/badging"
grep -Fx "sdkVersion:'$minimum'" "$tmp/badging"
grep -Fx "targetSdkVersion:'$target'" "$tmp/badging"
if grep -Eq 'android.permission.(CAMERA|RECORD_AUDIO|INTERNET)' "$tmp/badging"; then
    echo 'Unexpected sensor or internet permission' >&2
    exit 1
fi
mv "$tmp/$apk" "$out/$apk"
(cd "$out" && sha256sum "$apk" > SHA256SUMS && sha256sum -c SHA256SUMS)
echo "$out/$apk"
