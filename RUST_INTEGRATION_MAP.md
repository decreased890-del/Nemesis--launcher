# Rust Edition — Integration Map & v0.9.3 Re-target Plan

This document maps **everything** that was changed / added / fixed to embed the
**Rust client** (the `starling-client/starling` engine) inside **Nemesis Launcher**,
so that the *old* upstream pin can be replaced with **Starling v0.9.3** and the same
work carried forward.

---

## 1. How the Rust edition is built today (the "old rust")

The Rust client is **not** vendored in this repo. It is pulled and patched at CI time:

`.github/workflows/android.yml`
```
STARLING_COMMIT = "7a34d592d5da792abe8a003eaab564f2711a83fb"   # <-- THE OLD RUST PIN
...
- checkout starling-client/starling (ref: preview-2026.12.05, depth 1)
- git -C starling checkout "$STARLING_COMMIT"
- python3 rust-client/apply_rust_patches.py starling --version ... --version-code ...
- build_apk.py --abi <abi> --profile quick --export-embed-dir ../embed-rust
```

So "the old rust" = that pinned commit. **The patcher** (`rust-client/apply_rust_patches.py`,
3718 lines, 24 `patch_*` functions) rewrites that checkout into the branded, launcher-embedded
client `com.nemesis.rust` ("Rust"). The `--export-embed-dir` argument is itself **added by our
patcher** (see `patch_build_apk`): it makes `build_apk.py` dump the native `.so` libs + assets
into `embed-rust/jniLibs/<abi>/` + `embed-rust/assets/`, which the Android app consumes as
resource directories.

There are **two halves** to every change:
- **Half A — engine patches** (`apply_rust_patches.py`): edits the Rust source of starling.
- **Half B — Android glue** (`git.artdeell.nemesis.rust` + `io.github.juanluci.starling`): Java
  that launches the engine, syncs accounts/capes/controls, and draws the in-launcher Rust
  settings UI. This half talks to Half A through a **stable JNI + filename contract** that the
  patcher itself establishes, so it mostly carries over unchanged.

---

## 2. The target ("this one"): Starling v0.9.3

- Tag `v0.9.3`, commit **`e8f7d1528fd3384287110e52b62f770e0bae0df6`** (released 2026-12-17).
- It is a *point release* ("fixes for 0.9.2"), so code drift from the old pin is probably
  moderate — **but** its changelog overlaps heavily with our touch-control and preparer patches,
  which raises re-anchor risk (see §5).

Upstream 0.9.3 changes that matter to us:
| 0.9.3 upstream change | Relation to our patches |
| --- | --- |
| Imported layouts (Zalith/Mojo/Pojav) keep colours/joystick/label, **"hold up to 64 buttons"**, stay after Options closes | Overlaps our `custom_buttons.truncate(32)->64` (§A4) and GoyControl default layout. **Likely already upstream → candidate to drop.** |
| Controllers: boat goes straight; server no longer sees sideways walk | Orthogonal to our `mouse.keyboard` / `sunrise.toggle.controls` hooks (§A4). Keep ours. |
| "Use and Attack on Toggle", right-button-as-Back mouse, F2 screenshot | Upstream features, not ours. No conflict. |
| PowerVR / Adreno 600 / Vulkan / heavy-shader-pack fixes | We have no equivalent patch; no conflict. |
| **"Preparing the game keeps going in the background"** | Conceptually overlaps our headless preparer (§A7). High chance `preparer.rs`/`worker.rs` shifted. |
| Native mods **self-update**; mods with own modules compile | Overlaps our `patch_updates` redirect (§A3) and control-ui always-toggle (§A4). High chance `starling_releases.rs`/`update_offer.rs` shifted. |

---

## 3. PART A — Engine patches (`apply_rust_patches.py`)

Run order is the `main()` order below. **Re-target status** = how it will fare against v0.9.3.

