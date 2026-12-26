#!/usr/bin/env bash
# Exercise local packaging without Gradle, an SDK or a publishing account.
set -euo pipefail
tmp="$(mktemp -d)"
tmp="$(realpath "$tmp")"
trap 'rm -rf -- "$tmp"' EXIT
mkdir -p "$tmp/scripts" "$tmp/bin" "$tmp/build-tools/1"
cp "$(dirname "$0")/publish-update.sh" "$tmp/scripts/"
cd "$tmp"
export HOME="$PWD" JAVA_HOME="$PWD" ANDROID_HOME="$PWD" PATH="$PWD/bin:$PATH"
printf '%s\n' '#!/bin/sh' 'echo "openjdk version \"21.0\"" >&2' > bin/java
printf '%s\n' '#!/bin/sh' 'exit 1' > bin/scp
cp bin/scp bin/gh
printf '%s\n' '#!/bin/sh' 'exit 0' > gradlew
cat > build-tools/1/aapt2 <<'STUB'
#!/bin/sh
cat "$3"
STUB
chmod +x gradlew bin/* build-tools/1/aapt2

out=build/outputs/apk/lawnWithQuickstepOpenclaw/release
mkdir -p "$out"
apk="$out/launcher.apk"
echo "package: name='com.zeitlinfamily.openclawlauncher' versionCode='42' versionName='Beta 1'" > "$apk"
package() {
    bash scripts/publish-update.sh --dist --base-url https://example.invalid --notes $'A "quote"\nand a newline'
}
package
python3 -I - <<'PY'
import hashlib, json
from pathlib import Path

manifest = json.loads(Path("dist/update.json").read_text())
assert (manifest["versionCode"], manifest["versionName"]) == (42, "Beta 1")
assert manifest["notes"] == 'A "quote"\nand a newline'
assert manifest["sha256"] == hashlib.sha256(Path("dist/openclaw-launcher-debug.apk").read_bytes()).hexdigest()
PY

sha256sum dist/* > previous
expect_refusal() {
    if package > packaging.log 2>&1; then echo "Unexpected success for $1" >&2; exit 1; fi
    sha256sum --check --quiet previous
    echo "Refused $1 and preserved the previous distribution."
}
touch "$out/stale.apk"
expect_refusal 'two APKs'
rm "$out/stale.apk"
echo unreadable > "$apk"
expect_refusal 'invalid metadata'
rm build-tools/1/aapt2
expect_refusal 'missing aapt2'
