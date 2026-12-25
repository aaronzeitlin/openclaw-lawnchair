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

VERSION_CODE="$(grep -E '^\s*versionCode\s+' build.gradle | head -n1 | sed -E 's/.*versionCode\s+([0-9_]+).*/\1/' | tr -d '_')"
MAJOR_VER="$(grep -E '^\s*final def version\s*=' build.gradle | head -n1 | sed -E 's/.*"([^"]+)".*/\1/')"
COMMIT_HASH="$(git rev-parse --short=7 HEAD)"
VERSION_NAME="${MAJOR_VER}.Dev.(${COMMIT_HASH})"

echo "Building OpenClaw Lawnchair v${VERSION_NAME} (code ${VERSION_CODE}, ${BUILD_TYPE})..."
if [[ "$BUILD_TYPE" == "release" ]]; then
  ./gradlew :openclaw-core:testDebugUnitTest assembleLawnWithQuickstepOpenclawRelease --no-daemon
  APK_DIR="build/outputs/apk/lawnWithQuickstepOpenclaw/release"
else
  ./gradlew :openclaw-core:testDebugUnitTest assembleLawnWithQuickstepOpenclawDebug --no-daemon
  APK_DIR="build/outputs/apk/lawnWithQuickstepOpenclaw/debug"
fi
# Keep canonical filename whitelisted in Traefik/oauth2-proxy for unauthenticated OTA downloads
APK_NAME="openclaw-launcher-debug.apk"

APK_SRC="$(find "$APK_DIR" -maxdepth 1 -name '*.apk' -print | head -n1)"
if [[ -z "$APK_SRC" || ! -f "$APK_SRC" ]]; then
  echo "Error: No APK found in ${APK_DIR}" >&2
  exit 1
fi

# Prefer exact versionCode from built APK badging so flavor overrides always match update.json
AAPT2_BIN="$(find "${ANDROID_HOME:-$HOME/Android/Sdk}/build-tools" -name aapt2 2>/dev/null | sort -V | tail -n1 || true)"
if [[ -n "$AAPT2_BIN" && -x "$AAPT2_BIN" ]]; then
  APK_VER_CODE="$("$AAPT2_BIN" dump badging "$APK_SRC" 2>/dev/null | head -n1 | sed -nE "s/.*versionCode='([0-9]+)'.*/\1/p")"
  if [[ -n "$APK_VER_CODE" ]]; then
    VERSION_CODE="$APK_VER_CODE"
  fi
fi

DIST_DIR="$ROOT_DIR/dist"
mkdir -p "$DIST_DIR"
APK_DST="$DIST_DIR/${APK_NAME}"
cp "$APK_SRC" "$APK_DST"
SHA256="$(sha256sum "$APK_DST" | awk '{print $1}')"

if [[ "$MODE" == "homelab" ]]; then
  APK_URL="${BASE_URL:-$HOMELAB_BASE_URL}"
  APK_URL="${APK_URL%/}/${APK_NAME}"
elif [[ "$MODE" == "github" ]]; then
  APK_URL="https://github.com/${REPO}/releases/download/v${VERSION_NAME}/${APK_NAME}"
elif [[ -n "$BASE_URL" ]]; then
  APK_URL="${BASE_URL%/}/${APK_NAME}"
else
  HOST_IP="$(tailscale ip -4 2>/dev/null | head -n1 || hostname -I | awk '{print $1}')"
  APK_URL="http://${HOST_IP}:${PORT}/${APK_NAME}"
fi

cat > "$DIST_DIR/update.json" <<EOF
{
  "versionCode": ${VERSION_CODE},
  "versionName": "${VERSION_NAME}",
  "apkUrl": "${APK_URL}",
  "sha256": "${SHA256}",
  "notes": "${NOTES:-Release v${VERSION_NAME}}"
}
EOF

echo "Generated $DIST_DIR/update.json (sha256: $SHA256)"

if [[ "$MODE" == "homelab" ]]; then
  echo "Publishing to ${HOMELAB_HOST}:${HOMELAB_DIR}..."
  scp "$APK_DST" "$DIST_DIR/update.json" "${HOMELAB_HOST}:${HOMELAB_DIR}/"
  echo "Published! Live OTA feed: ${APK_URL%/*}/update.json"
elif [[ "$MODE" == "github" ]]; then
  TAG="v${VERSION_NAME}"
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
