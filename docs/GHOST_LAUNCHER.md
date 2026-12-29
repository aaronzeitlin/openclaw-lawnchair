# Ghost Launcher field guide

Build 169 covers the following parts of the December 26 four-page design.

| Surface | Everyday actions | Remaining work |
| --- | --- | --- |
| Home | Tap a shortcut or hold for Tailscale, activity, security, or the tmux desk. At a Glance shows live alerts, late garage status and unread activity. Favorite People links to Google Contacts and Messages. | Automatic LAN selection, VPN switching and exit-node controls. Verify real Wi-Fi handover and screen-off behavior on the Samsung. |
| OpenClaw | Choose an agent, dictate, manage the inbox, review approvals or share a private draft via Android. Home alerts, music and terminal excerpts open editable drafts. | Direct model selection, streaming voice with optional context and broader message triage. |
| Home Assistant | Use routines, dinner and lists, filter devices, snooze or dismiss alerts, and review a garage close before acting. Tap the network label to check the connection. | Physical emergency triggers. |
| Terminal | Open a local shell, insert frequent SSH commands, attach or detach tmux, preview up to 50 rows for OpenClaw, and review commands before inserting them. | Vault and authenticator integration. SSH has a foreground service. Chat and Home Assistant use process-scoped connections with recovery. |
| Morning briefing | Tap the newspaper or swipe up with two fingers by default. The edition contains five Hacker News stories. Auto-refresh saves them at 7 AM Pacific or on the next wake. Live household and project details stay separate. | Server-generated summaries and curated X lists. |

## Free up space

Press and hold the status text on the left of the Home strip. **Storage**
shows available space on the phone. **Clear temporary files** removes cached
images and Ghost installers for versions already installed. It skips pending
upgrades, terminal files and personal data. Images may download again.
**Manage storage** opens Android Settings. On Samsung phones, **Optimize device**
opens Device Care or directs you to it in Settings. **Customize** still opens
the At a Glance preferences.

The strip shows **Low storage** when available space drops below the smaller
of 5% of the data partition or 5 GB. The launcher checks on resume and after
cleanup. Tap the warning to open Storage. Cleanup only runs when you request it.

## Follow work

Use the bookmark on a thread or on a saved request in a private conversation.
The thread bookmark follows subsequent replies. A request bookmark stops at the
next user turn. Select the filled bookmark or **Activity → Following** to see
the original thread, the latest reply, pending approvals and available evidence.
**Reviewed** acknowledges the current reply. **Confirm outcome** records your
own confirmation. A changed reply needs fresh review.

Use **Ask Ghost** or **Consult specialist** to review a private follow-up draft.
After you send it, the new conversation links back to its source in Following.
**Request cancellation** prepares an editable request about a specific running
job. **Stop following** removes the bookmark without cancelling the job.
Optional alerts use the existing Android notification permission. **Only issues**
covers approvals and failed jobs. Notification text contains no conversation or
file content. The launcher reconciles on reconnect and resume. When the process
is asleep or offline, alerts can be delayed until you return.

Share text, a link, a PNG, JPEG, WebP, UTF-8 text file or PDF from Android.
Select one file up to 1.4 MB. File sharing requires a temporary read grant and a
new private Space Ghost conversation. Review the draft, then tap Send. The
launcher keeps shared bytes in memory and drops the draft on cancellation.
A personal request started this way is followed on this device.

The launcher saves opaque bookmark references and preferences in app-private
storage excluded from backup. It re-reads authorized history after reconnect.
A reset, archived or unavailable source may need to be reopened. The Gateway's
private job lookup requires the original signed-in owner and an eligible tool
record. A worker result describes only the listed revision and command count.
Use **Track build** when an update is available. The installed version is
compared with the selected version on this phone. Confirm the fix separately.

## Quick actions

- In **Activity**, tap a chat to reply or tap a run to read its history. To select several items, press and hold the first one, then tap the others. Tap **×** to leave selection mode.
- In **Settings → Gestures**, assign **Dictate to OpenClaw** or **Home alerts and locks** to a gesture such as double-tap. Dictation opens a personal draft for review. Security opens the controls without changing a device. Normal swipe-up still opens the app drawer by default.
- In **Morning briefing**, tap a headline to expand up to three top-level replies. Tap again to collapse it. The arrow opens the full discussion. The chat icon prepares a prompt with the discussion link. If a favorite is configured, the expanded view also offers a reviewed Messages draft.
- Tap the network label in **Morning briefing** or **Home** on the Home Assistant page to see Android's default network and separate OpenClaw, Home Assistant and SSH states. Open Tailscale there to manage the VPN. A VPN label alone cannot identify its provider, exit node or the path of a particular connection.

The launcher uses the existing Lawnchair workspace and side panels, with a pager between Home Assistant and Terminal. Background clipboard monitoring, intercepting authentication prompts, automatic secret forwarding, hardware volume chords and NFC or Bluetooth routines are outside this build.
