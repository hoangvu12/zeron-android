# zeron-android

An Android client for [Zeron](https://github.com/zeronsh/zeron): a 1:1 port of
Zeron's iPhone app, on Zeron's own Rust mobile core.

- **UI**: Kotlin + Jetpack Compose with custom Canvas painting, carried over from
  the Roboco Android app (`hoangvu12/roboco` `apps/android` at `28f5f53f1`),
  which was itself a 1:1 port of Zeron iOS as of upstream `edb23db4`.
- **Core**: `zeron/crates/mobile` (UniFFI, `uniffi.zeron_core`) — the same
  library Zeron's iOS and Android apps link. Rust lays out the transcript;
  Kotlin paints it at Rust coordinates with the same Geist font bytes.
- **Look and behaviour**: current `zeron/apps/ios`. `zeron/apps/android` is a
  reference for how the core is wired on Android, not for its look.
- **Application id**: `sh.zeron.android` — it replaces the official Zeron
  Android app on a device (uninstall that one first: different signing keys).

## Layout

```
zeron/        git submodule: zeronsh/zeron, pinned to a release tag (v0.3.23)
core-patches/ patches applied to zeron/ before the core is built (see below)
app/          the Android app
buildSrc/     Gradle helpers (prebuilt-core import, assets, fonts, chimes, licences)
tools/        android-assets: SVG → VectorDrawable / PNG (vendored from Roboco)
docs/port/    the iOS → Android gap audits that drive the port
.github/      CI: builds the core and the APK (nothing builds locally)
```

## Building

Builds run on GitHub Actions; no Android SDK is needed locally.

- `Core` workflow: applies `core-patches/` to `zeron/`, then builds
  `zeron-mobile` for `arm64-v8a` with cargo-ndk, a Linux host build for JVM
  tests, and the Kotlin bindings into `core-out/`. Cached per `zeron/` commit
  and the patches' contents, so it only rebuilds when either changes; it runs
  on its own only when `zeron/` or `core-patches/` changes.
- `App` workflow: takes `core-out/` from the Core workflow, builds the debug
  APK with `-PzeronCoreDir=core-out` (or `ZERON_CORE_DIR`) and uploads it as
  an artifact, signed with the shared test key so builds install over each
  other.

## Updating Zeron

```sh
git -C zeron fetch --tags && git -C zeron checkout vX.Y.Z
git add zeron && git commit -m "Zeron vX.Y.Z"
```

Keep the pin at the version your desktop Zeron runs so the phone and the
engines speak the same protocol. After a bump, check the core patches still
apply: `bash scripts/core-patches.sh --check`.

To build a core yourself (NDK, cargo-ndk and the `aarch64-linux-android`
target), `bash scripts/build-core.sh core-out` does what the Core workflow
does; pass `-PzeronCoreDir=core-out` to Gradle.

## Core patches

The submodule stays on an upstream tag. `core-patches/*.patch` are applied to
its working tree, in name order, before every core build
(`scripts/core-patches.sh`, run by `core.yml` and `scripts/build-core.sh`), and
their contents are part of the core cache key. `git -C zeron status` shows them
as local changes; `bash scripts/core-patches.sh --revert` takes them back out.

- `0001-auto-access-wire.patch`: Auto access mode as the Zeron v3
  nightly's engines put it on the wire. Upstream's Auto (`AccessMode::Auto`)
  goes as `access: "supervised"` plus `autoAccess: true` there, so engines
  from before Auto can still read it (nightly
  `patches/0020-auto-mode-old-peers.patch`). The patch is that patch's
  `crates/proto` part (`access_wire.rs` and the serde attributes on
  `ChatConfig` and `RunRequest`), plus a `crates/mobile` test. Without it
  the phone reads an Auto chat as Supervised and writes Supervised back
  with any model or reasoning change.

  To refresh it from `hoangvu12/zeron-nightly`:

  ```sh
  bash scripts/core-patches.sh --revert            # zeron/ back to the tag
  git -C ../zeron-nightly show origin/main:patches/0020-auto-mode-old-peers.patch \
    | git -C zeron apply --include='crates/proto/*'
  # keep the header paragraph and the crates/mobile test from the old patch
  (cd zeron && cargo test -p zeron-proto access_wire && cargo test -p zeron-mobile --lib auto_access)
  ```

  If it no longer applies after a pin bump, apply the old patch to the old
  tag, then rebase that change onto the new one in `zeron/` by hand.

- `0002-compaction-divider.patch`: compaction dividers. Nightly
  `patches/0030-compact-idle-chats.patch`'s `crates/doc` part (the
  `compaction` message part and its doc fields) and `crates/mcp`'s
  skipping it, plus `crates/mobile` rows that draw it as the desktop does
  ("Compacting 240k tokens…", then "Compacted 240k → 18k tokens", which
  opens the summary) and hide a bare `/compact` prompt. Without it a
  compaction reads as an empty text part.
- `0003-queue-steer.patch`: Steer on a queued row. Nightly
  `patches/0050-mid-turn-messages-after-tools.patch`'s `crates/doc` and
  `crates/rpc` parts (`steerAtToolBoundary`, the `Delivering` gate,
  `SetQueuedMessageSteer`) and the catalog's `deliversAtToolBoundary`;
  `crates/client`/`crates/mobile` expose them, and a row's primary action
  marks or unmarks it while such a turn runs. `crates/engine` only gets
  the new gate in its matches. Without it a row being delivered reads as
  "Needs review".
- `0004-lost-sends-failed.patch`: the phone's side of the desktop-only
  nightly `0031-failed-sends-discard` and `0052-lost-sends-show-failed`. A
  row this device queued that leaves the queue with no copy in the
  transcript three seconds on shows failed; Retry queues it again,
  `discard_send` lets go of any failed send, and the transcript puts
  "Not delivered" with Retry and Discard under it.

  To refresh 0002 or 0003, take the same paths from the nightly patch the
  way 0001 does (`git apply --include=...`, keeping only the hunks named
  above), then carry the `crates/mobile` and `crates/client` changes from
  the old patch. Each patch's tests:

  ```sh
  (cd zeron && cargo test -p zeron-mobile --lib compaction \
     && cargo test -p zeron-client --test demo steer_marks \
     && cargo test -p zeron-client --lib let_go \
     && cargo test -p zeron-mobile --lib failed_send)
  ```

  A later patch's hunks stay a few lines away from an earlier one's, so
  `core-patches.sh` can still tell each one is applied.

## License

MIT, like both upstreams (see `LICENSE`).
