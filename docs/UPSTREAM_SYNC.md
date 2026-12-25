# Upstream Lawnchair Sync & Thin-Fork Guardrails

This document tracks the fork footprint of `openclaw-lawnchair` relative to upstream [LawnchairLauncher/lawnchair](https://github.com/LawnchairLauncher/lawnchair), audits the automated sync workflow, and defines guardrails to keep upstream merges low-conflict.

## 1. Upstream Base & Diff Footprint Audit

- **Upstream Base Tag**: `v16.0.0-beta1.0` (`e4b8835`)
- **Audited Head**: `openclaw-main` (`589c23a`, 14 commits ahead of base)
- **Total Diff (`v16.0.0-beta1.0..589c23a`)**: `91 files changed, +10,121 / -11 lines`
  - **74 new files** (isolated in `:openclaw-core`, `openclaw/` product flavor, `.github/workflows/`, and new Lawnchair bridge/provider files)
  - **17 modified upstream files**: `+413 / -11 lines` total

### Modified Upstream Files (Conflict Surface)

| File | Delta | Purpose |
| --- | --- | --- |
| `lawnchair/src/app/lawnchair/search/adapter/SearchTargetFactory.kt` | `+134 / -1` | OpenClaw & native utility search target adapters |
| `lawnchair/src/app/lawnchair/allapps/views/SearchResultIconRow.kt` | `+74 / -0` | OpenClaw/utility search row rendering |
| `build.gradle` | `+45 / -3` | `openclaw` flavor, `:openclaw-core` wiring |
| `lawnchair/src/app/lawnchair/LawnchairLauncher.kt` | `+40 / -6` | `-1` overlay (`OpenClawOverlayManager`) and utility bridge hook |
| `lawnchair/src/app/lawnchair/search/algorithms/engine/SectionBuilder.kt` | `+38 / -0` | OpenClaw/utility search section registration |
| `proguard.pro` | `+30 / -0` | Keep rules for `:openclaw-core` serialization/OkHttp |
| `lawnchair/src/app/lawnchair/preferences2/PreferenceManager2.kt` | `+10 / -0` | OpenClaw preference toggles |
| `lawnchair/src/app/lawnchair/ui/preferences/destinations/PreferencesDashboard.kt` | `+9 / -0` | OpenClaw Settings entry point |
| `lawnchair/src/app/lawnchair/search/algorithms/LawnchairLocalSearchAlgorithm.kt` | `+8 / -0` | Register local search providers |
| `lawnchair/src/app/lawnchair/ui/preferences/navigation/PreferenceNavigation.kt` | `+5 / -0` | OpenClaw Settings navigation route |
| `lawnchair/src/app/lawnchair/ui/preferences/navigation/PreferenceRoutes.kt` | `+5 / -0` | OpenClaw Settings route constant |
| `lawnchair/src/app/lawnchair/search/algorithms/engine/SearchResult.kt` | `+4 / -0` | OpenClaw/utility search result types |
| `gradle/libs.versions.toml` | `+4 / -0` | Compose/OkHttp/JSch/serialization deps |
| `lawnchair/src/app/lawnchair/allapps/views/SearchResultView.kt` | `+3 / -1` | Search result click handling hook |
| `lawnchair/src/app/lawnchair/smartspace/provider/SmartspaceProvider.kt` | `+2 / -0` | Register OpenClaw & utility Smartspace providers |
| `.gitignore` | `+1 / -0` | Ignore local OpenClaw config |
| `settings.gradle` | `+1 / -0` | Include `:openclaw-core` |

**Assessment**: The fork is genuinely thin. Only **11 upstream lines** have been deleted across the entire repository, and 95%+ of OpenClaw code lives in standalone files under `openclaw-core/` and `openclaw/`. Highest-churn upstream conflict hotspots to watch during syncs are `SearchTargetFactory.kt`, `SearchResultIconRow.kt`, `LawnchairLauncher.kt`, and `build.gradle`.

## 2. Automated Sync Workflow Audit (`.github/workflows/upstream-sync.yml`)

- **Schedule**: Weekly Mondays at `06:00 UTC` + `workflow_dispatch` (configurable `upstream_branch`, default `16-dev`).
- **Mechanism**:
  1. Checks out `openclaw-main` with `fetch-depth: 0` and `submodules: true`.
  2. Adds/updates `upstream` remote (`https://github.com/LawnchairLauncher/lawnchair.git`) and counts `HEAD..upstream/<branch>`.
  3. If ahead > 0, creates `sync/upstream-<branch>-YYYYMMDD`, merges `upstream/<branch>`, syncs `platform_frameworks_libs_systemui`, pushes with `--force-with-lease`, and opens/updates a PR against `openclaw-main`.
  4. On merge conflicts, prints conflicting filenames, aborts the merge cleanly, and fails the job.
- **Health**: Workflow is sound and needs no rewrite.
- **Known Operational Caveat**: PRs created with `secrets.GITHUB_TOKEN` do not automatically trigger `pull_request` workflows (`openclaw-ci.yml`) due to GitHub Actions loop prevention. When a weekly sync PR opens, either close & reopen the PR, trigger `OpenClaw CI` manually via `workflow_dispatch`, or switch the PR step to a dedicated GitHub App token if hands-free CI is desired.

## 3. Thin-Fork Guardrails

1. **Keep feature logic in `:openclaw-core`**: Never place business logic, networking, auth, or Compose screens inside `lawnchair/`. Only thin adapter/registration hooks belong in `lawnchair/`.
2. **Prefer additive files over editing upstream files**: New providers (e.g., `OpenClawSearchProvider.kt`, `OpenClawSmartspaceProvider.kt`, `OpenClawOverlayManager.kt`) must live in their own files with minimal 1–5 line registration hooks in upstream files.
3. **Avoid deleting or refactoring upstream code**: Keep deletions near zero so `git merge upstream/16-dev` auto-resolves cleanly.
4. **Flavor isolation**: Keep OpenClaw branding, manifests, icons, and strings in the `openclaw/` product flavor source set rather than overwriting `lawnchair/res/`.
5. **Manual conflict resolution runbook**:
   ```bash
   git fetch upstream 16-dev
   git checkout -b sync/upstream-16-dev-$(date -u +%Y%m%d) openclaw-main
   git merge upstream/16-dev
   # Resolve any conflicts in the 17 modified files above, then:
   git submodule sync --recursive && git submodule update --init --recursive
   ./gradlew :openclaw-core:testDebugUnitTest assembleLawnWithQuickstepOpenclawDebug
   ```