| # | Function | Primary files touched | What it does | Re-target risk |
| --- | --- | --- | --- | --- |
| 1 | `patch_build_apk` | `packaging/android/build_apk.py` | `io.github.juanluci.starling`→`com.nemesis.rust`, label "Rust", APK name `rust-*`, **adds `--export-embed-dir`** + reorders link/dex/build-launchers | **MED** — build_apk.py is version-sensitive; the export block is custom |
| 2 | `patch_branding` | `packaging/android/res/values/{diagnostics,folders}.xml`, `LauncherActivity.java`, `StarlingActivity.java`, `WorkService.java`, `NativeMods.java` | "Starling"→"Rust" / "STARLING"→"RUST" / "NEMESIS RUST EDITION"; dev/preview names | **LOW–MED** — string literals usually stable |
| 3 | `patch_updates` | `crates/sunrise-client/src/starling_releases.rs`, `crates/sunrise-client-gameplay/src/game/starling/update_offer.rs` | Redirects update checks to `decreased890-del/Nemesis-launcher` `rust-latest`; `update_for_abi` parses `rust-*.apk`; "Starling"→"Rust" in prompts | **HIGH** — 0.9.3 reworked update/native-mod logic |
| 4 | `patch_touch_controls` *(1b cap hunk now version-aware; see §8)* | `crates/sunrise-client-render/src/android_controls/{custom,layout,editor}.rs`, `crates/sunrise-client/src/android_control_ui.rs`, `.../game/starling/mobile_controls/mod.rs` | Hooks `mouse.keyboard` + `sunrise/horizon.toggle.controls`; `width_ratio` clamp; **`truncate(32)->64`**; Move hidden when disabled; always-toggle visibility; **GoyControl default → Java-launcher buttons**; `load_from` default; no virtual mouse in 3D; `ha_launcher` seeds `default_goycontrol()` | **HIGH** — exactly the files 0.9.3 reworked |
| 5 | `patch_direct_game_mode` | `crates/sunrise-client/src/ha_launcher/mod.rs`, `.../game/starling/setup/onboarding.rs`, `.../src/android.rs`, `.../android_controls.rs`, `mobile_controls/mod.rs` | `NEMESIS_DIRECT_GAME` env → skip launcher UI/onboarding, return to launcher, hide built-in controls when custom buttons present | **MED** |
| 6 | `patch_touch_profile_live` | `mobile_controls/mod.rs` | Re-read `nemesis-touch.json` at runtime on mtime change; draw custom buttons over the title screen | **HIGH** — same heavily-edited file |
| 7 | `patch_headless_preparer` | `crates/sunrise-prepare/src/java/starling.rs`, `crates/sunrise-client/src/{platform,preparer,android}.rs` | 64-bit JVM heap caps; `SUNRISE_NATIVE_LIB_DIR`; `unpack_kit` from disk; `progress_fraction`/`prepare_with_progress`; **headless prepare coordinator + JNI helpers** | **HIGH** — 0.9.3 changed preparation |
| 8 | `patch_prepare_watchdog` | `crates/sunrise-prepare/src/{java/starling,java,worker,lib}.rs`, `crates/sunrise-client/src/android.rs` | Exporter JVM watchdog (stall/timeout/cancel), isolated exports, "running Xm Ys" status | **MED–HIGH** |
| 9 | `patch_shared_folder_repair` | `crates/sunrise-client/src/android.rs` | If shared folder looks adopted but player files are still in app dir, copy missing files over (prevents lost worlds) | **MED** |
| 10 | `patch_connect_cancel_touch` | `mobile_controls/mod.rs` | ConnectScreen Cancel / ServerReconfig Disconnect take the menu touch path | **HIGH** |
| 11 | `patch_launcher_cape` | `crates/sunrise-client-gameplay/src/game/network/remote/status_client.rs`, `.../own_skin/wardrobe.rs` | `nemesis-cape.png` (written by launcher) drives the worn cape | **MED** |
| 12 | `patch_boot_splash` | `crates/sunrise-client-render/src/{boot_splash.rs,lib.rs,hud/atlas.rs,hud/atlas_pack.rs}`, `ui_theme.rs`, `android_control_theme.rs` + `boot_splash.png` | Minimalist boot splash (`boot_splash.png`) | **MED** |
| 13 | `patch_accounts_sync` | `crates/starling-account/src/lib.rs`, `crates/sunrise-client/src/accounts.rs` | Import synced accounts from `nemesis-accounts-sync.json` (written by Android side) into SealedStore | **MED** |
| 14 | _(removed)_ | — | Was a no-op (old horizon.rs fallback already gone upstream). Function and call deleted in the v0.9.3 re-target. | — |
| 15 | `patch_browse_label` | `pack_screen.rs`, `options_ui/layout.rs`, `mod_catalog.rs`, `shader_ui.rs` | "Catalog"→"Browse" (labels only; identifiers kept) | **LOW–MED** |
| 16 | `patch_scrollbar_smooth` | `crates/sunrise-client-render/src/{ui,graphics_style}.rs` | Flat, pixel-snapped scrollbar track/thumb | **LOW–MED** — small stable hunks |
| 17 | `patch_hotbar_touch_gestures` | `mobile_controls/mod.rs` | Hotbar tap-select, swipe-walk, hold-to-throw, double-tap swap-offhand | **VERY HIGH** — large insertions into the most-edited file |
| 18 | `patch_title_screen_cleanup` | `title/{preset_buttons,account}.rs`, `sunrise-perf-overlay/src/lib.rs`, `own_skin.rs`, `own_skin/wardrobe.rs`, `game_client.rs`, `touch/mod.rs` | Remove account chip, compact fps chip, Bedrock-style player preview (model + drag/button + constants) | **HIGH** — structural `replace_span` removals |
| 19 | `patch_extra_options_button` | `crates/sunrise-client/src/{platform,android}.rs`, `title/{preset_buttons,title}.rs`, `.../game/interface/screens.rs` | "EXTRA OPTIONS" button (title + pause menu) → launcher menu via JNI `openExtraOptions` | **MED** |
| 20 | `patch_options_main_page` | `crates/sunrise-client-render/src/options_ui/layout.rs` | Removes vanilla **Video** row (video lives in Nemesis settings); "Sunrise"→"Nemesis" label handled by §A21 | **LOW–MED** |
| 21 | `patch_rebrand_sunrise` | ~dozens of `.rs` + lang JSON (`assets/sunrise/lang`, `sunrise-official`, `sunrise-discord`, controllers) + review copies | Blanket "Sunrise"→"Nemesis" in **user-visible** literals/values only; carefully preserves identifiers, keys, URLs, wire protocol, attribution | **LOW** (bulk) but a few targeted `replace_exact` anchors could miss |
| 22 | `patch_rename_settings_keys` | whole tree (`.rs/.py/.java/.toml/.json/.gitignore`) | Bulk rename runtime file/key names: `sunrise-touch.json`→`nemesis-touch.json`, `-extras/-graphics/-pad/-keypad/-controller/-player/-bluemap/-appearance/-skins/-mods.txt`, `SunriseCollider`→`NemesisCollider`, etc. | **LOW** — pure text replace, no anchors |
| 23 | `patch_rename_mod_folders` | whole tree | Bulk rename `sunrise-mods`→`nemesis-mods`, `sunrise-native-mods`→`nemesis-native-mods` (registry URL preserved) | **LOW** |
| 24 | `patch_catalog_overhaul` | `crates/sunrise-client-gameplay/src/game/starling/mod_catalog.rs`, `native_builds.rs` | Full catalog UI redesign: left shelf rail, search + crimson "Done", two-column cards w/ monogram tiles, status caption, dimmed game behind | **VERY HIGH** — massive `replace_span` rewrite; upstream catalog changed in 0.9.3 |

