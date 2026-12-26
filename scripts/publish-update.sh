#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

MODE="homelab"
REPO="aaronzeitlin/openclaw-lawnchair"
HOMELAB_HOST="nacho-server"
HOMELAB_DIR="/home/az/lab/data/openclaw-launcher"
HOMELAB_BASE_URL="https://zeitlinfamily.com/launcher"
BASE_URL=""
PORT="8787"
NOTES=""

BUILD_TYPE="release"
while [[ $# -gt 0 ]]; do
  case "$1" in
    --homelab) MODE="homelab"; shift ;;
    --github) MODE="github"; shift ;;
    --serve) MODE="serve"; shift ;;
    --dist) MODE="dist"; shift ;;
    --debug) BUILD_TYPE="debug"; shift ;;
    --repo) REPO="$2"; shift 2 ;;
    --host) HOMELAB_HOST="$2"; shift 2 ;;
    --base-url) BASE_URL="$2"; shift 2 ;;
    --port) PORT="$2"; shift 2 ;;
    --notes) NOTES="$2"; shift 2 ;;
    *) echo "Unknown arg: $1" >&2; exit 1 ;;
  esac
done

# Ensure JDK 21 is selected for Gradle
java_major() {
  local java_bin="$1"
  "$java_bin" -version 2>&1 | head -n1 | sed -E 's/.*"([0-9]+).*/\1/'
}

if [[ -n "${JAVA_HOME:-}" && -x "${JAVA_HOME}/bin/java" && "$(java_major "${JAVA_HOME}/bin/java")" == "21" ]]; then
  : # JAVA_HOME already points to JDK 21
elif command -v java >/dev/null 2>&1 && [[ "$(java_major "$(command -v java)")" == "21" ]]; then
  : # PATH java is already JDK 21
else
  FOUND_JDK21=""
  for candidate in \
    /usr/lib/jvm/java-21-openjdk-amd64 \
    /usr/lib/jvm/java-21-openjdk \
    /usr/lib/jvm/temurin-21* \
    /usr/lib/jvm/zulu-21* \
    "$HOME"/.local/jdks/*21* \
    "$HOME"/.jdks/*21* \
    "$HOME"/.sdkman/candidates/java/21*; do
    if [[ -x "${candidate}/bin/java" && "$(java_major "${candidate}/bin/java")" == "21" ]]; then
      FOUND_JDK21="$candidate"
      break
    fi
  done

  if [[ -z "$FOUND_JDK21" ]]; then
    echo "Error: JDK 21 is required to build openclaw-lawnchair. Set JAVA_HOME to a JDK 21 installation." >&2
    exit 1
  fi

  export JAVA_HOME="$FOUND_JDK21"
  export PATH="${JAVA_HOME}/bin:${PATH}"
fi

echo "Using JDK: $(java -version 2>&1 | head -n1)"

EXPECTED_PACKAGE="com.zeitlinfamily.openclawlauncher"
echo "Building OpenClaw Lawnchair (${BUILD_TYPE})..."
if [[ "$BUILD_TYPE" == "release" ]]; then
  ./gradlew :openclaw-core:testDebugUnitTest assembleLawnWithQuickstepOpenclawRelease --no-daemon
  APK_DIR="build/outputs/apk/lawnWithQuickstepOpenclaw/release"
else
  ./gradlew :openclaw-core:testDebugUnitTest assembleLawnWithQuickstepOpenclawDebug --no-daemon
  APK_DIR="build/outputs/apk/lawnWithQuickstepOpenclaw/debug"
  EXPECTED_PACKAGE+=".debug"
fi
# Keep canonical filename whitelisted in Traefik/oauth2-proxy for unauthenticated OTA downloads
APK_NAME="openclaw-launcher-debug.apk"

shopt -s nullglob dotglob
APKS=("$APK_DIR"/*.apk)
shopt -u nullglob dotglob
if [[ ${#APKS[@]} -ne 1 || ! -f "${APKS[0]}" || -L "${APKS[0]}" ]]; then
  echo "Error: Expected exactly one regular APK in ${APK_DIR}" >&2
  exit 1
fi

AAPT2_BIN="$(find "${ANDROID_HOME:-$HOME/Android/Sdk}/build-tools" -name aapt2 2>/dev/null | sort -V | tail -n1 || true)"
if [[ ! -x "$AAPT2_BIN" ]]; then
  echo "Error: Set ANDROID_HOME to an Android SDK with executable build-tools/aapt2." >&2
  exit 1
fi

# Inspect the same bytes that will be distributed. Gradle's default version differs by flavor.
STAGE="$(mktemp -d "$ROOT_DIR/.ota.XXXXXXXX")"
trap 'rm -f -- "$STAGE/$APK_NAME" "$STAGE/update.json"; rmdir -- "$STAGE"' EXIT
cp "${APKS[0]}" "$STAGE/$APK_NAME"
BADGING="$("$AAPT2_BIN" dump badging "$STAGE/$APK_NAME")"
PACKAGE_PATTERN="^package: name='([^']+)' versionCode='([1-9][0-9]{0,9})' versionName='([^']+)'([[:space:]]|$)"
if [[ ! "${BADGING%%$'\n'*}" =~ $PACKAGE_PATTERN ||
      ${BASH_REMATCH[1]} != "$EXPECTED_PACKAGE" ]] || (( BASH_REMATCH[2] > 2147483647 )); then
  echo "Error: Cannot verify the APK package and version for $EXPECTED_PACKAGE." >&2
  exit 1
fi
VERSION_CODE="${BASH_REMATCH[2]}"
VERSION_NAME="${BASH_REMATCH[3]}"
SHA256="$(sha256sum < "$STAGE/$APK_NAME" | awk '{print $1}')"

if [[ "$MODE" == "homelab" ]]; then
  APK_URL="${BASE_URL:-$HOMELAB_BASE_URL}"
  APK_URL="${APK_URL%/}/${APK_NAME}"
elif [[ "$MODE" == "github" ]]; then
  # Keep release tags stable even when the APK display name contains spaces or '#'.
  MAJOR_VER="$(grep -E '^\s*final def version\s*=' build.gradle | head -n1 | sed -E 's/.*"([^"]+)".*/\1/')"
  TAG="v${MAJOR_VER}.Dev.($(git rev-parse --short=7 HEAD))"
  APK_URL="https://github.com/${REPO}/releases/download/${TAG}/${APK_NAME}"
