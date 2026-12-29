#!/usr/bin/env bash
# Inspect the merged APK, since the presence of a flavor XML file alone does
# not guarantee that Gradle included it in the OpenClaw variant.
set -euo pipefail
if [[ $# -ne 1 || ! -f "$1" ]]; then
    echo "Expected one APK. Usage: scripts/test-glance-apk.sh path/to/launcher.apk" >&2
    exit 2
fi
apk=$1
aapt2="$(find "${ANDROID_HOME:-$HOME/Android/Sdk}/build-tools" -name aapt2 | sort -V | tail -n1)"
table="$("$aapt2" dump resources "$apk")"

# Release packaging can shorten resource paths. Resolve the default layout
# from the APK's resource table instead of assuming res/layout/<name>.xml.
layout() {
    local path
    path="$(awk -v key="layout/$1" '
        $1 == "resource" { match_key = $3 == key }
        match_key && $1 == "()" && $2 == "(file)" { print $3; exit }
    ' <<< "$table")"
    test -n "$path" || { echo "Missing layout $1" >&2; return 1; }
    "$aapt2" dump xmltree --file "$path" "$apk"
}

card="$(layout smartspace_card)"
date_card="$(layout smartspace_card_date)"
failed=0
check() {
    if ! grep -Fq "$1" <<< "$2"; then
        echo "Missing $3 in $apk" >&2
        failed=1
    fi
}
check 'E: app.lawnchair.smartspace.DoubleShadowTextView' "$card" 'compact At a Glance card'
check 'E: app.lawnchair.smartspace.OpenClawDateLayout' "$date_card" 'Ghost date layout'
settings="$(awk '$3 == "string/managed_by_lawnchair" { getline; print; exit }' <<< "$table")"
check 'Managed by Ghost Launcher' "$settings" 'Ghost settings branding'
exit "$failed"
