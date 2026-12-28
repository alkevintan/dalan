#!/usr/bin/env bash
# Usage: scripts/release.sh <release-notes-file>
# Builds the signed release APK and publishes it to the app registry (F-Droid repo), then to GitHub as v<versionName>.
# Bump versionCode and versionName in app/build.gradle.kts, commit and push first.
# Can be repeated after a failure: a registry that already has this exact APK is left alone.
set -euo pipefail

NOTES="${1:-}"
[ -n "$NOTES" ] && [ -f "$NOTES" ] || { echo "usage: $0 <release-notes-file>" >&2; exit 2; }
NOTES="$(cd "$(dirname "$NOTES")" && pwd)/$(basename "$NOTES")" # resolve before leaving the caller's directory
cd "$(dirname "$0")/.."

# The registry cuts release notes off after 500 characters.
LEN=$(LC_ALL=C.UTF-8 wc -m < "$NOTES")
[ "$LEN" -le 500 ] || { echo "release notes are $LEN characters; the registry shows only 500" >&2; exit 1; }

PKG=com.aktivesolutions.dalan
FDROID=$HOME/fdroid-repo
REGISTRY=https://registry.aktivesolutions.com

VER=$(sed -n 's/.*versionName = "\([^"]*\)".*/\1/p' app/build.gradle.kts | head -1)
CODE=$(sed -n 's/.*versionCode = \([0-9]*\).*/\1/p' app/build.gradle.kts | head -1)
[ -n "$VER" ] && [ -n "$CODE" ] || { echo "cannot read versionName / versionCode" >&2; exit 1; }
TAG="v$VER"

[ -z "$(git status --porcelain --untracked-files=no)" ] || { echo "git tree is dirty; commit first" >&2; exit 1; }
git fetch -q origin main
[ "$(git rev-parse HEAD)" = "$(git rev-parse origin/main)" ] || { echo "HEAD is not origin/main; push (or check out main) first" >&2; exit 1; }
if git rev-parse -q --verify "refs/tags/$TAG" >/dev/null || git ls-remote --exit-code --tags origin "$TAG" >/dev/null 2>&1; then
  echo "tag $TAG already exists" >&2; exit 1
fi

./gradlew --parallel :app:testDebugUnitTest :app:assembleRelease

APK=app/build/outputs/apk/release/app-release.apk
BT=$(ls -d "${ANDROID_HOME:-$HOME/Android/Sdk}"/build-tools/*/ | sort -V | tail -1)
CERTS=$("${BT%/}/apksigner" verify --print-certs "$APK")
echo "$CERTS"
# Here-string, not a pipe: with pipefail, grep -q exiting early could SIGPIPE echo and hide a match.
if grep -q "CN=Android Debug" <<<"$CERTS"; then
  echo "APK is signed with the Android debug key; set the DALAN_RELEASE_* properties in ~/.gradle/gradle.properties" >&2
  exit 1
fi

OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
cp "$APK" "$OUT/dalan-$VER.apk"

# --- app registry: F-Droid clients, and Dalan's own updater from 0.2.0 on
if cmp -s "$OUT/dalan-$VER.apk" "$FDROID/repo/${PKG}_$CODE.apk"; then
  echo "$PKG $CODE is already in the registry"
else
  cp fdroid/$PKG.yml "$FDROID/metadata/$PKG.yml"
  # fdroidserver puts release notes in the index only for the newest entry under Builds, and moves every version that has no
  # entry there to the archive. So list the versions the repo holds, oldest first, then this one.
  AAPT="${BT%/}/aapt2"
  {
    echo "Builds:"
    for f in $(ls "$FDROID/repo/${PKG}"_[0-9]*.apk 2>/dev/null | sort -V) "$OUT/dalan-$VER.apk"; do
      "$AAPT" dump badging "$f" | sed -n "s/^package: .*versionCode='\([0-9]*\)' versionName='\([^']*\)'.*/  - versionName: '\2'\n    versionCode: \1\n    commit: v\2/p"
    done
    printf "CurrentVersion: '%s'\nCurrentVersionCode: %s\n" "$VER" "$CODE"
  } >> "$FDROID/metadata/$PKG.yml"
  mkdir -p "$FDROID/metadata/$PKG/en-US/changelogs"
  cp fdroid/icon.png "$FDROID/metadata/$PKG/en-US/icon.png" # fdroidserver cannot read the app's adaptive icon
  cp "$NOTES" "$FDROID/metadata/$PKG/en-US/changelogs/$CODE.txt"
  # The first release pins the signing key; later ones must match it.
  PIN=(); grep -q "^$PKG"$'\t' "$FDROID/pins.tsv" || PIN=(--pin-new "$PKG")
  "$FDROID/bin/publish" "${PIN[@]}" "$OUT/dalan-$VER.apk"
fi
"$FDROID/bin/verify-index" "$REGISTRY"

# --- GitHub release: the updater in 0.1.3 and 0.1.4 only looks here. Keep it until those builds are gone.
gh release create "$TAG" "$OUT/dalan-$VER.apk" --target "$(git rev-parse HEAD)" --title "Dalan $VER" --notes-file "$NOTES"
echo "Released $TAG (versionCode $CODE) to $REGISTRY/repo and GitHub"