elif [[ -n "$BASE_URL" ]]; then
  APK_URL="${BASE_URL%/}/${APK_NAME}"
else
  HOST_IP="$(tailscale ip -4 2>/dev/null | head -n1 || hostname -I | awk '{print $1}')"
  APK_URL="http://${HOST_IP}:${PORT}/${APK_NAME}"
fi

python3 - "$VERSION_CODE" "$VERSION_NAME" "$APK_URL" "$SHA256" "${NOTES:-Release v${VERSION_NAME}}" > "$STAGE/update.json" <<'PY'
import json
import sys

code, name, url, digest, notes = sys.argv[1:]
json.dump({"versionCode": int(code), "versionName": name, "apkUrl": url,
           "sha256": digest, "notes": notes}, sys.stdout, indent=2)
print()
PY

DIST_DIR="$ROOT_DIR/dist"
APK_DST="$DIST_DIR/$APK_NAME"
if [[ -L "$DIST_DIR" || ( -e "$DIST_DIR" && ! -d "$DIST_DIR" ) ]]; then
  echo "Error: Expected a regular distribution directory at $DIST_DIR" >&2
  exit 1
fi
for target in "$APK_DST" "$DIST_DIR/update.json"; do
  if [[ -L "$target" || ( -e "$target" && ! -f "$target" ) ]]; then
    echo "Error: Unsafe distribution target: $target" >&2
    exit 1
  fi
done
mkdir -p "$DIST_DIR"
mv -T "$STAGE/$APK_NAME" "$APK_DST"
mv -T "$STAGE/update.json" "$DIST_DIR/update.json"
echo "Generated $DIST_DIR/update.json (sha256: $SHA256)"

if [[ "$MODE" == "homelab" ]]; then
  echo "Publishing to ${HOMELAB_HOST}:${HOMELAB_DIR}..."
  scp "$APK_DST" "$DIST_DIR/update.json" "${HOMELAB_HOST}:${HOMELAB_DIR}/"
  echo "Published! Live OTA feed: ${APK_URL%/*}/update.json"
elif [[ "$MODE" == "github" ]]; then
  echo "Publishing GitHub Release ${TAG} to ${REPO}..."
  if gh release view "$TAG" --repo "$REPO" >/dev/null 2>&1; then
    gh release upload "$TAG" "$APK_DST" "$DIST_DIR/update.json" --clobber --repo "$REPO"
  else
    gh release create "$TAG" "$APK_DST" "$DIST_DIR/update.json" \
      --repo "$REPO" \
      --title "OpenClaw Launcher ${TAG}" \
      --notes "${NOTES:-Automated release ${TAG}}"
  fi
  echo "Published! GitHub update URL: https://github.com/${REPO}/releases/latest/download/update.json"
elif [[ "$MODE" == "serve" ]]; then
  echo "Serving update feed at ${APK_URL%/*}/update.json (Ctrl-C to stop)..."
  cd "$DIST_DIR"
  python3 -m http.server "$PORT" --bind 0.0.0.0
else
  echo "Artifacts ready in $DIST_DIR/."
fi
