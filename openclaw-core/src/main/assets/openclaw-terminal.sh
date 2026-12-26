_openclaw_home=$(cd "$HOME" && pwd -P)

_openclaw_prompt() {
    typeset directory
    directory=$(pwd -P)
    case "$directory" in
        "$_openclaw_home") printf '~ $ ' ;;
        "$_openclaw_home"/*) printf '~/%s $ ' "${directory#"$_openclaw_home"/}" ;;
        *) printf '%s $ ' "${directory##*/}" ;;
    esac
}

PS1='$(_openclaw_prompt)'

ssh() {
    if [ "$#" -ne 1 ] || [ -z "$1" ] || [ "${#1}" -gt 500 ]; then
        printf 'Usage: ssh host or ssh user@host\n' >&2
        return 2
    fi

    typeset request
    request=$(/system/bin/mktemp "$OPENCLAW_SSH_DIR/command.XXXXXXXX") || return 1
    if ! printf '%s' "$1" > "$request" || ! /system/bin/mv "$request" "$request.ready"; then
        printf 'Could not open SSH from this terminal.\n' >&2
        return 1
    fi
}
