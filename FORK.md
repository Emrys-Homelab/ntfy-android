# Homelab fork of ntfy-android

This is the homelab cluster's fork of the ntfy Android client,
[binwiederhier/ntfy-android](https://github.com/binwiederhier/ntfy-android), published in full so
that a clone reproduces the APK served at `notify.emrys.dev/dl/`.

| | |
| --- | --- |
| Upstream | [`binwiederhier/ntfy-android`](https://github.com/binwiederhier/ntfy-android) |
| Base | tag `v1.25.2`, commit `51730a0f06cebfad59f1b7bc0cb6d5c47082b032` |
| Fork branch | `homelab` — 7 code commits |
| Patches | [`patches/`](patches/) — one file per commit |
| Series of record | [`MyrddinE/homelab`](https://github.com/MyrddinE/homelab), `patches/notify-android/` |
| Artefact | `ntfy-android-1.25.2-homelab.3.apk`, sha256 `a5d0f1b456623de774bb09e506222be0da8f1b52c21eea188eaef650d19d7511` |
| Pinned in | `MyrddinE/backup`, `gitops/apps/notify/dl-index.yaml` |

## Why

The client half of the notify fork. The server cannot infer a read, so the client reports one; and
the fork gives the app its own identity so it installs beside the official client:

| Patch | Change |
| --- | --- |
| `0001-app-install-alongside-ntfy-as-dev.emrys.ntfy.patch` | `applicationId` → `dev.emrys.ntfy`, launcher label, deep-link scheme, the three broadcast actions |
| `0002-ack-report-reads-to-the-message-registry.patch` | `AckService` and its four read hooks — `POST /v1/messages/<topic>/<identity>/ack` |
| `0003-build-sign-releases-from-local-signing.properties.patch` | opt-in release `signingConfig` from a gitignored `signing.properties`; upstream behaviour unchanged without it |
| `0004-reply-post-typed-text-to-the-action-url.patch` | `ReplyService`: POST typed text to the action's URL with the subscription's transport and headers |
| `0005-reply-render-the-button-and-the-dialog.patch` | `ReplyActivity`, the `reply` branch in `NotificationService`, the detail-list branch, `ACTION_REPLY` |
| `0006-build-versioncode-64-for-the-reply-build.patch` | `versionCode` 63 → 64, so `homelab.2` installs over `homelab.1` |
| `0007-dismiss-keep-notification-and-list-in-step.patch` | the bridge's `alert-<fingerprint>` tag and `AlertSync`: a dismissed notification clears its list entry, an opened or removed entry cancels its notification. `versionCode` 65 |

Both calls are proven server-side; no on-device run of the reply path has been recorded yet, and
the 0007 gestures have not been watched on a screen either (there is no device or emulator here).
The read report on a dismissal is unchanged: 0007 adds local list state, not a server call.

## Branches

| Branch | What it is |
| --- | --- |
| `main` | upstream `v1.25.2` plus **one documentation commit** (this file, `patches/`, and a one-line banner in `README.md`). No code changes. |
| `homelab` | the fork: the seven code commits the patch series carries, plus the README rewrite commit. |

`main` is the **fork point**, not a live mirror of upstream `main`. Fast-forward it from upstream
when the fork is rebased.

## Reproduce

```sh
git clone https://github.com/Emrys-Homelab/ntfy-android.git
cd ntfy-android && git checkout main
git am patches/*.patch        # the fork's code; `homelab` also carries the README rewrite
```

## Build and where it is pinned

Built in the `ntfy-android` dev environment — Gradle 9.2.1, AGP 9.0.0, Kotlin 2.2, JDK 21 (Temurin
21.0.13.1+2), Android SDK 36, from the `dev-java` image built out of `homelab`,
`scripts/dev/languages/java.yml`. The release is signed from a gitignored `signing.properties`; the
keystore is `MyrddinE/backup`, `keys/ntfy-android-signing.sops.yaml`, because Android refuses an
update signed by a different key. No keystore or password is in this repository.

Three APKs were built from this series: `homelab.1` after commits 1-3, `homelab.2` after commits
1-6, `homelab.3` after all seven. The published files and the version they pin are listed in
`MyrddinE/backup`, `gitops/apps/notify/dl-index.yaml`; the current artefact is served from the
`notify-dl` volume at <https://notify.emrys.dev/dl/ntfy-android-1.25.2-homelab.3.apk>.

## Convention

Forks in this cluster are published under the `Emrys-Homelab` account, on branch `homelab`, with the
patch series in `patches/` and the deployed artefact pinned in `MyrddinE/backup`. The written rule is
`MyrddinE/homelab`, `docs/forks.md`. **A fork is not finished until it is pushed.**