### Risk concentration
`mobile_controls/mod.rs` alone is edited by **patches 4, 5, 6, 10, 17** — five of them. It is the
single most fragile file for the re-target, and 0.9.3 reworked touch controls. `catalog_overhaul`
(24) and `title_screen_cleanup` (18) are large structural rewrites that are very likely to need
re-derivation against 0.9.3. `headless_preparer` (7) + `prepare_watchdog` (8) + `updates` (3)
touch the preparer/update internals that 0.9.3 changed ("background preparation", "native mod
self-update").

---

## 4. PART B — Android glue (carries over mostly unchanged)

These are **Java**, independent of the Rust source anchors. They talk to Half A via the JNI
methods + filenames the patcher introduces, so the contract moves with the patcher.

### `git.artdeell.nemesis.rust` (the launcher's Rust manager)
| File | Lines | Role |
| --- | --- | --- |
| `RustClientManager.java` | 787 | Core: triggers silent file prep via `RustPrepareService`, launches `GameActivity` straight into gameplay, manages "Rust state" broadcasts |
| `RustConfigStore.java` | 594 | Reads/writes the engine's settings files (`nemesis-*.txt/json` — the names from §A22) |
| `JavaControlsConverter.java` | 622 | Converts Java-launcher control layouts ↔ Rust touch JSON (`nemesis-touch.json`) |
| `RustSettingsBaseFragment.java` | 202 | Base for the in-launcher Rust settings pages |
| `RustSettingsControlsFragment.java` | 339 | Touch-controls settings mapping |
| `RustSettingsVideoFragment.java` | 215 | **Video** settings (Sodium-style) — corresponds to §A20 removing the in-game Video row |
| `RustSettingsLauncherFragment.java` | 122 | Launcher/integration settings |
| `RustSettingsDiagnosticsFragment.java` | 41 | Diagnostics page |
| `RustSettingsExperimentalFragment.java` | 43 | Experimental toggles |
| `RustAccountSync.java` | 116 | Writes `nemesis-accounts-sync.json` consumed by §A13 |
| `NemesisUpdateChecker.java` | 181 | Checks `decreased890-del/Nemesis-launcher` **`preview`** tag for *launcher* updates (separate from §A3's Rust update redirect) |
| `LegacyNameMigration.java` | 97 | Migrates old `sunrise-*` filenames → `nemesis-*` (pairs with §A22/§A23) |
| `RustInstallResultReceiver.java` | 42 | Broadcast receiver for install completion |

### `io.github.juanluci.starling` (the engine's own Android shell, augmented)
| File | Lines | Role |
| --- | --- | --- |
| `StarlingActivity.java` | 1257 | Main activity; hosts `openExtraOptions` (JNI target of §A19) |
| `RustPrepareService.java` | 270 | Headless preparer service; native methods **added by §A7** (`nativeStartPrepare`/`nativePollPrepare`/`nativeCancelPrepare`) |
| `GameActivity.java` | 4 | `NativeActivity` entry (func `starling_on_create`) |
| `LauncherActivity.java` | 340 | File hand-off / launch |
| `WorkService.java` | 117 | Notification worker ("Rust at work") |
| `NativeMods.java` | 182 | Native-mod install/run (branded in §A2) |
| `DiagnosticsActivity.java` | 342 | Diagnostics UI |
| `GameFolder.java` / `GameFolderProvider.java` | 285 / 236 | Game-folder resolution (moved to `nemesis-mods` per §A23) |
| `SunriseImport.java` | 271 | Import flow |
| `TextMirror.java` | 336 | Log/text mirror |
| `DisplayPreferences.java` | 170 | Display prefs |
| `UpdateProvider.java` | 90 | Update content provider |
| `StartupRecovery.java` | 49 | Recovery entry |

### Overlays / fragments / services
`overlay/RustAllScreens.java`, `overlay/RustOverlayHost.java`, `overlay/ExtraOptionsActivity.java`
(the translucent `ExtraOptions` window — see `starling_resources.xml`), `fragments/RustContentFragment.java`
(614), `services/RustRecordingService.java`, plus in-game-overlay variants. These reference the
renamed resources (`@style/Starling.Game`, `@style/ExtraOptions`, `starling_resources.xml`) and the
`com.nemesis.rust` / `io.github.juanluci.starling` packages declared in `AndroidManifest.xml`.

**Port assessment:** Part B is low-risk for the re-target *as long as* (a) the engine's public
Java surface (`GameActivity` signature, `RustPrepareService` native contract, `openExtraOptions`)
is unchanged, and (b) the `--export-embed-dir` arg (§A1) still exists so `embed-rust/` is produced.
Both are owned by our patcher, so they travel together — but must be re-verified after anchoring.

---

## 5. Replacement procedure (old rust → v0.9.3)

1. **Pin the new version.** In `.github/workflows/android.yml`:
   - `STARLING_COMMIT = "e8f7d1528fd3384287110e52b62f770e0bae0df6"`
   - (optionally) change `ref: preview-2026.12.05` → `ref: v0.9.3` with `fetch-depth: 1`.
2. **Reproduce CI locally:** `git clone --depth 1 --branch v0.9.3 https://github.com/starling-client/starling starling`.
3. **Run the patcher and collect breakages:** `python3 rust-client/apply_rust_patches.py starling --version 0.9.3.x --version-code N`.
   `replace_exact` raises `Expected snippet not found` on the first bad anchor — capture each.
4. **Re-anchor every failure** against v0.9.3's actual source: update the old/new strings in
   `apply_rust_patches.py`. Expect the most breaks in §A4/§A6/§A10/§A17 (`mobile_controls/mod.rs`),
   §A24 (`mod_catalog.rs`), §A18 (`title`/`own_skin`), §A7/§A8 (preparer), §A3 (updates).
5. **Verify the export contract:** confirm `--export-embed-dir` is still emitted by §A1 and that
   `embed-rust/jniLibs/<abi>/` + `embed-rust/assets/` are produced (the Android app depends on them).
6. **Build & smoke-test** per ABI; confirm JNI symbols (`Java_io_github_juanluci_starling_RustPrepareService_*`,
   `Java_git_artdeell_nemesis_rust_RustClientManager_nativePortJavaMod`) resolve and Part B compiles.

---

## 6. What to drop / simplify once on v0.9.3

- **§A4 `truncate(32)->64`**: DONE. v0.9.3 already has `MOST_CUSTOM_BUTTONS = 64`; the hunk is now
  conditional (applies only if the old literal exists, otherwise asserts upstream cap >= 64).
- **§A14 `patch_starling_catalog`**: DONE. Removed (was a no-op).
- Everything else is additive (branding, embedding, launcher contract) and is **kept**.

## 7. Open questions (status)

- Old pin reachable from v0.9.3? **Moot**: the swap pins `e8f7d1528fd3384287110e52b62f770e0bae0df6`
  directly (the `v0.9.3` tag resolves to that commit).
- Rust update redirect (§A3, `rust-latest`) vs. launcher `preview` tag (§B): **unchanged**, still open
  as a product decision; the swap does not touch it.
- CI ABI flags (`-C prefer-dynamic` on arm64 only): **unchanged** in the workflow; still needs a CI run to confirm.

## 8. Re-target results (v0.9.3) — verified

**Source:** `starling-client/starling` tag `v0.9.3` = `e8f7d1528fd3384287110e52b62f770e0bae0df6` (18,619 files).

**Patcher run:** `python3 rust-client/apply_rust_patches.py <checkout> --version 0.9.3.1 --version-code 101`
exits 0 on a clean v0.9.3 tree. Each patch was also run in order on one tree and in isolation on
fresh copies. Isolated runs flag a few extra failures, but these are ordering artifacts: several
hunks anchor on text that an earlier patch in the sequence creates (e.g. `hotbar_touch_gestures` needs
the `NEMESIS_DIRECT_GAME` guard from `direct_game_mode`).

**Real anchor breaks found and fixed** (all in `patch_touch_controls` and `patch_boot_splash`):

| Where | Upstream v0.9.3 change | Fix in `apply_rust_patches.py` |
| --- | --- | --- |
| `layout.rs` cap | `MOST_CUSTOM_BUTTONS = 64` already present; `truncate(32)` gone | Hunk applies only if the old literal exists; otherwise asserts upstream cap >= 64 |
| `android_control_ui.rs` GoyControl label | `fg_col` call wrapped over several lines and uses `p.label_color(text_c)` | Anchor + replacement rewritten for the new form (keeps `btn_hud_scale`) |
| `layout.rs` `default_goycontrol` | `MOST_CUSTOM_BUTTONS` inserted between the doc comment and the fn | Anchor starts at the fn header (body unchanged) |
| `hud/atlas.rs` `boot()` | Atlas is now 2048x1536, `text_rows = 1024`, glyph rows 1033..1536 | Atlas grows to 2048x2048; splash band = rows 1536..2048 (half-res splash 688x384 fits); glyph region stays 503 rows like upstream |

**Dropped:** `patch_starling_catalog` (no-op, #14).

**Post-patch checks (all pass):** every patch marker is present in the patched tree (`default_java_launcher_buttons`,
`btn_hud_scale`, `has_always_toggle`, `splash_top = 1536`, `glyph_rows`, `pub mod boot_splash`, `NEMESIS_DIRECT_GAME`,
`nemesis-accounts-sync.json`, `--export-embed-dir`, `MOST_CUSTOM_BUTTONS: usize = 64`). The `sunrise-touch.json`,
`SunriseCollider`, and `sunrise.shader_pack_key` renames have no leftover hits. The remaining `sunrise-mods` hits
are the kept registry URLs and attribution text.

**Android glue vs. v0.9.3 (Part B):** JNI symbols and signatures match: `RustPrepareService.nativeStartPrepare/
nativePollPrepare/nativeCancelPrepare` (static), `DiagnosticsActivity.makeReport` (instance),
`RustClientManager.nativePortJavaMod(String,String)`, and `StarlingActivity.nativeDocumentResult`. The launcher's
`nemesis-*` file names are present in the engine, except `nemesis-skin.png` (see below). Part B itself is unchanged.

**Workflow (`.github/workflows/android.yml`):** `STARLING_COMMIT` = `e8f7d1528fd3384287110e52b62f770e0bae0df6`;
checkout `ref` = `v0.9.3`; `RUST_VERSION` = `0.9.3.${run_number}` (was `0.9.0.…`).

**NOT verified here:** the sandbox has no Rust toolchain, no Java/Android SDK, and crates.io is not on the
allowed host list. So the engine has not been compiled and the APK not built. The CI `build-rust-libs` job is the
compile gate.

**Known pre-existing gaps (not introduced by this swap):**
- `git.artdeell.nemesis.skins.SkinApplier.RUST_SKIN_FILE = "nemesis-skin.png"` is not referenced by the v0.9.3
  engine or the patcher. Needs a decision on whether the engine should read it.
- Patch 2 (branding) does not cover every user-visible "Starling" string. For example
  `crates/sunrise-client-gameplay/src/game/starling/files_offer.rs` shows "…in a Starling folder…".
- `CAPE_FIX.md` still cites the old pin `7a34d592…` as the verified commit. It is left as a historical record.
