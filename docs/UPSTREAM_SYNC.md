# OpenClaw Lawnchair upstream sync

The launcher ships from `aaronzeitlin/openclaw-lawnchair` on **openclaw-main**.
The fork's GitHub default branch is `16-dev`, and GitHub CLI can select the
upstream Lawnchair repository. Specify the fork and base when opening a PR.

## Check the fork footprint

The fork started at Lawnchair `v16.0.0-beta1.0` (`e4b8835`). After fetching the
fork, inspect current changes and the upstream files affected by the fork.

```bash
git diff --shortstat e4b8835..origin/openclaw-main
git diff --numstat --diff-filter=M e4b8835..origin/openclaw-main
```

## Thin-Fork Guardrails

1. **Keep feature logic in `:openclaw-core`**: Never place business logic, networking, auth, or Compose screens inside `lawnchair/`. Only thin adapter/registration hooks belong in `lawnchair/`.
2. **Prefer additive files over editing upstream files**: New providers (e.g., `OpenClawSearchProvider.kt`, `OpenClawSmartspaceProvider.kt`, `OpenClawOverlayManager.kt`) must live in their own files with minimal 1–5 line registration hooks in upstream files.
3. **Avoid deleting or refactoring upstream code**: Keep deletions near zero so `git merge upstream/16-dev` auto-resolves cleanly.
4. **Flavor isolation**: Keep OpenClaw branding, manifests, icons, and strings in the `openclaw/` product flavor source set rather than overwriting `lawnchair/res/`.

## Sync and check a branch

`.github/workflows/upstream-sync.yml` declares a Monday 06:00 UTC schedule and
manual dispatch on `openclaw-main`. The workflow is absent from the fork's
default branch and from its registered workflows. Use the manual route until
a sync PR is available. PRs created with `GITHUB_TOKEN` may lack pull request
checks. Confirm that CI ran on the reviewed revision.

From a clean checkout with `origin` pointing to the fork and `upstream` to
`LawnchairLauncher/lawnchair`, use JDK 21 and the Android SDK.

```bash
git fetch origin refs/heads/openclaw-main:refs/remotes/origin/openclaw-main
git fetch upstream refs/heads/16-dev:refs/remotes/upstream/16-dev
git switch --no-track -c "sync/upstream-16-dev-$(date -u +%Y%m%d)" origin/openclaw-main
git merge upstream/16-dev
```

Resolve conflicts and finish the merge before continuing. Match the
submodule to the merged revision, then run both unit test suites. OpenClaw CI
runs the core suite in its unit test job and the launcher integration
suite in its APK build job. The latter checks packaging before upload.

```bash
git submodule sync --recursive
git submodule update --init --recursive
./gradlew :openclaw-core:testDebugUnitTest :testLawnWithQuickstepOpenclawDebugUnitTest \
  spotlessCheck licensee assembleLawnWithQuickstepOpenclawDebug &&
  scripts/test-publish-update.sh &&
  scripts/test-glance-apk.sh build/outputs/apk/lawnWithQuickstepOpenclaw/debug/*.apk
```

The APK check needs one file. If older builds are present, pass the path
of the APK just built.

Push the validated branch to the fork and open a PR with
`gh pr create --repo aaronzeitlin/openclaw-lawnchair --base openclaw-main --head "$(git branch --show-current)"`.

## Verify a local release

Run `scripts/test-publish-update.sh` for an offline packaging check.
Use `scripts/publish-update.sh --dist` to build the release APK and OTA manifest
in `dist/` without publishing. Omitting the mode publishes to the household feed.
Set `ANDROID_HOME` to an SDK with Build Tools and use Python 3. The script
requires one APK in the selected build directory. It checks the package for
the selected build type and reads the APK's version code and name with `aapt2`.
GitHub release tags still use the Gradle major version and short commit hash.

Check the merged At a Glance layouts and settings branding with
`scripts/test-glance-apk.sh dist/openclaw-launcher-debug.apk`.

Before publishing, compare `dist/update.json` with the APK's version and SHA-256.
Confirm that the version code exceeds the current feed's and the signing
certificate matches the installed app. Gradle can fall back to debug signing
if the release configuration fails to load.
