#!/usr/bin/env bash
# Writes gesture-control-latest.json in the canonical RohitDownloads checkout for an accepted
# release. The app's update check reads https://rohit-downloads.pages.dev/gesture-control-latest.json.
#
# Usage: scripts/write-update-manifest.sh APK DOWNLOAD_URL
#   APK           the exact APK that was accepted, verified and uploaded
#   DOWNLOAD_URL  its immutable R2 URL:
#                 https://<r2 host>/releases/gesture-control/v<ver>.<hash>/GestureControl-v<ver>.<hash>-Android.apk
# Needs ANDROID_HOME (for aapt2). ROHIT_DOWNLOADS_DIR overrides the site checkout location.
set -euo pipefail

if [[ $# -ne 2 ]]; then
  echo "Usage: $0 APK DOWNLOAD_URL" >&2
  exit 2
fi

apk=$1
download_url=$2
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
site_dir="${ROHIT_DOWNLOADS_DIR:-$HOME/AndroidStudioProjects/RohitDownloads}"
manifest="$site_dir/gesture-control-latest.json"
feed_url="https://rohit-downloads.pages.dev/gesture-control-latest.json"

fail() {
  echo "UPDATE MANIFEST NOT WRITTEN: $1" >&2
  exit 1
}

[[ -f "$apk" ]] || fail "APK not found: $apk"

sdk="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
aapt2=$(find "$sdk/build-tools" -type f -name aapt2 -perm -111 2>/dev/null | sort -V | tail -n 1)
[[ -n "$aapt2" && -x "$aapt2" ]] || fail "unable to find aapt2; set ANDROID_HOME to the Android SDK"

badging=$("$aapt2" dump badging "$apk")
field() { grep -o "$1='[^']*'" <<<"$badging" | head -n 1 | cut -d "'" -f 2; }
package=$(field name)
version_code=$(field versionCode)
version_name=$(field versionName)

[[ "$package" == "com.rohitvarma.gesturecontrol" ]] || fail "not a Gesture Control APK (package $package)"
[[ "$version_code" =~ ^[0-9]+$ ]] || fail "unreadable versionCode $version_code"

# A local banner-test build reads another feed and allows cleartext; never publish one.
unzip -p "$apk" 'classes*.dex' | LC_ALL=C grep -aF "$feed_url" >/dev/null || \
  fail "APK does not check $feed_url; it looks like a local update-banner test build"
if "$aapt2" dump xmltree --file AndroidManifest.xml "$apk" | grep -q "usesCleartextTraffic.*=true"; then
  fail "APK allows cleartext traffic; it looks like a local update-banner test build"
fi

version_pattern=${version_name//./\\.}
url_pattern="^https://[^/]+/releases/gesture-control/v${version_pattern}\.([0-9a-f]{7})/GestureControl-v${version_pattern}\.([0-9a-f]{7})-Android\.apk$"
[[ "$download_url" =~ $url_pattern ]] || \
  fail "download URL must be the immutable R2 APK for $version_name (.../releases/gesture-control/v<ver>.<hash>/GestureControl-v<ver>.<hash>-Android.apk)"
commit=${BASH_REMATCH[1]}
[[ "${BASH_REMATCH[2]}" == "$commit" ]] || fail "folder and file name name different commits"
git -C "$repo_root" cat-file -e "${commit}^{commit}" 2>/dev/null || \
  fail "commit $commit is not in this Gesture Control repository"

sha256=$(shasum -a 256 "$apk" | cut -d ' ' -f 1)
remote_sha256=$(curl -fsSL "$download_url" | shasum -a 256 | cut -d ' ' -f 1) || \
  fail "could not download $download_url"
[[ "$remote_sha256" == "$sha256" ]] || \
  fail "the uploaded APK ($remote_sha256) differs from $apk ($sha256)"

[[ -d "$site_dir/.git" ]] || fail "RohitDownloads checkout not found at $site_dir"
[[ "$(git -C "$site_dir" branch --show-current)" == "main" ]] || fail "RohitDownloads must be on main"
if [[ -f "$manifest" ]]; then
  previous_code=$(sed -nE 's/.*"versionCode": *([0-9]+).*/\1/p' "$manifest" | head -n 1)
  [[ -z "$previous_code" ]] || (( version_code >= previous_code )) || \
    fail "the site already offers versionCode $previous_code; refusing to publish older $version_code"
fi

cat >"$manifest" <<JSON
{
  "versionCode": $version_code,
  "versionName": "$version_name",
  "commit": "$commit",
  "downloadUrl": "$download_url",
  "sha256": "$sha256"
}
JSON

echo "Wrote $manifest"
cat "$manifest"
