# ntfy Android — homelab fork

This is the emrys.dev homelab's fork of the [ntfy Android app](https://github.com/binwiederhier/ntfy-android),
the client for the ntfy push server. It installs beside the official app and talks to the homelab's
message registry: it reports reads, can reply to an alert from the notification, and keeps a
notification and its list entry in step when one of them is dismissed.

**Upstream project: https://github.com/binwiederhier/ntfy-android**

Upstream documents the app itself; this README describes only the fork. The unedited upstream
README is preserved at
[README.upstream.md](https://github.com/Emrys-Homelab/ntfy-android/blob/main/README.upstream.md).

## What this fork changes

- **0001 — installs alongside ntfy.** `applicationId` becomes `dev.emrys.ntfy`, with its own
  launcher label, deep-link scheme and broadcast actions; the official `io.heckel.ntfy` app is
  untouched.
- **0002 — reports reads to the message registry.** An `AckService` posts
  `POST /v1/messages/<topic>/<identity>/ack` when a notification is tapped, swiped away, cleared by
  a `view` action, or when the detail list is closed.
- **0003 — release signing from `signing.properties`.** An opt-in `signingConfig` read from a
  gitignored file; upstream behaviour is unchanged when the file is absent.
- **0004 — posts replies.** `ReplyService` sends typed text to the action's `url` with the
  subscription's transport and the action's fixed headers.
- **0005 — renders the reply UI.** The reply button in the notification and detail list, and the
  dialog that composes the reply.
- **0006 — versionCode 64.** So `homelab.2` installs as an upgrade of `homelab.1`.
- **0007 — dismiss and the list stay in step.** The bridge tags every alert message
  `alert-<fingerprint>`; the firing and the resolved message of one alert share it. Swiping a
  notification away marks the matching list entry read and deleted; opening or removing an entry
  cancels its notification. Local only - the read report above is unchanged and no alert is
  silenced. `versionCode` 65, so `homelab.3` installs over `homelab.2`.
- **0008 — clearing one state clears the alert.** A critical that fired and then resolved is two
  rows under one `alert-` identity; removing either row now removes both, and the popup id is
  recomputed rather than read from `notificationId` (which `onPause()` zeroes). `versionCode` 66,
  so `homelab.4` installs over `homelab.3`.

## Branches

| Branch | What it is |
| --- | --- |
| `main` | upstream tag `v1.25.2` plus one documentation commit: this README, `README.upstream.md`, `FORK.md` and `patches/`. No code changes. |
| `homelab` | the fork: upstream `v1.25.2` plus the eight patches, and the same README. This is the branch to build. |

Base: upstream tag `v1.25.2`, commit `51730a0f06cebfad59f1b7bc0cb6d5c47082b032`.

## Build and deploy

The artefact is an APK, not a container image, so `~/homelab/scripts/build-image.sh` does not
apply. It is built from `homelab` with Gradle 9.2.1, AGP 9.0.0, Kotlin 2.2 and JDK 21 against
Android SDK 36, and signed with the homelab release key (kept in
`~/backup/keys/ntfy-android-signing.sops.yaml`; Android refuses an update signed by another key).

The published build is `ntfy-android-1.25.2-homelab.4.apk`, versionCode 66:

- download: <https://notify.emrys.dev/dl/ntfy-android-1.25.2-homelab.4.apk>
- sha256: `b619e5011bd15b38ccb66eb2e50b62b6a1878f190c425aebf9b8ccc920d11fa1`

`~/backup/gitops/apps/notify/dl-index.yaml` pins that file and its hash, and the APK is served
from the `notify-dl` volume. A new build means a new APK, a new hash, and a commit there.

## Patches

The series is in [`patches/`](https://github.com/Emrys-Homelab/ntfy-android/tree/main/patches),
one file per commit. Applying it to `main` reproduces the code on `homelab` (`main` also carries
the `FORK.md` and `patches/` this step uses):

```sh
git clone https://github.com/Emrys-Homelab/ntfy-android.git
cd ntfy-android
git checkout main
git am patches/*.patch
```

To rebase onto a newer upstream release:

```sh
git fetch https://github.com/binwiederhier/ntfy-android 'refs/tags/v*:refs/tags/v*'
git checkout -B rebase v1.26.0
git am -3 patches/*.patch          # resolve conflicts here
git format-patch v1.26.0..rebase -o patches/
```

Then point `homelab` at the rebased branch, rebuild `main` as the new tag plus a documentation
commit carrying `README.md`, `README.upstream.md`, `FORK.md` and the regenerated `patches/`,
rebuild and sign the APK, and update the hash in `~/backup`.

## Caveats

- It is a separate app (`dev.emrys.ntfy`): it installs **beside** the official client, with its own
  data, and is not an update of the Play Store or F-Droid build.
- Updates must be signed with the same homelab key; a build signed with a different key will not
  install over this one.
- The ack and reply calls are proven against the server, but **no on-device run of the reply path
  has been recorded**.
- It expects the server fork's `/v1/messages/…/ack` endpoint. Against stock ntfy the ack answers
  404 and is dropped quietly; the app still works, and a later update re-alerts instead of
  replacing the notification.

## Licence

Unchanged from upstream: **Apache-2.0**
([LICENSE](https://github.com/Emrys-Homelab/ntfy-android/blob/main/LICENSE)).
