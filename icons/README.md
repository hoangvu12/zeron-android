# Imported Android icon sources

Files in this directory are **committed sources** for the
`zeron-android-assets` generator (`cargo run --locked -p
zeron-android-assets`); outputs land under `app/build/generated/` and never
in git. The launcher icon is not generated: `res/drawable/ic_launcher_foreground.xml`
is a copy of Zeron's (upstream 2a2212c70).

| Path | Origin | License |
|---|---|---|
| `tab-chat.svg`, `tab-settings.svg` | iOS tab glyphs, `apps/ios/Zeron/Assets.xcassets/TabIcons/` at upstream `zeronsh/zeron` sha `edb23db4b409df035808e38c44180d1c7a2d2d7e` | MIT (upstream) |
| `file-icons-dark/*-dark.svg` (198) | iOS dark-appearance variants, `apps/ios/Zeron/Assets.xcassets/FileIcons/` at the same sha | MIT (upstream); art from vscode-symbols |
| `github-mark.svg` | A copy of Zeron's `assets/icons/github-mark.svg` (the generator skips `*-mark.svg` line icons, which are painted from paths; Cloud's GitHub rows tint this one as an icon, #51) | GitHub's mark, as upstream uses it |
| `zeron.svg` | A copy of Zeron's `apps/android/icons/zeron.svg` at upstream 2a2212c70 (the 780 × 780 app-icon mark, za: `zi_zeron`; the generator skips `assets/icons/zeron-logo.svg`), with `width`/`height` added so the drawable is 24 dp: the notification icon and the welcome mark | Zeron |

The light file/folder icons and the line icons are **not** imported: they
already live in `assets/{icons,file-icons}/` and the generator
reads them there. Dark-variant provenance and the vscode-symbols license
live in `assets/file-icons/LICENSE.symbols`, copied into the APK
at `assets/licenses/vscode-symbols-LICENSE.txt`.

## Solar Icons

`tray`, `tray-arrow-up`, `tray-arrow-up-fill`, `archivebox-fill`,
`folder-fill`, `folder-badge-plus`, `folder-badge-gear`, `clipboard`,
`check-circle`, `check-circle-fill`, `check-square-fill`,
`arrow-up-circle-fill`, `xmark-circle-fill`, `stop-circle`,
`exclamation-circle`, `speedometer`, `gallery`, `gallery-stack`, `camera`,
`link`, `layers`, `share`, `line-3-horizontal`, `user-circle` are [Solar
Icons](https://www.figma.com/community/file/1166834396438034778) by 480
Design (CC BY 4.0,
https://creativecommons.org/licenses/by/4.0/), unmodified except for
removing `width`/`height`. `pin-fill`, `pin-slash`, `square`, `circle-half`,
`text-cursor`, `arrow-turn-down-right`, `arrow-turn-left-up`,
`arrow-left-arrow-right`, `bubble-left-and-bubble-right`, `cpu`, `creditcard`, `lock`, `book-closed`, `arrow-up-right-square`, `iphone-arrow-forward`, and #61's voice glyphs
`waveform`, `ear`, `person-wave`, and the terminal menu's `textformat-size-smaller`,
`textformat-size-larger`, `clear`, the delegated subagent's `shield-check` and the split's `sidebar-left` are drawn for Zeron in the Solar Linear style (24
grid, stroke 1.5, round caps). `bubble-left` is Solar's `chat-round-line`
without its two text lines; `danger-triangle-fill` is Solar's
`danger-triangle` outline filled, with the exclamation mark knocked out
(both modified, CC BY 4.0).
