# Ghost Launcher field guide

Build 167 covers the following parts of the December 26 four-page design.

| Surface | Everyday actions | Remaining work |
| --- | --- | --- |
| Home | Tap a shortcut or hold for Tailscale, activity, security, or the tmux desk. At a Glance shows live alerts, late garage status and unread activity. Favorite People links to Google Contacts and Messages. | Automatic LAN selection, VPN switching and exit-node controls. Verify real Wi-Fi handover and screen-off behavior on the Samsung. |
| OpenClaw | Choose an agent, dictate, manage the inbox, review approvals or share a private draft via Android. Home alerts, music and terminal excerpts open editable drafts. | Parallel Council answers and synthesis, direct model selection, streaming voice with optional context and broader message triage. |
| Home Assistant | Use routines, dinner and lists, filter devices, snooze or dismiss alerts, and review a garage close before acting. Tap the network label to check the connection. | Physical emergency triggers. |
| Terminal | Open a local shell, insert frequent SSH commands, attach or detach tmux, preview up to 50 rows for OpenClaw, and review commands before inserting them. | Vault and authenticator integration. SSH has a foreground service. Chat and Home Assistant use process-scoped connections with recovery. |
| Morning briefing | Tap the newspaper or swipe up with two fingers by default. The edition contains five Hacker News stories. Auto-refresh saves them at 7 AM Pacific or on the next wake. Live household and project details stay separate. | Server-generated summaries and curated X lists. |

## Quick actions

- In **Activity**, tap a chat to reply or tap a run to read its history. To select several items, press and hold the first one, then tap the others. Tap **×** to leave selection mode.
- In **Settings → Gestures**, assign **Dictate to OpenClaw** or **Home alerts and locks** to a gesture such as double-tap. Dictation opens a personal draft for review. Security opens the controls without changing a device. Normal swipe-up still opens the app drawer by default.
- In **Morning briefing**, tap a headline to expand up to three top-level replies. Tap again to collapse it. The arrow opens the full discussion. The chat icon prepares a prompt with the discussion link. If a favorite is configured, the expanded view also offers a reviewed Messages draft.
- Tap the network label in **Morning briefing** or **Home** on the Home Assistant page to see Android's default network and separate OpenClaw, Home Assistant and SSH states. Open Tailscale there to manage the VPN. A VPN label alone cannot identify its provider, exit node or the path of a particular connection.

The launcher uses the existing Lawnchair workspace and side panels, with a pager between Home Assistant and Terminal. Background clipboard monitoring, intercepting authentication prompts, automatic secret forwarding, hardware volume chords and NFC or Bluetooth routines are outside this build.
