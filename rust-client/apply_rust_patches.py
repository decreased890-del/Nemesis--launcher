#!/usr/bin/env python3
"""
Patches an upstream starling-client/starling checkout into the Rust-branded
Android client (`com.nemesis.rust`) with:
  1. "Rust" branding and com.nemesis.rust applicationId (decoupled from JNI class names).
  2. Independent signed update checks against decreased890-del/Nemesis-launcher. `rust-latest`.
  3. Java-launcher-style default touch controls (GoyControl D-pad cross + PRI/SEC/Sneak/Jump/top bar)
     and working `mouse.keyboard` dispatch in mobile_controls.
  4. Options > Main: the vanilla Video row is removed (video lives on the launcher's own Nemesis
     settings); the Sunrise Settings row reads Nemesis Settings.
"""

import argparse
import re
import shutil
from pathlib import Path


def replace_exact(path: Path, old: str, new: str, *, allow_missing: bool = False) -> None:
    text = path.read_text(encoding="utf-8")
    if old not in text:
        if allow_missing and new in text:
            return
        raise RuntimeError(f"Expected snippet not found in {path}:\n{old[:300]}")
    path.write_text(text.replace(old, new, 1), encoding="utf-8")


def replace_all(path: Path, old: str, new: str) -> None:
    text = path.read_text(encoding="utf-8")
    if old not in text:
        raise RuntimeError(f"Expected snippet not found in {path}: {old!r}")
    path.write_text(text.replace(old, new), encoding="utf-8")


def patch_build_apk(root: Path, version_name: str, version_code: int) -> None:
    p = root / "packaging/android/build_apk.py"
    replace_exact(
        p,
        'APPLICATION_ID = "io.github.juanluci.starling"\n'
        'LABEL = "Starling"',
        'APPLICATION_ID = "com.nemesis.rust"\n'
        'LABEL = "Rust"',
    )
    replace_exact(
        p,
        re.search(r'VERSION_NAME = "[^"]+"\nVERSION_CODE = \d+', p.read_text(encoding="utf-8")).group(0),
        f'VERSION_NAME = "{version_name}"\n'
        f'VERSION_CODE = {version_code}',
    )
    replace_exact(
        p,
        'apk = out / f"starling{kind}-{VERSION_NAME}-{args.abi}.apk"',
        'apk = out / f"rust{kind}-{VERSION_NAME}-{args.abi}.apk"',
    )
    replace_exact(
        p,
        '    parser.add_argument("--abi", choices=TARGETS, default=ABI, help="Android ABI (default: arm64-v8a)")\n'
        '    args = parser.parse_args()',
        '    parser.add_argument("--abi", choices=TARGETS, default=ABI, help="Android ABI (default: arm64-v8a)")\n'
        '    parser.add_argument(\n'
        '        "--export-embed-dir",\n'
        '        type=Path,\n'
        '        default=None,\n'
        '        help="Export native .so libraries and Starling assets into an Android project resource tree and stop",\n'
        '    )\n'
        '    args = parser.parse_args()',
    )
    replace_exact(
        p,
        '    link_resources(\n'
        '        tool(build_tools, "aapt2"), android_jar, out, assets(out, args.abi), variant, args.abi\n'
        '    )\n'
        '    dex = compile_java(build_tools, android_jar, out)\n'
        '    libraries = build_launchers(ndk, out, args.abi)\n'
        '    # Custom GPU drivers (libadrenotools): arm64-v8a only, beside the launchers.\n'
        '    libraries.update(build_adrenotools(ndk, out, args.abi))\n'
        '    libraries[library.name] = library\n'
        '    libraries.update(rust_dylibs(ndk, built, out))\n'
        '    if rust_dylib_build():\n'
        '        if "libemutls.so" not in libraries:\n'
        '            sys.exit("build_apk: no library of the game needs libemutls.so: its thread locals would have no runtime")\n'
        '        compiler_runtime_resolves(ndk, [library, *(libraries[name] for name in libraries if name.endswith(".so"))])',
        '    asset_dir = assets(out, args.abi)\n'
        '    libraries = build_launchers(ndk, out, args.abi)\n'
        '    # Custom GPU drivers (libadrenotools): arm64-v8a only, beside the launchers.\n'
        '    libraries.update(build_adrenotools(ndk, out, args.abi))\n'
        '    libraries[library.name] = library\n'
        '    libraries.update(rust_dylibs(ndk, built, out))\n'
        '    if rust_dylib_build():\n'
        '        if "libemutls.so" not in libraries:\n'
        '            sys.exit("build_apk: no library of the game needs libemutls.so: its thread locals would have no runtime")\n'
        '        compiler_runtime_resolves(ndk, [library, *(libraries[name] for name in libraries if name.endswith(".so"))])\n'
        '    if args.export_embed_dir is not None:\n'
        '        jni_out = args.export_embed_dir / "jniLibs" / args.abi\n'
        '        jni_out.mkdir(parents=True, exist_ok=True)\n'
        '        for name, path in sorted(libraries.items()):\n'
        '            shutil.copy2(path, jni_out / name)\n'
        '        assets_out = args.export_embed_dir / "assets"\n'
        '        shutil.copytree(asset_dir, assets_out, dirs_exist_ok=True)\n'
        '        print(f"build_apk: exported {len(libraries)} libs for {args.abi} and assets to {args.export_embed_dir}")\n'
        '        return\n'
        '    link_resources(\n'
        '        tool(build_tools, "aapt2"), android_jar, out, asset_dir, variant, args.abi\n'
        '    )\n'
        '    dex = compile_java(build_tools, android_jar, out)',
    )


def patch_branding(root: Path) -> None:
    # XML resources
    replace_all(root / "packaging/android/res/values/diagnostics.xml", "Starling", "Rust")
    replace_all(root / "packaging/android/res/values/folders.xml", "Starling", "Rust")

    # Java user-facing strings & shared folder name (preserving class/JNI package names)
    launcher_java = root / "packaging/android/java/io/github/juanluci/starling/LauncherActivity.java"
    replace_exact(launcher_java, '.setMessage("Handing the file to Starling...")', '.setMessage("Handing the file to Rust...")')
    replace_exact(launcher_java, ': "Starting Starling again…",', ': "Starting Rust again…",')
    replace_exact(launcher_java, 'text("STARLING",', 'text("RUST",')
    replace_exact(launcher_java, 'text("RUST EDITION  •  ANDROID LAUNCHER",', 'text("NEMESIS RUST EDITION",')

    starling_java = root / "packaging/android/java/io/github/juanluci/starling/StarlingActivity.java"
    replace_exact(
        starling_java,
        '        String name = id.endsWith(".dev") ? "StarlingDev"\n'
        '                : id.endsWith(".preview") ? "StarlingPreview" : "Starling";',
        '        String name = id.endsWith(".dev") ? "RustDev"\n'
        '                : id.endsWith(".preview") ? "RustPreview" : "Rust";',
    )
    replace_exact(starling_java, '.setNeutralButton("Use Starling\'s",', '.setNeutralButton("Use Rust\'s",')
    replace_exact(starling_java, 'ClipData.newPlainText("Starling", text)', 'ClipData.newPlainText("Rust", text)')
    replace_exact(starling_java, 'runs inside Starling with full', 'runs inside Rust with full')

    work_java = root / "packaging/android/java/io/github/juanluci/starling/WorkService.java"
    replace_exact(work_java, 'String last = "Starling is working";', 'String last = "Rust is working";')
    replace_exact(work_java, 'CHANNEL, "Starling at work",', 'CHANNEL, "Rust at work",')
    replace_exact(work_java, '.setContentTitle("Starling")', '.setContentTitle("Rust")')

    native_mods_java = root / "packaging/android/java/io/github/juanluci/starling/NativeMods.java"
    replace_all(native_mods_java, "Starling started without it.", "Rust started without it.")


def patch_updates(root: Path) -> None:
    releases_rs = root / "crates/sunrise-client/src/starling_releases.rs"
    replace_exact(
        releases_rs,
        'pub const REPOSITORIES: [&str; 2] = ["starling-client/starling", "JuanLuci/starling"];\n\n'
        '/// A repository\'s latest release, as GitHub\'s API serves it.\n'
        'pub fn latest_url(repository: &str) -> String {\n'
        '    format!("https://api.github.com/repos/{repository}/releases/latest")\n'
        '}',
        'pub const REPOSITORIES: [&str; 2] = ["starling-client/starling", "JuanLuci/starling"];\n'
        'pub const UPDATE_REPOSITORY: &str = "decreased890-del/Nemesis-launcher.";\n\n'
        '/// A repository\'s latest release, as GitHub\'s API serves it.\n'
        'pub fn latest_url(repository: &str) -> String {\n'
        '    format!("https://api.github.com/repos/{repository}/releases/latest")\n'
        '}\n\n'
        '/// Dedicated Rust client release tag.\n'
        'pub fn rust_latest_url() -> String {\n'
        '    format!("https://api.github.com/repos/{UPDATE_REPOSITORY}/releases/tags/rust-latest")\n'
        '}',
    )
    replace_exact(
        releases_rs,
        'fn update_for_abi(latest: &serde_json::Value, current: &str, abi: &str) -> Option<Update> {\n'
        '    let tag = latest["tag_name"].as_str()?;\n'
        '    if !newer(tag, current) {\n'
        '        return None;\n'
        '    }\n'
        '    let version = tag.trim_start_matches(\'v\');\n'
        '    let name = format!("{APK_PREFIX}-{version}-{abi}.apk");\n'
        '    let apk = latest["assets"]\n'
        '        .as_array()?\n'
        '        .iter()\n'
        '        .find(|a| a["name"].as_str() == Some(name.as_str()))?;',
        'fn update_for_abi(latest: &serde_json::Value, current: &str, abi: &str) -> Option<Update> {\n'
        '    let suffix = format!("-{abi}.apk");\n'
        '    let assets = latest["assets"].as_array()?;\n'
        '    let (version, apk) = assets.iter().find_map(|a| {\n'
        '        let name = a["name"].as_str()?;\n'
        '        let middle = name.strip_prefix("rust-")?.strip_suffix(&suffix)?;\n'
        '        if middle.is_empty() {\n'
        '            return None;\n'
        '        }\n'
        '        Some((middle, a))\n'
        '    })?;\n'
        '    if !newer(version, current) {\n'
        '        return None;\n'
        '    }',
    )
    replace_all(releases_rs, 'starling-0.3.0-', 'rust-0.3.0-')

    offer_rs = root / "crates/sunrise-client-gameplay/src/game/starling/update_offer.rs"
    replace_exact(
        offer_rs,
        'fn check(current: &str) -> Result<Option<Release>, String> {\n'
        '    let mut found = Vec::new();\n'
        '    let mut errors = Vec::new();\n'
        '    for repository in releases::REPOSITORIES {\n'
        '        match latest(&releases::latest_url(repository), current) {\n'
        '            Ok(release) => found.extend(releases::update_in(&release, current)),\n'
        '            Err(e) => errors.push(format!("{repository}: {e}")),\n'
        '        }\n'
        '    }\n'
        '    if errors.len() == releases::REPOSITORIES.len() {\n'
        '        return Err(errors.join("; "));\n'
        '    }\n'
        '    Ok(releases::newest(found))\n'
        '}',
        'fn check(current: &str) -> Result<Option<Release>, String> {\n'
        '    let release = latest(&releases::rust_latest_url(), current)?;\n'
        '    Ok(releases::update_in(&release, current))\n'
        '}',
    )
    replace_exact(
        offer_rs,
        'format!("Starling {version} is out"),\n'
        '                format!(\n'
        '                    "Update now? Starling downloads it ({} MB) and Android installs it over this \\\n'
        '                     one: your worlds and settings stay.",',
        'format!("Rust {version} is out"),\n'
        '                format!(\n'
        '                    "Update now? Rust downloads it ({} MB) and Android installs it over this \\\n'
        '                     one: your worlds and settings stay.",',
    )
    replace_exact(offer_rs, 'format!("Downloading Starling {version}"),', 'format!("Downloading Rust {version}"),')
    replace_exact(
        offer_rs,
        'format!("Install Starling {version}"),\n'
        '                "Android asks to install the update (the first time, to allow installs from \\\n'
        '                 Starling). Once it is in, open Starling again."',
        'format!("Install Rust {version}"),\n'
        '                "Android asks to install the update (the first time, to allow installs from \\\n'
        '                 Rust). Once it is in, open Rust again."',
    )


def patch_touch_controls(root: Path) -> None:
    # 1. Hook `mouse.keyboard` and `sunrise.toggle.controls` in mobile_controls/mod.rs & custom.rs.
    #    (The key was `horizon.toggle.controls` before the Sunrise rename; older synced
    #    layouts keep working because every check accepts both spellings.)
    custom_rs = root / "crates/sunrise-client-render/src/android_controls/custom.rs"
    replace_exact(
        custom_rs,
        '                    | "mouse.look"\n'
        '                    | "mouse.keyboard"\n'
        '            )',
        '                    | "mouse.look"\n'
        '                    | "mouse.keyboard"\n'
        '                    | "sunrise.toggle.controls"\n'
        '                    | "horizon.toggle.controls"\n'
        '            )',
    )
    replace_exact(
        custom_rs,
        '        "mouse.look" => "Mouse Look".into(),\n'
        '        "mouse.keyboard" => "Keyboard".into(),',
        '        "mouse.look" => "Mouse Look".into(),\n'
        '        "mouse.keyboard" => "Keyboard".into(),\n'
        '        "sunrise.toggle.controls" => "GUI".into(),\n'
        '        "horizon.toggle.controls" => "GUI".into(),',
    )
    replace_exact(
        custom_rs,
        '        p.size = (p.size * self.settings.button_scale)\n'
        '            .min(self.aspect())\n'
        '            .min(1.0);\n'
        '        let half = [p.size / self.aspect() / 2.0, p.size / 2.0];',
        '        p.size = (p.size * self.settings.button_scale)\n'
        '            .min(self.aspect())\n'
        '            .min(1.0);\n'
        '        let half = [(p.size * p.width_ratio.clamp(0.25, 4.5)) / self.aspect() / 2.0, p.size / 2.0];',
    )

    mc_rs = root / "crates/sunrise-client-gameplay/src/game/starling/mobile_controls/mod.rs"
    replace_exact(
        mc_rs,
        '        if name == "mouse.look" {\n'
        '            return;\n'
        '        }\n'
        '        if name == "mouse.virtual.toggle" {',
        '        if name == "mouse.look" {\n'
        '            return;\n'
        '        }\n'
        '        if name == "mouse.keyboard" {\n'
        '            if down {\n'
        '                self.android_show_keyboard();\n'
        '            }\n'
        '            return;\n'
        '        }\n'
        '        if name == "sunrise.toggle.controls" || name == "horizon.toggle.controls" {\n'
        '            if down {\n'
        '                let next = if self.client.mobile.controls.hud_opacity_scale > 0.5 { 0.0 } else { 1.0 };\n'
        '                self.client.mobile.controls.hud_opacity_scale = next;\n'
        '            }\n'
        '            return;\n'
        '        }\n'
        '        if name == "mouse.virtual.toggle" {',
    )

    # 1b. Custom button cap: starling <= 0.9.2 hard-coded truncate(32); v0.9.3 upstream already
    #     ships `MOST_CUSTOM_BUTTONS = 64` (release notes: "hold up to 64 buttons"). Raise it only
    #     when the old literal is still present, otherwise require upstream to be at >= 64.
    #     Also keep Control::Move / Joystick Active Zone completely hidden & disabled whenever
    #     Move is AlwaysHidden (2) or custom buttons drive HUD.
    layout_rs = root / "crates/sunrise-client-render/src/android_controls/layout.rs"
    layout_text = layout_rs.read_text(encoding="utf-8")
    if "        self.custom_buttons.truncate(32);" in layout_text:
        replace_exact(
            layout_rs,
            '        self.custom_buttons.truncate(32);',
            '        self.custom_buttons.truncate(64);',
        )
    else:
        if not re.search(r"MOST_CUSTOM_BUTTONS: usize = (6[4-9]|[7-9]\d|\d{3,})\b", layout_text):
            raise RuntimeError("layout.rs: neither truncate(32) nor MOST_CUSTOM_BUTTONS >= 64 found")

    editor_rs = root / "crates/sunrise-client-render/src/android_controls/editor.rs"
    replace_exact(
        editor_rs,
        '        let is_default = self.settings.is_default_preset();\n'
        '        self.editor = Some(Editor {\n'
        '            selected: Some(Control::Move),\n'
        '            option: None,\n'
        '            apply_all: false,\n'
        '            original: self.settings.clone(),\n'
        '            drag: None,\n'
        '            error: None,\n'
        '            palette: false,\n'
        '            selected_custom: None,',
        '        let is_default = self.settings.is_default_preset();\n'
        '        let move_enabled = self.visible(Control::Move);\n'
        '        self.editor = Some(Editor {\n'
        '            selected: if move_enabled { Some(Control::Move) } else { None },\n'
        '            option: None,\n'
        '            apply_all: false,\n'
        '            original: self.settings.clone(),\n'
        '            drag: None,\n'
        '            error: None,\n'
        '            palette: false,\n'
        '            selected_custom: if !move_enabled && !self.settings.custom_buttons.is_empty() {\n'
        '                Some(0)\n'
        '            } else {\n'
        '                None\n'
        '            },',
    )

    ctrl_ui_rs = root / "crates/sunrise-client/src/android_control_ui.rs"
    replace_exact(
        ctrl_ui_rs,
        '    if tc.editor.is_some() || tc.hud_opacity_scale <= 0.001 {\n'
        '        return;\n'
        '    }',
        '    let has_always_toggle = tc.settings.custom_buttons.iter().any(|c| {\n'
        '        c.key == "sunrise.toggle.controls" || c.key == "horizon.toggle.controls" || c.key == "mouse.virtual.toggle"\n'
        '    });\n'
        '    if tc.editor.is_some() || (tc.hud_opacity_scale <= 0.001 && !has_always_toggle) {\n'
        '        return;\n'
        '    }',
    )
    replace_exact(
        ctrl_ui_rs,
        '        let [rx, ry, rw, rh] = [nx * w, ny * h, nw * w, nh * h];\n'
        '        let alpha = (p.opacity.clamp(0.0, 1.0) * hud_scale).clamp(0.0, 1.0);',
        '        let [rx, ry, rw, rh] = [nx * w, ny * h, nw * w, nh * h];\n'
        '        let keep_visible = custom.key == "sunrise.toggle.controls" || custom.key == "horizon.toggle.controls" || custom.key == "mouse.virtual.toggle";\n'
        '        let btn_hud_scale = if keep_visible { 1.0 } else { hud_scale };\n'
        '        let alpha = (p.opacity.clamp(0.0, 1.0) * btn_hud_scale).clamp(0.0, 1.0);',
    )
    # v0.9.3 wraps this call across lines and colours through `p.label_color(text_c)`.
    replace_exact(
        ctrl_ui_rs,
        '        let fg_col = color::with_alpha(\n'
        '            p.label_color(text_c),\n'
        '            (alpha.max(0.75) * hud_scale).clamp(0.0, 1.0),\n'
        '        );',
        '        let fg_col = color::with_alpha(\n'
        '            p.label_color(text_c),\n'
        '            (alpha.max(0.75) * btn_hud_scale).clamp(0.0, 1.0),\n'
        '        );',
    )
    replace_exact(
        ctrl_ui_rs,
        '    // JoystickMoveArea visual zone indicator when Move is selected\n'
        '    if ed.selected == Some(Control::Move) && ed.selected_custom.is_none() {',
        '    // JoystickMoveArea visual zone indicator only when Move is actually enabled\n'
        '    if tc.visible(Control::Move) && ed.selected == Some(Control::Move) && ed.selected_custom.is_none() {',
    )
    replace_exact(
        ctrl_ui_rs,
        '    for c in Control::ALL {\n'
        '        if tc.settings.control_style == ControlStyle::GoyControl && c != Control::Move {\n'
        '            continue;\n'
        '        }',
        '    for c in Control::ALL {\n'
        '        if tc.settings.control_style == ControlStyle::GoyControl && c != Control::Move {\n'
        '            continue;\n'
        '        }\n'
        '        if c == Control::Move\n'
        '            && tc.settings.button_visibility[Control::Move as usize] == 2\n'
        '            && !tc.settings.custom_buttons.is_empty()\n'
        '        {\n'
        '            continue;\n'
        '        }',
    )

    # 2. Replace GoyControl default layout with Java-launcher-style layout and make fresh installs use it.
    layout_rs = root / "crates/sunrise-client-render/src/android_controls/layout.rs"
    replace_exact(
        layout_rs,
        # v0.9.3 inserts `MOST_CUSTOM_BUTTONS` between the GoyControl doc comment and this fn,
        # so anchor on the function header itself (the body is unchanged).
        '    pub fn default_goycontrol() -> Self {\n'
        '        let mut s = Self {\n'
        '            control_style: ControlStyle::GoyControl,\n'
        '            mode: Mode::Crosshair,\n'
        '            split_controls: true,\n'
        '            preset_id: default_profile_name(),\n'
        '            active_profile: default_profile_name(),\n'
        '            preset_name: default_preset_display_name(),\n'
        '            preset_description: default_goy_preset_desc(),\n'
        '            joystick_style: JoystickStyle::default(),\n'
        '            custom_buttons: Self::default_goy_buttons(),\n'
        '            ..Self::default()\n'
        '        };\n'
        '        for c in Control::ALL {\n'
        '            s.button_visibility[c as usize] = if c == Control::Move { 1 } else { 2 };\n'
        '        }\n'
        '        s.sanitize();\n'
        '        s\n'
        '    }',
        '    /// Protected factory Default layout for GoyControl (Java-launcher-style default).\n'
        '    pub fn default_goycontrol() -> Self {\n'
        '        let mut s = Self {\n'
        '            control_style: ControlStyle::GoyControl,\n'
        '            mode: Mode::Crosshair,\n'
        '            split_controls: true,\n'
        '            avoid_cutout: false,\n'
        '            virtual_mouse_enabled: true,\n'
        '            preset_id: default_profile_name(),\n'
        '            active_profile: default_profile_name(),\n'
        '            preset_name: default_preset_display_name(),\n'
        '            preset_description: default_goy_preset_desc(),\n'
        '            joystick_style: JoystickStyle::default(),\n'
        '            custom_buttons: Self::default_java_launcher_buttons(),\n'
        '            ..Self::default()\n'
        '        };\n'
        '        s.button_visibility = [2; Control::ALL.len()];\n'
        '        s.sanitize();\n'
        '        s\n'
        '    }',
    )

    replace_exact(
        layout_rs,
        '    pub fn load_from(path: &std::path::Path) -> Self {\n'
        '        let mut s: Self = std::fs::read(path)\n'
        '            .ok()\n'
        '            .and_then(|b| serde_json::from_slice(&b).ok())\n'
        '            .unwrap_or_default();\n'
        '        s.sanitize();\n'
        '        if s.control_style == ControlStyle::GoyControl && s.custom_buttons.is_empty() {\n'
        '            s.custom_buttons = Self::default_goy_buttons();\n'
        '            for c in Control::ALL {\n'
        '                s.button_visibility[c as usize] = if c == Control::Move { 1 } else { 2 };\n'
        '            }\n'
        '        }',
        '    pub fn load_from(path: &std::path::Path) -> Self {\n'
        '        let mut s: Self = std::fs::read(path)\n'
        '            .ok()\n'
        '            .and_then(|b| serde_json::from_slice(&b).ok())\n'
        '            .unwrap_or_else(Self::default_goycontrol);\n'
        '        s.sanitize();\n'
        '        if s.control_style == ControlStyle::GoyControl && s.custom_buttons.is_empty() {\n'
        '            s.custom_buttons = Self::default_java_launcher_buttons();\n'
        '            s.button_visibility = [2; Control::ALL.len()];\n'
        '        }',
    )

    replace_exact(
        layout_rs,
        '    pub fn default_goy_buttons() -> Vec<super::CustomButton> {',
        '    /// Java-launcher-style default touch controls (Nemesis default.json equivalent).\n'
        '    pub fn default_java_launcher_buttons() -> Vec<super::CustomButton> {\n'
        '        #[allow(clippy::too_many_arguments)]\n'
        '        let make = |label: &str,\n'
        '                    k1: &str,\n'
        '                    x: f32,\n'
        '                    y: f32,\n'
        '                    sz: f32,\n'
        '                    wr: f32,\n'
        '                    hr: f32,\n'
        '                    pass: bool,\n'
        '                    tog: bool,\n'
        '                    in_menu: bool| {\n'
        '            let mut p = Placement::new(x, y, sz);\n'
        '            p.width_ratio = wr;\n'
        '            p.height_ratio = hr;\n'
        '            p.passthrough = pass;\n'
        '            p.toggleable = tog;\n'
        '            p.use_goy_style = true;\n'
        '            p.shape = 0;\n'
        '            p.opacity = 0.85;\n'
        '            p.button_color = 0x60000000;\n'
        '            p.stroke_color = 0x80FFFFFF;\n'
        '            p.stroke_size = 1.0;\n'
        '            p.stroke_margin = 0.0;\n'
        '            p.roundness = 0.0;\n'
        '            p.stroke_roundness = 0.0;\n'
        '            p.shadow_size = 0.0;\n'
        '            p.on_click_color = 0x99383838;\n'
        '            p.on_click_stroke_color = 0xFFFFFFFF;\n'
        '            p.on_toggle_color = 0xAA4D3888;\n'
        '            p.on_toggle_stroke_color = 0xFFD0BCFF;\n'
        '            p.visible_in_game = true;\n'
        '            p.visible_in_menu = in_menu;\n'
        '            super::CustomButton {\n'
        '                key: k1.into(),\n'
        '                second_key: String::new(),\n'
        '                third_key: String::new(),\n'
        '                custom_label: label.into(),\n'
        '                always_visible: in_menu,\n'
        '                layouts: [p; 3],\n'
        '            }\n'
        '        };\n'
        '        vec![\n'
        '            // Top-left bar: Debug, Chat, Keyboard, Tab, and 3rd under Debug (spaced cleanly)\n'
        '            make("Debug", "key.keyboard.f3", 0.085, 0.065, 0.072, 2.2, 0.9, false, false, false),\n'
        '            make("Chat", "key.keyboard.t", 0.195, 0.065, 0.072, 2.2, 0.9, false, false, false),\n'
        '            make("Key", "mouse.keyboard", 0.305, 0.065, 0.072, 2.2, 0.9, false, false, true),\n'
        '            make("Tab", "key.keyboard.tab", 0.415, 0.065, 0.072, 2.2, 0.9, false, false, false),\n'
        '            make("3rd", "key.keyboard.f5", 0.085, 0.165, 0.072, 2.2, 0.9, false, false, false),\n'
        '            // Top-right virtual mouse toggle\n'
        '            make("Mouse", "mouse.virtual.toggle", 0.925, 0.065, 0.072, 2.2, 0.9, false, false, true),\n'
        '            // Left-side PRI / SEC above the D-pad\n'
        '            make("PRI", "key.mouse.left", 0.075, 0.48, 0.115, 1.0, 1.0, true, false, true),\n'
        '            make("SEC", "key.mouse.right", 0.225, 0.48, 0.115, 1.0, 1.0, true, false, true),\n'
        '            // Bottom-left D-pad cross (W/A/S/D) + toggle Sneak + ESC + Inv\n'
        '            make("W", "key.keyboard.w", 0.150, 0.625, 0.115, 1.0, 1.0, false, false, false),\n'
        '            make("A", "key.keyboard.a", 0.075, 0.770, 0.115, 1.0, 1.0, false, false, false),\n'
        '            make("Sneak", "key.keyboard.left.shift", 0.150, 0.770, 0.115, 1.0, 1.0, false, true, false),\n'
        '            make("D", "key.keyboard.d", 0.225, 0.770, 0.115, 1.0, 1.0, false, false, false),\n'
        '            make("ESC", "key.keyboard.escape", 0.075, 0.915, 0.115, 1.0, 1.0, false, false, true),\n'
        '            make("S", "key.keyboard.s", 0.150, 0.915, 0.115, 1.0, 1.0, false, false, false),\n'
        '            make("Inv", "key.keyboard.e", 0.225, 0.915, 0.115, 1.0, 1.0, false, false, true),\n'
        '            // Bottom-right Jump\n'
        '            make("Jump", "key.keyboard.space", 0.875, 0.780, 0.130, 1.0, 1.0, false, false, false),\n'
        '        ]\n'
        '    }\n\n'
        '    pub fn default_goy_buttons() -> Vec<super::CustomButton> {',
    )

    # 3. Never render or enable the virtual mouse cursor during 3D gameplay (!pad_in_menu()).
    replace_exact(
        mc_rs,
        '        if self.client.mobile.ui.virtual_mouse {\n'
        '            let [x, y] = self.interface_origin();',
        '        if self.client.mobile.ui.virtual_mouse && self.pad_in_menu() {\n'
        '            let [x, y] = self.interface_origin();',
    )
    replace_exact(
        mc_rs,
        '                } else {\n'
        '                    self.client.mobile.ui.goy_in_game_mouse ^= true;\n'
        '                    self.client.mobile.ui.menu_direct_pointer =\n'
        '                        !self.client.mobile.ui.goy_in_game_mouse;\n'
        '                }',
        '                } else {\n'
        '                    self.client.mobile.ui.goy_in_game_mouse = false;\n'
        '                    self.client.mobile.ui.menu_direct_pointer = true;\n'
        '                }',
    )
    replace_exact(
        mc_rs,
        '    pub(super) fn android_sync_pointer(&mut self) {\n'
        '        self.client.mobile.ui.pointer_off =\n'
        '            !self.client.mobile.controls.settings.virtual_mouse_enabled;\n'
        '        let in_menu = self.pad_in_menu();',
        '    pub(super) fn android_sync_pointer(&mut self) {\n'
        '        self.client.mobile.ui.pointer_off =\n'
        '            !self.client.mobile.controls.settings.virtual_mouse_enabled;\n'
        '        let in_menu = self.pad_in_menu();\n'
        '        if !in_menu {\n'
        '            self.client.mobile.ui.goy_in_game_mouse = false;\n'
        '        }',
    )
    replace_exact(
        ctrl_ui_rs,
        '        if in_menu {\n'
        '            return true;\n'
        '        }\n'
        '        // Gameplay requires an explicit press too. Losing capture or hiding the HUD\n'
        '        // must never resurrect a menu cursor.\n'
        '        self.goy_in_game_mouse',
        '        if !in_menu {\n'
        '            self.goy_in_game_mouse = false;\n'
        '            return false;\n'
        '        }\n'
        '        true',
    )

    # 4. Ensure ha_launcher initializes fresh sunrise-touch.json with default_goycontrol()
    launcher_rs = root / "crates/sunrise-client/src/ha_launcher/launcher.rs"
    replace_exact(
        launcher_rs,
        '        let touch_file = game_home.join("sunrise-touch.json");\n'
        '        if !touch_file.exists() {\n'
        '            let touch = crate::ha_launcher::client::touch::Settings::default_mcpe();',
        '        let touch_file = game_home.join("sunrise-touch.json");\n'
        '        if !touch_file.exists() {\n'
        '            let touch = crate::ha_launcher::client::touch::Settings::default_goycontrol();',
    )


def patch_direct_game_mode(root: Path) -> None:
    # 1. When embedded inside Nemesis Launcher (NEMESIS_DIRECT_GAME=1), ha_launcher::start()
    #    always enters Start::Game(instance) directly instead of opening Starling's launcher UI.
    ha_mod = root / "crates/sunrise-client/src/ha_launcher/mod.rs"
    replace_exact(
        ha_mod,
        '    let owner = crate::accounts::has_owner_in(&private.join("accounts"));\n'
        '    if !open && owner && (play || config.open_directly) {\n'
        '        let instance = config.profile_home(home);\n'
        '        let _ = std::fs::create_dir_all(&instance);\n'
        '        return Start::Game(instance);\n'
        '    }\n'
        '    Start::Launcher\n'
        '}',
        '    let owner = crate::accounts::has_owner_in(&private.join("accounts"));\n'
        '    if std::env::var_os("NEMESIS_DIRECT_GAME").is_some()\n'
        '        || (!open && owner && (play || config.open_directly))\n'
        '    {\n'
        '        let instance = config.profile_home(home);\n'
        '        let _ = std::fs::create_dir_all(&instance);\n'
        '        return Start::Game(instance);\n'
        '    }\n'
        '    Start::Launcher\n'
        '}',
    )

    # 2. Skip Starling's first-run "Launcher vs Game" onboarding card when launched from Nemesis.
    onboarding_rs = root / "crates/sunrise-client-gameplay/src/game/starling/setup/onboarding.rs"
    replace_exact(
        onboarding_rs,
        '    pub(in crate::game) fn for_launch(resources: &Path) -> Self {\n'
        '        let home = backend::data_dir();\n'
        '        let mut config = Config::load(&home);',
        '    pub(in crate::game) fn for_launch(resources: &Path) -> Self {\n'
        '        let home = backend::data_dir();\n'
        '        let mut config = Config::load(&home);\n'
        '        if std::env::var_os("NEMESIS_DIRECT_GAME").is_some() {\n'
        '            if config.onboarding != OnboardingState::Complete || !config.open_directly {\n'
        '                config.open_directly = true;\n'
        '                config.onboarding = OnboardingState::Complete;\n'
        '                let _ = config.save(&home);\n'
        '            }\n'
        '            return Self {\n'
        '                onboarding: None,\n'
        '                ..Self::default()\n'
        '            };\n'
        '        }',
    )

    # 3. When exiting/returning to launcher from the embedded Rust game, finish GameActivity
    #    cleanly back to Nemesis Launcher instead of restarting into Starling Launcher.
    android_rs = root / "crates/sunrise-client/src/android.rs"
    replace_exact(
        android_rs,
        '    if crate::ha_launcher::launcher_next() {\n'
        '        let _ = call_restart(&sunrise_client::lang::get_or(',
        '    if std::env::var_os("NEMESIS_DIRECT_GAME").is_none() && crate::ha_launcher::launcher_next() {\n'
        '        let _ = call_restart(&sunrise_client::lang::get_or(',
    )

    # 4. Hide Starling's built-in touch controls & floating control hub when NEMESIS_DIRECT_GAME=1
    #    while ALWAYS rendering custom_buttons via ui::draw_goy_hud during gameplay & in-world menus!
    android_controls_rs = root / "crates/sunrise-client-render/src/android_controls.rs"
    replace_exact(
        android_controls_rs,
        '    pub fn visible_for_state(&self, c: Control, in_menu: bool) -> bool {\n'
        '        if !self.visible(c) {\n'
        '            return false;\n'
        '        }',
        '    pub fn visible_for_state(&self, c: Control, in_menu: bool) -> bool {\n'
        '        if std::env::var_os("NEMESIS_DIRECT_GAME").is_some()\n'
        '            && !self.settings.custom_buttons.is_empty()\n'
        '        {\n'
        '            return false;\n'
        '        }\n'
        '        if !self.visible(c) {\n'
        '            return false;\n'
        '        }',
    )

    mc_rs = root / "crates/sunrise-client-gameplay/src/game/starling/mobile_controls/mod.rs"
    replace_exact(
        mc_rs,
        '            ui::draw_goy_hud(\n'
        '                tc,\n'
        '                b,\n'
        '                &self.client.gui.atlas,\n'
        '                self.pad_in_menu(),\n'
        '                self.client.mobile.ui.virtual_mouse,\n'
        '            );\n'
        '            let insets = self.button_safe_insets(b);\n'
        '            let area = hud_room::HudArea::begin(b, insets);\n'
        '            note_hub_layout(\n'
        '                "draw",\n'
        '                b.scale,\n'
        '                insets,\n'
        '                b.width,\n'
        '                self.client.mobile.ui.utility_offset_y,\n'
        '            );\n'
        '            self.client\n'
        '                .mobile\n'
        '                .ui\n'
        '                .draw(b, &self.client.gui.atlas, self.pad_in_menu());\n'
        '            self.client\n'
        '                .mobile\n'
        '                .ui\n'
        '                .draw_floating_menu(b, &self.client.gui.atlas, &tc.settings);\n'
        '            area.finish(b);',
        '            if self.client.title.0.is_none() {\n'
        '                ui::draw_goy_hud(\n'
        '                    tc,\n'
        '                    b,\n'
        '                    &self.client.gui.atlas,\n'
        '                    self.pad_in_menu(),\n'
        '                    self.client.mobile.ui.virtual_mouse,\n'
        '                );\n'
        '            }\n'
        '            if std::env::var_os("NEMESIS_DIRECT_GAME").is_none() {\n'
        '                let insets = self.button_safe_insets(b);\n'
        '                let area = hud_room::HudArea::begin(b, insets);\n'
        '                note_hub_layout(\n'
        '                    "draw",\n'
        '                    b.scale,\n'
        '                    insets,\n'
        '                    b.width,\n'
        '                    self.client.mobile.ui.utility_offset_y,\n'
        '                );\n'
        '                self.client\n'
        '                    .mobile\n'
        '                    .ui\n'
        '                    .draw(b, &self.client.gui.atlas, self.pad_in_menu());\n'
        '                self.client\n'
        '                    .mobile\n'
        '                    .ui\n'
        '                    .draw_floating_menu(b, &self.client.gui.atlas, &tc.settings);\n'
        '                area.finish(b);\n'
        '            }',
    )
    replace_exact(
        mc_rs,
        '        match self.android_aux_touch(t, events, id) {\n'
        '            Ok(true) => {\n'
        '                self.mobile_click_feedback();\n'
        '                return;\n'
        '            }\n'
        '            Err(e) => {\n'
        '                log::warn!("Touch: {e}");\n'
        '                return;\n'
        '            }\n'
        '            _ => {}\n'
        '        }',
        '        if std::env::var_os("NEMESIS_DIRECT_GAME").is_none() {\n'
        '            match self.android_aux_touch(t, events, id) {\n'
        '                Ok(true) => {\n'
        '                    self.mobile_click_feedback();\n'
        '                    return;\n'
        '                }\n'
        '                Err(e) => {\n'
        '                    log::warn!("Touch: {e}");\n'
        '                    return;\n'
        '                }\n'
        '                _ => {}\n'
        '            }\n'
        '        }',
    )


def patch_touch_profile_live(root: Path) -> None:
    """Nemesis: the touch profile is read again while the game runs.

    "Show controls on all screens" (the launcher's in-game menu) edits the flags in the touch
    profile where it lies, which is the only way to change them without rewriting a player's
    Rust-native layout. The engine read that file once, at the start, so the switch only took
    effect on the next launch — and the GoyControl pass that draws the custom buttons was held
    back on the title screen, so the buttons could not appear on the screens the switch names.

    Two changes: the profile's modification time is kept, and the controls take the file's
    settings again when it changes; and the custom-button pass draws over the title screen as
    well whenever the profile says the buttons are always visible — each button's own
    visible-in-menu flag, which that same switch sets, still decides whether it shows.
    """
    mc = root / "crates/sunrise-client-gameplay/src/game/starling/mobile_controls/mod.rs"

    # 1. When the profile was last read, so a change can be told from the start's read.
    replace_exact(
        mc,
        "    /// The options changed the touch settings since they were last written "
        "(`mobile_options_apply`).\n"
        "    touch_unsaved: bool,\n"
        "}\n",
        "    /// The options changed the touch settings since they were last written "
        "(`mobile_options_apply`).\n"
        "    touch_unsaved: bool,\n"
        "    /// Nemesis: when the touch profile on disk was last read, so a change to it is "
        "noticed.\n"
        "    profile_modified: Option<std::time::SystemTime>,\n"
        "}\n",
    )
    # The start's read: the file as it is now, not one change behind.
    replace_exact(
        mc,
        "        self.client.mobile.controls.settings = self.client.settings.touch.clone();\n"
        "        self.client.settings.touch.virtual_mouse_hidden = true;\n",
        "        self.client.mobile.controls.settings = self.client.settings.touch.clone();\n"
        "        self.client.mobile.profile_modified = std::fs::metadata(\"nemesis-touch.json\")\n"
        "            .and_then(|meta| meta.modified())\n"
        "            .ok();\n"
        "        self.client.settings.touch.virtual_mouse_hidden = true;\n",
    )

    # 2. Each frame: the file changed, so the controls take its settings again.
    replace_exact(
        mc,
        "        let tc = &mut self.client.mobile.controls;\n"
        "        tc.auxiliary_only = self.client.settings.keypad.enabled;\n",
        "        // Nemesis: the launcher's menu can change the touch profile while the game runs\n"
        "        // (\"Show controls on all screens\", the layout editor). It is read again when\n"
        "        // the file changes, so the controls follow it without a restart.\n"
        "        if self.client.mobile.controls.editor.is_none() {\n"
        "            let modified = std::fs::metadata(\"nemesis-touch.json\")\n"
        "                .and_then(|meta| meta.modified())\n"
        "                .ok();\n"
        "            if modified.is_some() && modified != self.client.mobile.profile_modified {\n"
        "                self.client.mobile.profile_modified = modified;\n"
        "                let fresh = sunrise_client::android_controls::Settings::load();\n"
        "                self.client.mobile.controls.settings = fresh.clone();\n"
        "                self.client.settings.touch = fresh;\n"
        "                self.client\n"
        "                    .mobile\n"
        "                    .ui\n"
        "                    .refresh_presets_cache(\n"
        "                        self.client.mobile.controls.settings.control_style,\n"
        "                    );\n"
        "            }\n"
        "        }\n"
        "        let tc = &mut self.client.mobile.controls;\n"
        "        tc.auxiliary_only = self.client.settings.keypad.enabled;\n",
    )

    # 3. The custom buttons draw over the title screen too: the pass was held back there, so
    #    "Show controls on all screens" could not reach the one screen it names first. Each
    #    button's own visible-in-menu flag decides whether it shows, so nothing appears for a
    #    player who left that switch alone.
    replace_exact(
        mc,
        "            if self.client.title.0.is_none() {\n"
        "                ui::draw_goy_hud(\n"
        "                    tc,\n"
        "                    b,\n"
        "                    &self.client.gui.atlas,\n"
        "                    self.pad_in_menu(),\n"
        "                    self.client.mobile.ui.virtual_mouse,\n"
        "                );\n"
        "            }\n",
        "            ui::draw_goy_hud(\n"
        "                tc,\n"
        "                b,\n"
        "                &self.client.gui.atlas,\n"
        "                self.pad_in_menu(),\n"
        "                self.client.mobile.ui.virtual_mouse,\n"
        "            );\n",
    )


def patch_headless_preparer(root: Path) -> None:
    # 0. Prevent multi-JVM OOM/LMKD stalls on 64-bit Android (VanillaBlockLandingOracle & co):
    #    cap exporter JVM heaps on ALL Android targets and run lanes sequentially (jobs=1).
    # Moved upstream into java/starling.rs (a sync seam keeps Sunrise's file pristine);
    # the 32-bit-only heap cap is still there, so we still cap 64-bit Android heaps too.
    prep_java_rs = root / "crates/sunrise-prepare/src/java/starling.rs"
    replace_exact(
        prep_java_rs,
        'pub(crate) const SMALL_ANDROID: bool =\n'
        '    cfg!(all(target_os = "android", target_pointer_width = "32"));\n'
        '\n'
        '/// 32-bit Android cannot reserve multi-gigabyte heaps. This is a maximum, not\n'
        '/// committed memory; smaller exporter requests keep their original limit.\n'
        'pub(crate) fn heap_arg(heap: &str) -> String {\n'
        '    heap_for(heap, max_heap_mib())\n'
        '}\n'
        '\n'
        '/// Maximum exporter heap on Android 32-bit; other targets retain their requests.\n'
        '/// Below 1.5 GiB, leave more RAM for Android and the installer\'s renderer.\n'
        'pub fn max_heap_mib() -> Option<u64> {\n'
        '    if !SMALL_ANDROID {\n'
        '        return None;\n'
        '    }\n'
        '    static LIMIT: std::sync::OnceLock<u64> = std::sync::OnceLock::new();\n'
        '    Some(\n'
        '        *LIMIT.get_or_init(|| {\n'
        '            small_heap_limit(&fs::read_to_string("/proc/meminfo").unwrap_or_default())\n'
        '        }),\n'
        '    )\n'
        '}\n'
        '\n'
        'pub(super) fn small_heap_limit(meminfo: &str) -> u64 {\n'
        '    let total_kib = meminfo.lines().find_map(|line| {\n'
        '        let mut fields = line.split_whitespace();\n'
        '        if fields.next()? != "MemTotal:" {\n'
        '            return None;\n'
        '        }\n'
        '        let kib = fields.next()?.parse::<u64>().ok()?;\n'
        '        (fields.next()? == "kB").then_some(kib)\n'
        '    });\n'
        '    if total_kib.is_some_and(|kib| kib >= 1536 * 1024) {\n'
        '        512\n'
        '    } else {\n'
        '        384\n'
        '    }\n'
        '}',
        'pub(crate) const SMALL_ANDROID: bool = cfg!(target_os = "android");\n'
        '\n'
        '/// Android phones cannot safely host four 2 GiB exporter JVMs at once.\n'
        'pub(crate) fn heap_arg(heap: &str) -> String {\n'
        '    heap_for(heap, max_heap_mib())\n'
        '}\n'
        '\n'
        '/// Maximum exporter heap on Android; other targets retain their requests. A phone\n'
        '/// that can spare it keeps the 2 GiB one exporter JVM per lane asks for (`worker.rs`).\n'
        'pub fn max_heap_mib() -> Option<u64> {\n'
        '    if !SMALL_ANDROID {\n'
        '        return None;\n'
        '    }\n'
        '    static LIMIT: std::sync::OnceLock<u64> = std::sync::OnceLock::new();\n'
        '    Some(\n'
        '        *LIMIT.get_or_init(|| {\n'
        '            small_heap_limit(&fs::read_to_string("/proc/meminfo").unwrap_or_default())\n'
        '        }),\n'
        '    )\n'
        '}\n'
        '\n'
        'pub(super) fn small_heap_limit(meminfo: &str) -> u64 {\n'
        '    let total_kib = meminfo.lines().find_map(|line| {\n'
        '        let mut fields = line.split_whitespace();\n'
        '        if fields.next()? != "MemTotal:" {\n'
        '            return None;\n'
        '        }\n'
        '        let kib = fields.next()?.parse::<u64>().ok()?;\n'
        '        (fields.next()? == "kB").then_some(kib)\n'
        '    });\n'
        '    if cfg!(target_pointer_width = "32") {\n'
        '        if total_kib.is_some_and(|kib| kib >= 1536 * 1024) { 512 } else { 384 }\n'
        '    } else if total_kib.is_some_and(|kib| kib >= 6 * 1024 * 1024) {\n'
        '        2048\n'
        '    } else if total_kib.is_some_and(|kib| kib >= 3 * 1024 * 1024) {\n'
        '        768\n'
        '    } else {\n'
        '        512\n'
        '    }\n'
        '}',
    )

    # 1. Allow platform::library_dir() to work outside NativeActivity using SUNRISE_NATIVE_LIB_DIR.
    platform_rs = root / "crates/sunrise-client/src/platform.rs"
    replace_exact(
        platform_rs,
        'pub fn library_dir() -> Option<PathBuf> {\n'
        '    HOOKS.get().and_then(|h| (h.library_dir)())\n'
        '}',
        'pub fn library_dir() -> Option<PathBuf> {\n'
        '    HOOKS\n'
        '        .get()\n'
        '        .and_then(|h| (h.library_dir)())\n'
        '        .or_else(|| {\n'
        '            std::env::var_os("SUNRISE_NATIVE_LIB_DIR")\n'
        '                .filter(|s| !s.is_empty())\n'
        '                .map(PathBuf::from)\n'
        '        })\n'
        '}',
    )

    # 2. Allow preparer::unpack_kit() to read prepare-kit.zip from disk when running in RustPrepareService,
    #    track real stage progress via prepare_with_progress(), and replace "Starling" wording.
    preparer_rs = root / "crates/sunrise-client/src/preparer.rs"
    replace_exact(
        preparer_rs,
        '    let library = crate::platform::library_dir().ok_or("Starling cannot find its own files.")?;',
        '    let library = crate::platform::library_dir().ok_or("Rust cannot find its own files.")?;',
    )
    replace_exact(
        preparer_rs,
        'fn unpack_kit(dir: &Path) -> Result<(), String> {\n'
        '    let bytes = crate::platform::asset("prepare-kit.zip")\n'
        '        .ok_or("Starling\'s preparer is missing from the app: install it again.")?;',
        'pub fn progress_fraction() -> f32 {\n'
        '    f32::from_bits(PROGRESS_BITS.load(std::sync::atomic::Ordering::Relaxed))\n'
        '}\n'
        '\n'
        'static PROGRESS_BITS: std::sync::atomic::AtomicU32 = std::sync::atomic::AtomicU32::new(0);\n'
        '\n'
        'fn unpack_kit(dir: &Path) -> Result<(), String> {\n'
        '    let bytes = crate::platform::asset("prepare-kit.zip")\n'
        '        .or_else(|| std::fs::read(home().join("prepare-kit.zip")).ok())\n'
        '        .ok_or("Rust preparer bundle is missing from the app: reinstall the launcher.")?;',
    )
    replace_exact(
        preparer_rs,
        '    *shared() = Stage::Preparing("Starting Java".into());\n'
        '    let made = sunrise_prepare::prepare(\n'
        '        &sunrise_prepare::Options {\n'
        '            root: kit.clone(),\n'
        '            import: true,\n'
        '            minecraft_dir: Some(crate::accounts::files_root()),\n'
        '            server_jar: Some(server_jar),\n'
        '            java_home: None,\n'
        '            inputs: Default::default(),\n'
        '            output: None,\n'
        '        },\n'
        '        &|line| {\n'
        '            log::info!("Sunrise: preparing: {line}");\n'
        '            *shared() = Stage::Preparing(line.to_owned());\n'
        '        },\n'
        '    )?;',
        '    PROGRESS_BITS.store(0.0f32.to_bits(), std::sync::atomic::Ordering::Relaxed);\n'
        '    *shared() = Stage::Preparing("Starting Java".into());\n'
        '    let made = sunrise_prepare::prepare_with_progress(\n'
        '        &sunrise_prepare::Options {\n'
        '            root: kit.clone(),\n'
        '            import: true,\n'
        '            minecraft_dir: Some(crate::accounts::files_root()),\n'
        '            server_jar: Some(server_jar),\n'
        '            java_home: None,\n'
        '            inputs: Default::default(),\n'
        '            output: None,\n'
        '        },\n'
        '        &|line| {\n'
        '            log::info!("Sunrise: preparing: {line}");\n'
        '            *shared() = Stage::Preparing(line.to_owned());\n'
        '        },\n'
        '        &|frac| {\n'
        '            PROGRESS_BITS.store(frac.clamp(0.0, 1.0).to_bits(), std::sync::atomic::Ordering::Relaxed);\n'
        '        },\n'
        '    )?;',
    )

    # 3. Add headless downloader/preparer coordinator + Java mod porting in android.rs + JNI in android_lib.rs.
    android_rs = root / "crates/sunrise-client/src/android.rs"
    replace_exact(
        android_rs,
        'pub fn open_recovery() {\n'
        '    with_activity(|env, activity| {\n'
        '        env.call_method(activity, "openDiagnostics", "()V", &[])\n'
        '            .map(drop)\n'
        '    });\n'
        '}',
        'pub fn open_recovery() {\n'
        '    with_activity(|env, activity| {\n'
        '        env.call_method(activity, "openDiagnostics", "()V", &[])\n'
        '            .map(drop)\n'
        '    });\n'
        '}\n'
        '\n'
        'static HEADLESS_STATE: std::sync::Mutex<Option<(String, i32, String)>> =\n'
        '    std::sync::Mutex::new(None);\n'
        'static HEADLESS_RUNNING: std::sync::atomic::AtomicBool =\n'
        '    std::sync::atomic::AtomicBool::new(false);\n'
        'static HEADLESS_CANCEL: std::sync::atomic::AtomicBool =\n'
        '    std::sync::atomic::AtomicBool::new(false);\n'
        'static HEADLESS_GEN: std::sync::atomic::AtomicU64 =\n'
        '    std::sync::atomic::AtomicU64::new(0);\n'
        '\n'
        'fn set_headless_state(stage: &str, pct: i32, message: &str) {\n'
        '    if let Ok(mut g) = HEADLESS_STATE.lock() {\n'
        '        *g = Some((stage.to_owned(), pct.clamp(0, 100), message.to_owned()));\n'
        '    }\n'
        '}\n'
        '\n'
        'pub fn start_headless_prepare(private_dir: PathBuf, native_lib_dir: PathBuf, resources_dir: PathBuf) {\n'
        '    let _ = std::fs::create_dir_all(&private_dir);\n'
        '    unsafe {\n'
        '        std::env::set_var("SUNRISE_HOME", &private_dir);\n'
        '        std::env::set_var("SUNRISE_PRIVATE", &private_dir);\n'
        '        std::env::set_var("SUNRISE_NATIVE_LIB_DIR", &native_lib_dir);\n'
        '        std::env::set_var("SUNRISE_PREPARE_JOBS", "1");\n'
        '        std::env::set_var("SUNRISE_TELEMETRY_URL", "off");\n'
        '        std::env::set_var("SUNRISE_NO_DISCORD", "1");\n'
        '    }\n'
        '    logging::set_console(logcat);\n'
        '    HEADLESS_CANCEL.store(false, std::sync::atomic::Ordering::SeqCst);\n'
        '    if resources_dir.join("sunrise-resources.json").is_file() {\n'
        '        set_headless_state("done", 100, "Rust game files ready");\n'
        '        return;\n'
        '    }\n'
        '    if HEADLESS_RUNNING.swap(true, std::sync::atomic::Ordering::SeqCst) {\n'
        '        return;\n'
        '    }\n'
        '    let run_gen = HEADLESS_GEN.fetch_add(1, std::sync::atomic::Ordering::SeqCst) + 1;\n'
        '    set_headless_state("checking", 2, "Checking Rust game files...");\n'
        '    std::thread::Builder::new()\n'
        '        .name("nemesis-rust-prepare".into())\n'
        '        .spawn(move || {\n'
        '            use crate::accounts::{self, Files};\n'
        '            use crate::preparer::{self, Stage};\n'
        '            let is_stale = || {\n'
        '                HEADLESS_CANCEL.load(std::sync::atomic::Ordering::SeqCst)\n'
        '                    || HEADLESS_GEN.load(std::sync::atomic::Ordering::SeqCst) != run_gen\n'
        '            };\n'
        '            if !matches!(accounts::files(), Files::Ready) {\n'
        '                accounts::download_files();\n'
        '                loop {\n'
        '                    if is_stale() {\n'
        '                        accounts::cancel_download();\n'
        '                        set_headless_state("cancelled", 0, "Download cancelled");\n'
        '                        HEADLESS_RUNNING.store(false, std::sync::atomic::Ordering::SeqCst);\n'
        '                        return;\n'
        '                    }\n'
        '                    match accounts::files() {\n'
        '                        Files::Ready => break,\n'
        '                        Files::Checking => set_headless_state("checking", 5, "Checking Rust game files..."),\n'
        '                        Files::Downloading(p) => {\n'
        '                            let pct = if p.bytes_total > 0 {\n'
        '                                ((p.bytes as f64 / p.bytes_total as f64) * 60.0).round() as i32\n'
        '                            } else if p.files_total > 0 {\n'
        '                                ((p.files as f64 / p.files_total as f64) * 60.0).round() as i32\n'
        '                            } else {\n'
        '                                8\n'
        '                            };\n'
        '                            let mb_done = p.bytes / 1_000_000;\n'
        '                            let mb_total = (p.bytes_total / 1_000_000).max(1);\n'
        '                            set_headless_state(\n'
        '                                "downloading",\n'
        '                                pct.clamp(5, 60),\n'
        '                                &format!("Downloading Rust files ({mb_done} / {mb_total} MB)"),\n'
        '                            );\n'
        '                        }\n'
        '                        Files::Failed(err) => {\n'
        '                            set_headless_state("failed", 0, &err);\n'
        '                            HEADLESS_RUNNING.store(false, std::sync::atomic::Ordering::SeqCst);\n'
        '                            return;\n'
        '                        }\n'
        '                        Files::Missing => {\n'
        '                            set_headless_state("cancelled", 0, "Download cancelled");\n'
        '                            HEADLESS_RUNNING.store(false, std::sync::atomic::Ordering::SeqCst);\n'
        '                            return;\n'
        '                        }\n'
        '                    }\n'
        '                    std::thread::sleep(std::time::Duration::from_millis(250));\n'
        '                }\n'
        '            }\n'
        '            if !resources_dir.join("sunrise-resources.json").is_file() {\n'
        '                preparer::start(resources_dir.clone());\n'
        '                loop {\n'
        '                    if is_stale() {\n'
        '                        set_headless_state("cancelled", 0, "Preparation cancelled");\n'
        '                        HEADLESS_RUNNING.store(false, std::sync::atomic::Ordering::SeqCst);\n'
        '                        return;\n'
        '                    }\n'
        '                    match preparer::stage() {\n'
        '                        Stage::Done => {\n'
        '                            preparer::clear();\n'
        '                            break;\n'
        '                        }\n'
        '                        Stage::Java(done, total, _) => {\n'
        '                            let pct = if total > 0 {\n'
        '                                60 + ((done as f64 / total as f64) * 15.0).round() as i32\n'
        '                            } else {\n'
        '                                62\n'
        '                            };\n'
        '                            set_headless_state(\n'
        '                                "java",\n'
        '                                pct.clamp(60, 75),\n'
        '                                &format!("Downloading Rust runtime ({}/{} MB)", done / 1_000_000, (total / 1_000_000).max(1)),\n'
        '                            );\n'
        '                        }\n'
        '                        Stage::Unpacking => set_headless_state("unpacking", 77, "Unpacking Rust runtime..."),\n'
        '                        Stage::Preparing(line) => {\n'
        '                            let frac = preparer::progress_fraction().clamp(0.0, 1.0);\n'
        '                            let pct = 78 + (frac * 19.0).round() as i32;\n'
        '                            let short: String = line.chars().take(64).collect();\n'
        '                            set_headless_state("preparing", pct.clamp(78, 97), &format!("Preparing Rust resources: {short}"));\n'
        '                        }\n'
        '                        Stage::Failed(err) => {\n'
        '                            set_headless_state("failed", 0, &err);\n'
        '                            HEADLESS_RUNNING.store(false, std::sync::atomic::Ordering::SeqCst);\n'
        '                            return;\n'
        '                        }\n'
        '                        Stage::Idle => {\n'
        '                            if resources_dir.join("sunrise-resources.json").is_file() {\n'
        '                                break;\n'
        '                            }\n'
        '                            set_headless_state("preparing", 78, "Preparing Rust resources...");\n'
        '                        }\n'
        '                    }\n'
        '                    std::thread::sleep(std::time::Duration::from_millis(250));\n'
        '                }\n'
        '            }\n'
        '            set_headless_state("done", 100, "Rust ready! Starting game...");\n'
        '            HEADLESS_RUNNING.store(false, std::sync::atomic::Ordering::SeqCst);\n'
        '        })\n'
        '        .ok();\n'
        '}\n'
        '\n'
        'pub fn poll_headless_prepare() -> String {\n'
        '    if let Ok(g) = HEADLESS_STATE.lock()\n'
        '        && let Some((stage, pct, msg)) = g.as_ref()\n'
        '    {\n'
        '        return format!("{stage}|{pct}|{}", msg.replace(\'|\', " ").replace("\\n", " "));\n'
        '    }\n'
        '    "idle|0|Idle".to_owned()\n'
        '}\n'
        '\n'
        'pub fn cancel_headless_prepare() {\n'
        '    HEADLESS_CANCEL.store(true, std::sync::atomic::Ordering::SeqCst);\n'
        '    HEADLESS_GEN.fetch_add(1, std::sync::atomic::Ordering::SeqCst);\n'
        '    HEADLESS_RUNNING.store(false, std::sync::atomic::Ordering::SeqCst);\n'
        '    crate::accounts::cancel_download();\n'
        '}\n'
        '\n'
        'pub fn port_java_mod(jar_path: PathBuf, game_dir: PathBuf) -> Result<(String, String), String> {\n'
        '    use sunrise_port_pack::check::{self, Verdict};\n'
        '    fn copy_tree(src: &Path, dst: &Path) -> Result<(), String> {\n'
        '        std::fs::create_dir_all(dst).map_err(|e| format!("{}: {e}", dst.display()))?;\n'
        '        for entry in std::fs::read_dir(src).map_err(|e| format!("{}: {e}", src.display()))? {\n'
        '            let entry = entry.map_err(|e| e.to_string())?;\n'
        '            let from = entry.path();\n'
        '            let to = dst.join(entry.file_name());\n'
        '            if entry.file_type().map_err(|e| e.to_string())?.is_dir() {\n'
        '                copy_tree(&from, &to)?;\n'
        '            } else {\n'
        '                std::fs::copy(&from, &to).map_err(|e| format!("{}: {e}", to.display()))?;\n'
        '            }\n'
        '        }\n'
        '        Ok(())\n'
        '    }\n'
        '    let staging = game_dir.join("sunrise-mods").join(".port-staging");\n'
        '    let _ = std::fs::remove_dir_all(&staging);\n'
        '    let check = check::check(&jar_path, &staging)?;\n'
        '    if check.verdict == Verdict::No {\n'
        '        let _ = std::fs::remove_dir_all(&staging);\n'
        '        return Err(format!("Not compatible with Rust: {}", check.summary));\n'
        '    }\n'
        '    let mod_id = check.mod_id.clone();\n'
        '    let target = game_dir.join("sunrise-mods").join(&mod_id);\n'
        '    let _ = std::fs::remove_dir_all(&target);\n'
        '    copy_tree(&staging.join("carry"), &target)?;\n'
        '    let _ = std::fs::remove_dir_all(&staging);\n'
        '    crate::ha_launcher::browser::java::set_enabled(&game_dir, &mod_id, true)?;\n'
        '    Ok((mod_id, check.summary))\n'
        '}',
    )

    android_lib_rs = root / "crates/sunrise-client/src/android_lib.rs"
    replace_exact(
        android_lib_rs,
        '        Err(error) => {\n'
        '            let _ = env.throw_new("java/io/IOException", error);\n'
        '            std::ptr::null_mut()\n'
        '        }\n'
        '    }\n'
        '}',
        '        Err(error) => {\n'
        '            let _ = env.throw_new("java/io/IOException", error);\n'
        '            std::ptr::null_mut()\n'
        '        }\n'
        '    }\n'
        '}\n'
        '\n'
        '#[unsafe(no_mangle)]\n'
        'extern "system" fn Java_io_github_juanluci_starling_RustPrepareService_nativeStartPrepare(\n'
        '    mut env: jni::JNIEnv,\n'
        '    _class: jni::objects::JClass,\n'
        '    private_dir: jni::objects::JString,\n'
        '    native_lib_dir: jni::objects::JString,\n'
        '    resources_dir: jni::objects::JString,\n'
        ') {\n'
        '    let Ok(p) = env.get_string(&private_dir) else { return; };\n'
        '    let Ok(l) = env.get_string(&native_lib_dir) else { return; };\n'
        '    let Ok(r) = env.get_string(&resources_dir) else { return; };\n'
        '    sunrise_client::android::start_headless_prepare(\n'
        '        String::from(p).into(),\n'
        '        String::from(l).into(),\n'
        '        String::from(r).into(),\n'
        '    );\n'
        '}\n'
        '\n'
        '#[unsafe(no_mangle)]\n'
        'extern "system" fn Java_io_github_juanluci_starling_RustPrepareService_nativePollPrepare(\n'
        '    env: jni::JNIEnv,\n'
        '    _class: jni::objects::JClass,\n'
        ') -> jni::sys::jstring {\n'
        '    let status = sunrise_client::android::poll_headless_prepare();\n'
        '    env.new_string(status).map_or(std::ptr::null_mut(), |s| s.into_raw())\n'
        '}\n'
        '\n'
        '#[unsafe(no_mangle)]\n'
        'extern "system" fn Java_io_github_juanluci_starling_RustPrepareService_nativeCancelPrepare(\n'
        '    _env: jni::JNIEnv,\n'
        '    _class: jni::objects::JClass,\n'
        ') {\n'
        '    sunrise_client::android::cancel_headless_prepare();\n'
        '}\n'
        '\n'
        '#[unsafe(no_mangle)]\n'
        'extern "system" fn Java_git_artdeell_nemesis_rust_RustClientManager_nativePortJavaMod(\n'
        '    mut env: jni::JNIEnv,\n'
        '    _class: jni::objects::JClass,\n'
        '    jar_path: jni::objects::JString,\n'
        '    game_dir: jni::objects::JString,\n'
        ') -> jni::sys::jstring {\n'
        '    let Ok(jar) = env.get_string(&jar_path) else {\n'
        '        return env.new_string("ERR|Invalid jar path").map_or(std::ptr::null_mut(), |s| s.into_raw());\n'
        '    };\n'
        '    let Ok(dir) = env.get_string(&game_dir) else {\n'
        '        return env.new_string("ERR|Invalid game folder").map_or(std::ptr::null_mut(), |s| s.into_raw());\n'
        '    };\n'
        '    let msg = match sunrise_client::android::port_java_mod(\n'
        '        String::from(jar).into(),\n'
        '        String::from(dir).into(),\n'
        '    ) {\n'
        '        Ok((id, summary)) => format!("OK|{id}|{}", summary.replace(\'|\', " ")),\n'
        '        Err(err) => format!("ERR|{}", err.replace(\'|\', " ")),\n'
        '    };\n'
        '    env.new_string(msg).map_or(std::ptr::null_mut(), |s| s.into_raw())\n'
        '}',
    )


STARLING_WATCHDOG = '\n\n/// Whether each export runs in a JVM of its own. Without it one JVM per lane stays alive with a\n/// 2 GiB heap (`worker.rs`), and a phone that cannot spare 2 GiB gives it less: the JVM then\n/// spends its time collecting where it should be exporting, and the preparation stands still at\n/// its first step. A JVM of its own gets the heap its own step asks for.\npub fn isolated_exports() -> bool {\n    SMALL_ANDROID && !matches!(max_heap_mib(), Some(cap) if cap >= 2048)\n}\n\n/// How long one exporter JVM may take: one still running after this is not progressing.\npub(crate) fn timeout() -> Duration {\n    if SMALL_ANDROID {\n        Duration::from_secs(20 * 60)\n    } else {\n        super::TIMEOUT\n    }\n}\n\n/// How long an exporter JVM may go without using the processor before it is stopped as stuck.\n/// A deadlock, or a crash handler waiting for a debugger, would otherwise hold the step for the\n/// whole of [`timeout`].\npub(crate) fn stall_timeout() -> Duration {\n    if SMALL_ANDROID {\n        Duration::from_secs(120)\n    } else {\n        Duration::from_secs(600)\n    }\n}\n\n/// Raised by [`cancel_exporters`]: an exporter asked after that reports the cancellation\n/// instead of running on. A JVM started later reads the new count and runs.\nstatic CANCELLED: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);\n\npub fn cancel_exporters() {\n    CANCELLED.fetch_add(1, std::sync::atomic::Ordering::SeqCst);\n}\n\nstatic LOG: std::sync::Mutex<Option<PathBuf>> = std::sync::Mutex::new(None);\n\n/// The log of the JVM about to run, for the message that says why it was stopped.\npub(crate) fn set_log(path: &Path) {\n    if let Ok(mut log) = LOG.lock() {\n        *log = Some(path.to_path_buf());\n    }\n}\n\n/// The end of the log of the exporter that ran last.\npub fn log_tail() -> String {\n    LOG.lock()\n        .ok()\n        .and_then(|log| log.clone())\n        .map_or_else(String::new, |path| tail(&path, 800))\n}\n\n/// A file\'s last `bytes`, as text.\nfn tail(path: &Path, bytes: u64) -> String {\n    let Ok(mut file) = fs::File::open(path) else {\n        return String::new();\n    };\n    let start = file\n        .metadata()\n        .map(|meta| meta.len())\n        .unwrap_or(0)\n        .saturating_sub(bytes);\n    if std::io::Seek::seek(&mut file, std::io::SeekFrom::Start(start)).is_err() {\n        return String::new();\n    }\n    let mut data = Vec::new();\n    if std::io::Read::read_to_end(&mut file, &mut data).is_err() {\n        return String::new();\n    }\n    String::from_utf8_lossy(&data).trim().to_owned()\n}\n\n/// The processor time a process used, in ticks; `None` when it cannot be read.\nfn cpu_ticks(pid: u32) -> Option<u64> {\n    let stat = fs::read_to_string(format!("/proc/{pid}/stat")).ok()?;\n    let fields: Vec<&str> = stat.split_once(\')\')?.1.split_whitespace().collect();\n    let user: u64 = fields.get(11)?.parse().ok()?;\n    let system: u64 = fields.get(12)?.parse().ok()?;\n    Some(user + system)\n}\n\n/// The memory a process has in use, in MiB, for the message that reports a stop.\nfn rss_mib(pid: u32) -> Option<u64> {\n    let status = fs::read_to_string(format!("/proc/{pid}/status")).ok()?;\n    let line = status.lines().find(|line| line.starts_with("VmRSS:"))?;\n    line.split_whitespace()\n        .nth(1)?\n        .parse::<u64>()\n        .ok()\n        .map(|kb| kb / 1024)\n}\n\n/// Watches one exporter JVM: [`Watch::check`] fails once it has gone [`stall_timeout`] without\n/// using the processor, or ran for [`timeout`]. The error says which, and what it wrote last.\npub(crate) struct Watch {\n    pid: u32,\n    generation: u64,\n    started: Instant,\n    ticks: Option<u64>,\n    active: Instant,\n}\n\nimpl Watch {\n    pub(crate) fn new(pid: u32, started: Instant) -> Self {\n        Self {\n            pid,\n            generation: CANCELLED.load(std::sync::atomic::Ordering::SeqCst),\n            started,\n            ticks: cpu_ticks(pid),\n            active: Instant::now(),\n        }\n    }\n\n    /// `Ok` while the JVM may keep running.\n    pub(crate) fn check(&mut self) -> Result<(), String> {\n        if CANCELLED.load(std::sync::atomic::Ordering::SeqCst) != self.generation {\n            return Err("The Rust preparation was cancelled".into());\n        }\n        match cpu_ticks(self.pid) {\n            Some(ticks) if Some(ticks) != self.ticks => {\n                self.ticks = Some(ticks);\n                self.active = Instant::now();\n            }\n            // Unreadable: it may be working, so only the time limit below bounds it.\n            None => self.active = Instant::now(),\n            _ => {}\n        }\n        let idle = self.active.elapsed();\n        if idle > stall_timeout() {\n            return Err(format!(\n                "the exporter stopped responding ({}s without using the processor, \\\n                 {} MiB in use){}",\n                idle.as_secs(),\n                rss_mib(self.pid).unwrap_or(0),\n                evidence(),\n            ));\n        }\n        let elapsed = self.started.elapsed();\n        if elapsed > timeout() {\n            return Err(format!(\n                "the exporter took over {} minutes and was stopped ({} MiB in use){}",\n                elapsed.as_secs() / 60,\n                rss_mib(self.pid).unwrap_or(0),\n                evidence(),\n            ));\n        }\n        Ok(())\n    }\n}\n\n/// The end of the exporter\'s log, when it wrote something.\nfn evidence() -> String {\n    let tail = log_tail();\n    if tail.is_empty() {\n        String::new()\n    } else {\n        format!("\\nIts last output:\\n{tail}")\n    }\n}\n'


def patch_prepare_watchdog(root: Path) -> None:
    """A preparation must finish or say why. An exporter JVM that hangs, thrashes or is stopped
    by Android may not hold the dialog at one percentage: `java.rs` and `worker.rs` each waited
    an hour for one, and a phone whose exporter cannot get the memory it asks for never got that
    far."""
    starling_rs = root / "crates/sunrise-prepare/src/java/starling.rs"
    replace_exact(
        starling_rs,
        '    if let Some(cap) = limit.filter(|cap| bytes.is_none_or(|n| n > cap * 1024 * 1024)) {\n'
        '        format!("-Xmx{cap}M")\n'
        '    } else {\n'
        '        format!("-Xmx{heap}")\n'
        '    }\n'
        '}',
        '    if let Some(cap) = limit.filter(|cap| bytes.is_none_or(|n| n > cap * 1024 * 1024)) {\n'
        '        format!("-Xmx{cap}M")\n'
        '    } else {\n'
        '        format!("-Xmx{heap}")\n'
        '    }\n'
        '}' + STARLING_WATCHDOG,
    )

    # 1. Every JVM `java.rs` starts: stopped when it stops working, or when it is cancelled.
    java_rs = root / "crates/sunrise-prepare/src/java.rs"
    replace_exact(
        java_rs,
        '    let start = Instant::now();\n'
        '    loop {\n'
        '        if let Some(status) = child.try_wait().map_err(|e| e.to_string())? {\n'
        '            return if status.success() {\n'
        '                Ok(())\n'
        '            } else {\n'
        '                Err(format!("{program} failed ({status})"))\n'
        '            };\n'
        '        }\n'
        '        if start.elapsed() > TIMEOUT {\n'
        '            let _ = child.kill();\n'
        '            let _ = child.wait();\n'
        '            return Err(format!("{program} took over an hour and was stopped"));\n'
        '        }\n'
        '        std::thread::sleep(Duration::from_millis(50));\n'
        '    }\n',
        '    let start = Instant::now();\n'
        '    let mut watch = starling::Watch::new(child.id(), start);\n'
        '    let mut checks = 0u32;\n'
        '    loop {\n'
        '        if let Some(status) = child.try_wait().map_err(|e| e.to_string())? {\n'
        '            return if status.success() {\n'
        '                Ok(())\n'
        '            } else {\n'
        '                Err(format!("{program} failed ({status})"))\n'
        '            };\n'
        '        }\n'
        '        checks = checks.wrapping_add(1);\n'
        '        if checks % 10 == 0 {\n'
        '            if let Err(reason) = watch.check() {\n'
        '                let _ = child.kill();\n'
        '                let _ = child.wait();\n'
        '                return Err(reason);\n'
        '            }\n'
        '        }\n'
        '        std::thread::sleep(Duration::from_millis(50));\n'
        '    }\n',
    )

    # 2. The JVM a lane keeps alive answers through a pipe: wait for that answer in steps, so a
    #    worker that hangs before its first one (it bootstraps vanilla first) is stopped too.
    worker_rs = root / "crates/sunrise-prepare/src/worker.rs"
    replace_exact(
        worker_rs,
        '        let reply = self\n'
        '            .replies\n'
        '            .recv_timeout(std::time::Duration::from_secs(3600))\n'
        '            .map_err(|e| format!("Exporter JVM stopped or timed out: {e}"))?\n'
        '            .map_err(|e| e.to_string())?;\n',
        '        let mut watch = java::Watch::new(self.child.id(), std::time::Instant::now());\n'
        '        let reply = loop {\n'
        '            match self\n'
        '                .replies\n'
        '                .recv_timeout(std::time::Duration::from_millis(500))\n'
        '            {\n'
        '                Ok(Ok(reply)) => break reply,\n'
        '                Ok(Err(error)) => {\n'
        '                    return Err(format!("Exporter JVM stopped or timed out: {error}"));\n'
        '                }\n'
        '                Err(mpsc::RecvTimeoutError::Timeout) => {\n'
        '                    if let Some(status) = self.child.try_wait().map_err(|e| e.to_string())? {\n'
        '                        return Err(format!(\n'
        '                            "Exporter JVM stopped ({status}) while running {main}"\n'
        '                        ));\n'
        '                    }\n'
        '                    if let Err(reason) = watch.check() {\n'
        '                        let _ = self.child.kill();\n'
        '                        let _ = self.child.wait();\n'
        '                        return Err(reason);\n'
        '                    }\n'
        '                }\n'
        '                Err(e) => return Err(format!("Exporter JVM stopped or timed out: {e}")),\n'
        '            }\n'
        '        };\n',
    )

    # 3. What the rest of the program needs: the log of the JVM that runs now, and a way to stop
    #    the JVMs of a preparation that the player cancelled.
    lib_rs = root / "crates/sunrise-prepare/src/lib.rs"
    replace_exact(
        lib_rs,
        '        log: &fs::File,\n'
        '        log_path: &Path,\n'
        '    ) -> Result<(), String> {\n'
        '        let classes = self.bundle()?.join(if side == CLIENT_SIDE {\n',
        '        log: &fs::File,\n'
        '        log_path: &Path,\n'
        '    ) -> Result<(), String> {\n'
        '        java::set_log(log_path);\n'
        '        let classes = self.bundle()?.join(if side == CLIENT_SIDE {\n',
    )
    replace_exact(
        lib_rs,
        '/// Prepares the resources; returns their folder (`resources_dir`).\n',
        '/// Stops the exporter JVMs of the preparation running now: it reports a cancellation\n'
        '/// instead of keeping the processor and the battery until it is done.\n'
        'pub fn cancel_exporters() {\n'
        '    java::cancel_exporters();\n'
        '}\n'
        '\n'
        '/// The end of the log of the exporter that ran last, for a launcher\'s failure message.\n'
        'pub fn exporter_log_tail() -> String {\n'
        '    java::log_tail()\n'
        '}\n'
        '\n'
        '/// Whether this device runs each export in a JVM of its own.\n'
        'pub fn isolated_exports() -> bool {\n'
        '    java::isolated_exports()\n'
        '}\n'
        '\n'
        '/// Prepares the resources; returns their folder (`resources_dir`).\n',
    )

    # 4. The headless preparation on Android: one JVM per export where the phone has no 2 GiB to
    #    keep one alive, a message that says how long the step running now has been running, and
    #    a cancel that reaches the JVMs.
    android_rs = root / "crates/sunrise-client/src/android.rs"
    replace_exact(
        android_rs,
        '        std::env::set_var("SUNRISE_NO_DISCORD", "1");\n',
        '        std::env::set_var("SUNRISE_NO_DISCORD", "1");\n'
        '        if sunrise_prepare::isolated_exports() {\n'
        '            std::env::set_var("SUNRISE_PREPARE_ISOLATED", "1");\n'
        '        }\n',
    )
    replace_exact(
        android_rs,
        'fn set_headless_state(stage: &str, pct: i32, message: &str) {\n'
        '    if let Ok(mut g) = HEADLESS_STATE.lock() {\n'
        '        *g = Some((stage.to_owned(), pct.clamp(0, 100), message.to_owned()));\n'
        '    }\n'
        '}\n',
        'fn set_headless_state(stage: &str, pct: i32, message: &str) {\n'
        '    if let Ok(mut g) = HEADLESS_STATE.lock() {\n'
        '        *g = Some((stage.to_owned(), pct.clamp(0, 100), message.to_owned()));\n'
        '    }\n'
        '}\n'
        '\n'
        '/// When the step showing now began. Its message says how long it has been running, so a\n'
        '/// slow phone\'s preparation looks alive instead of stuck at one percentage.\n'
        'static STAGE_SINCE: std::sync::Mutex<Option<(String, std::time::Instant)>> =\n'
        '    std::sync::Mutex::new(None);\n'
        '\n'
        'fn stage_waited(line: &str) -> String {\n'
        '    let now = std::time::Instant::now();\n'
        '    let since = STAGE_SINCE.lock().ok().and_then(|mut since| {\n'
        '        if since\n'
        '            .as_ref()\n'
        '            .is_some_and(|(seen, _)| seen.as_str() == line)\n'
        '        {\n'
        '            since.as_ref().map(|(_, at)| *at)\n'
        '        } else {\n'
        '            *since = Some((line.to_owned(), now));\n'
        '            Some(now)\n'
        '        }\n'
        '    });\n'
        '    since.map_or_else(String::new, |at| {\n'
        '        let secs = at.elapsed().as_secs();\n'
        '        format!(" ({}m {:02}s)", secs / 60, secs % 60)\n'
        '    })\n'
        '}\n',
    )
    replace_exact(
        android_rs,
        '                            let short: String = line.chars().take(64).collect();\n'
        '                            set_headless_state("preparing", pct.clamp(78, 97), &format!("Preparing Rust resources: {short}"));\n',
        '                            let short: String = line.chars().take(64).collect();\n'
        '                            set_headless_state(\n'
        '                                "preparing",\n'
        '                                pct.clamp(78, 97),\n'
        '                                &format!(\n'
        '                                    "Preparing Rust resources: {short}{}",\n'
        '                                    stage_waited(&line)\n'
        '                                ),\n'
        '                            );\n',
    )
    replace_exact(
        android_rs,
        'pub fn cancel_headless_prepare() {\n'
        '    HEADLESS_CANCEL.store(true, std::sync::atomic::Ordering::SeqCst);\n',
        'pub fn cancel_headless_prepare() {\n'
        '    HEADLESS_CANCEL.store(true, std::sync::atomic::Ordering::SeqCst);\n'
        '    sunrise_prepare::cancel_exporters();\n',
    )


def patch_launcher_cape(root: Path) -> None:
    """A cape equipped in the launcher is the one the game draws.

    The game keeps its own cape choice per profile (Options > Skin Customization) and hides every
    cape while `modelPart_cape` is off, which a fresh options.txt is. The launcher equips a cape
    by writing `nemesis-cape.png` into the game folder — that file is the player's most recent
    choice, so it outranks what an earlier session remembered, and it turns the model part on
    (the game rewrites options.txt from memory, so a cape equipped mid-session would otherwise
    stay hidden until the player found the option)."""
    status_client_rs = root / "crates/sunrise-client-gameplay/src/game/network/remote/status_client.rs"
    replace_exact(
        status_client_rs,
        '            let show_cape = self.client.settings.file.bool("modelPart_cape");\n',
        '            let mut show_cape = self.client.settings.file.bool("modelPart_cape");\n'
        '            // Nemesis: a cape equipped in the launcher is worn. The launcher writes the\n'
        '            // option too, but the game rewrites options.txt from memory, so a cape\n'
        '            // equipped since the game last read the file must still show.\n'
        '            if !show_cape\n'
        '                && sunrise_gameplay_common::game::options_path()\n'
        '                    .parent()\n'
        '                    .map(|dir| dir.join("nemesis-cape.png").is_file())\n'
        '                    .unwrap_or(false)\n'
        '            {\n'
        '                show_cape = true;\n'
        '            }\n',
    )

    wardrobe_rs = root / "crates/sunrise-client-gameplay/src/game/starling/own_skin/wardrobe.rs"
    replace_exact(
        wardrobe_rs,
        '        let choice = CapeChoice::load(&Self::player_dir(), key.as_deref()).unwrap_or_default();\n'
        '        let image = Self::cape_image(&choice).ok().flatten();\n',
        '        let mut choice = CapeChoice::load(&Self::player_dir(), key.as_deref()).unwrap_or_default();\n'
        '        // Nemesis: the launcher writes nemesis-cape.png when a cape is equipped there and\n'
        '        // deletes it when the cape is taken off, so the file is the player\'s most recent\n'
        '        // choice. It outranks what the wardrobe remembers from an earlier session in the\n'
        '        // game, which used to keep the launcher\'s cape from ever appearing.\n'
        '        if Self::player_dir().join("nemesis-cape.png").is_file() {\n'
        '            choice = CapeChoice::Local("nemesis-cape".to_string());\n'
        '        }\n'
        '        let image = Self::cape_image(&choice).ok().flatten();\n',
    )
    replace_exact(
        wardrobe_rs,
        '    fn cape_image(choice: &CapeChoice) -> Result<Option<Vec<u8>>, String> {\n'
        '        let CapeChoice::Local(id) = choice else {\n'
        '            return Ok(None);\n'
        '        };\n'
        '        let path = Library::image(&Self::wardrobe_root(), id)?;\n'
        '        Self::decode_cape(&path).map(Some)\n'
        '    }\n',
        '    fn cape_image(choice: &CapeChoice) -> Result<Option<Vec<u8>>, String> {\n'
        '        let CapeChoice::Local(id) = choice else {\n'
        '            return Ok(None);\n'
        '        };\n'
        '        // The launcher\'s cape is not in the wardrobe\'s library: it sits in the game folder.\n'
        '        let launcher_cape = Self::player_dir().join("nemesis-cape.png");\n'
        '        if id == "nemesis-cape" && launcher_cape.is_file() {\n'
        '            return Self::decode_cape(&launcher_cape).map(Some);\n'
        '        }\n'
        '        let path = Library::image(&Self::wardrobe_root(), id)?;\n'
        '        Self::decode_cape(&path).map(Some)\n'
        '    }\n',
    )


def patch_connect_cancel_touch(root: Path) -> None:
    """ConnectScreen ("Connecting to the server...", with Cancel) and ServerReconfigScreen are
    drawn over the empty world the connection feeds, while the game is still `Screen::Playing`:
    `pad_in_menu()` says "gameplay" there, so `mobile_touch` took a tap on Cancel for a touch on
    the world (a camera turn, an attack) and never made it the click the button waits for. The
    Cancel was drawn and never answered.

    The touch takes the menu path while one of those screens shows a button: `android_menu_touch`
    turns it into the cursor move and the press the click handlers read."""
    rs = root / "crates/sunrise-client-gameplay/src/game/starling/mobile_controls/mod.rs"
    replace_exact(
        rs,
        "        let in_menu = self.pad_in_menu();\n"
        "        self.client.mobile.controls.in_menu =\n"
        "            in_menu && !(self.client.screen == Screen::Options && self.options_waiting_for_key());\n",
        "        // ConnectScreen's Cancel and ServerReconfigScreen's Disconnect are screen buttons\n"
        "        // over the world the connection feeds, with the game still `Screen::Playing`: a tap\n"
        "        // on them must be the menu's, or it turns the camera instead of answering.\n"
        "        let in_menu = self.pad_in_menu() || self.connect_screen_button_up();\n"
        "        self.client.mobile.controls.in_menu =\n"
        "            in_menu && !(self.client.screen == Screen::Options && self.options_waiting_for_key());\n",
    )

    # The connect screens are the one case of a button over `Screen::Playing`; the game is told
    # so in one place, beside the click handler that answers it.
    replace_exact(
        rs,
        "    fn android_label_typing(&mut self, out: &Output) -> bool {\n",
        "    /// Whether ConnectScreen's Cancel or ServerReconfigScreen's Disconnect is on screen:\n"
        "    /// buttons over the world a connection feeds, which a touch must reach as clicks.\n"
        "    fn connect_screen_button_up(&self) -> bool {\n"
        "        self.remote_loading()\n"
        "            && (self.connect_cancel(self.gui_size()).is_some()\n"
        "                || self.client.remote.as_ref().is_some_and(|r| r.reconfiguring.is_some()))\n"
        "    }\n"
        "\n"
        "    fn android_label_typing(&mut self, out: &Output) -> bool {\n",
    )


def patch_shared_folder_repair(root: Path) -> None:
    """The engine adopts shared storage as the game folder as soon as it holds options.txt, and
    moves the player's files there at a start. A launcher that wrote a setting into that folder
    first (the launcher's own settings pages write options.txt) made it look adopted while the
    player's files were still in the app's own folder: the next start opened an empty game folder,
    and the player lost their worlds, settings and controls. Whatever is missing on the shared
    side is now brought over; nothing overwrites what is there already."""
    android_rs = root / "crates/sunrise-client/src/android.rs"
    replace_exact(
        android_rs,
        '    hide_from_gallery(shared);\n'
        '    shared.clone()\n'
        '}\n',
        '    // The launcher may have written a setting here before the game moved the player\'s files\n'
        '    // over (its own settings pages write options.txt, which is what makes this folder look\n'
        '    // adopted): the game then opened a folder with settings in it and none of the player\'s.\n'
        '    // Bring over what is missing; what is here already stays as it is.\n'
        '    if shared.join("options.txt").exists() && private.join("options.txt").exists() {\n'
        '        for name in MOVED_TOO.iter().chain(PLAYER_FILES).copied() {\n'
        '            let from = private.join(name);\n'
        '            let to = shared.join(name);\n'
        '            if from.exists() && !to.exists() {\n'
        '                if let Err(e) = copy_tree(&from, &to) {\n'
        '                    notes.push(format!(\n'
        '                        "Sunrise: could not bring {} to {}: {e}",\n'
        '                        from.display(),\n'
        '                        to.display()\n'
        '                    ));\n'
        '                }\n'
        '            }\n'
        '        }\n'
        '    }\n'
        '    hide_from_gallery(shared);\n'
        '    shared.clone()\n'
        '}\n',
    )


def patch_boot_splash(root: Path) -> None:
    boot_png = Path(__file__).resolve().parent / "boot_splash.png"
    if not boot_png.is_file():
        raise RuntimeError(f"Missing boot splash asset: {boot_png}")

    render_src = root / "crates/sunrise-client-render/src"
    shutil.copy2(boot_png, render_src / "boot_splash.png")

    boot_splash_rs = render_src / "boot_splash.rs"
    boot_splash_rs.write_text(
        '//! Nemesis minimalist boot splash (`boot_splash.png`).\n\n'
        'pub const SPRITE: &str = "nemesis/boot_splash";\n'
        'pub const BG_HEX: u32 = 0x0A0B0F;\n'
        'const PNG: &[u8] = include_bytes!("boot_splash.png");\n\n'
        'pub fn decoded() -> (u32, u32, Vec<u8>) {\n'
        '    crate::hud::decode_bytes(PNG).expect("Nemesis boot splash is valid PNG")\n'
        '}\n\n'
        '/// Half-resolution (2x2 box-filtered) splash for the runtime HUD atlas.\n'
        'pub fn image() -> std::iter::Once<(String, u32, u32, Vec<u8>)> {\n'
        '    let (w, h, rgba) = decoded();\n'
        '    let hw = (w / 2).max(1);\n'
        '    let hh = (h / 2).max(1);\n'
        '    let mut out = vec![0u8; (hw * hh * 4) as usize];\n'
        '    for y in 0..hh {\n'
        '        for x in 0..hw {\n'
        '            let mut acc = [0u32; 4];\n'
        '            for dy in 0..2 {\n'
        '                for dx in 0..2 {\n'
        '                    let sx = (x * 2 + dx).min(w - 1);\n'
        '                    let sy = (y * 2 + dy).min(h - 1);\n'
        '                    let i = ((sy * w + sx) * 4) as usize;\n'
        '                    for c in 0..4 {\n'
        '                        acc[c] += u32::from(rgba[i + c]);\n'
        '                    }\n'
        '                }\n'
        '            }\n'
        '            let o = ((y * hw + x) * 4) as usize;\n'
        '            for c in 0..4 {\n'
        '                out[o + c] = (acc[c] / 4) as u8;\n'
        '            }\n'
        '        }\n'
        '    }\n'
        '    std::iter::once((SPRITE.to_owned(), hw, hh, out))\n'
        '}\n'
    )

    lib_rs = render_src / "lib.rs"
    replace_exact(
        lib_rs,
        'pub mod mark_sprite;',
        'pub mod boot_splash;\npub mod mark_sprite;',
    )

    atlas_rs = render_src / "hud/atlas.rs"
    # v0.9.3 atlas is 2048x1536 with text_rows = 1024 (runtime ui-text) and glyph rows 1033..1536.
    # Grow the atlas to 2048 rows and place the splash in the new 1536..2048 band (512 rows, the
    # half-res splash is 688x384), so the glyph region keeps upstream's exact 503-row size.
    replace_exact(
        atlas_rs,
        '        let (width, height) = (2048, 1536);\n'
        '        let text_rows = 1024;\n'
        '        let glyph_top = text_rows + 9;\n',
        '        let (width, height) = (2048, 2048);\n'
        '        let text_rows = 1024;\n'
        '        let glyph_top = text_rows + 9;\n'
        '        let splash_top = 1536;\n'
        '        let glyph_rows = splash_top - glyph_top;\n',
    )
    replace_exact(
        atlas_rs,
        '        sprites.insert(\n'
        '            "sunrise/ui-text".into(),\n'
        '            rect(0, 0, width, text_rows, width, text_rows),\n'
        '        );\n'
        '        let white = sprites["sunrise/white"];',
        '        sprites.insert(\n'
        '            "sunrise/ui-text".into(),\n'
        '            rect(0, 0, width, text_rows, width, text_rows),\n'
        '        );\n'
        '        let (sw, sh, srgba) = crate::boot_splash::decoded();\n'
        '        let cw = sw.min(width);\n'
        '        let ch = sh.min(height - splash_top);\n'
        '        for row in 0..ch {\n'
        '            let src = (row * sw * 4) as usize;\n'
        '            let dst = ((splash_top + row) * width * 4) as usize;\n'
        '            pixels[dst..dst + (cw * 4) as usize]\n'
        '                .copy_from_slice(&srgba[src..src + (cw * 4) as usize]);\n'
        '        }\n'
        '        sprites.insert(\n'
        '            crate::boot_splash::SPRITE.into(),\n'
        '            rect(0, splash_top, cw, splash_top + ch, sw, sh),\n'
        '        );\n'
        '        let white = sprites["sunrise/white"];',
    )
    replace_exact(
        atlas_rs,
        '                (glyph_top, height - glyph_top),',
        '                (glyph_top, glyph_rows),',
    )

    atlas_pack_rs = render_src / "hud/atlas_pack.rs"
    replace_exact(
        atlas_pack_rs,
        '        for image in crate::mark_sprite::image() {\n'
        '            if !images.iter().any(|i| i.0 == image.0) {\n'
        '                images.push(image);\n'
        '            }\n'
        '        }',
        '        for image in crate::mark_sprite::image() {\n'
        '            if !images.iter().any(|i| i.0 == image.0) {\n'
        '                images.push(image);\n'
        '            }\n'
        '        }\n'
        '        for image in crate::boot_splash::image() {\n'
        '            if !images.iter().any(|i| i.0 == image.0) {\n'
        '                images.push(image);\n'
        '            }\n'
        '        }',
    )

    splash_fn = (
        '    batch.fill(\n'
        '        atlas,\n'
        '        0.0,\n'
        '        0.0,\n'
        '        batch.width,\n'
        '        batch.height,\n'
        '        color::hex(sunrise_client_render::boot_splash::BG_HEX, 255),\n'
        '    );\n'
        '    if let Some(sprite) = atlas.sprites.get(sunrise_client_render::boot_splash::SPRITE) {\n'
        '        let aspect = sprite.w as f32 / sprite.h.max(1) as f32;\n'
        '        let max_w = (batch.width * 0.72).max(160.0);\n'
        '        let max_h = (batch.height * 0.72).max(90.0);\n'
        '        let (draw_w, draw_h) = if max_w / max_h > aspect {\n'
        '            (max_h * aspect, max_h)\n'
        '        } else {\n'
        '            (max_w, max_w / aspect)\n'
        '        };\n'
        '        let x = ((batch.width - draw_w) * 0.5).round();\n'
        '        let y = ((batch.height - draw_h) * 0.5).round();\n'
        '        batch.rect_uv(x, y, draw_w, draw_h, *sprite, u32::MAX);\n'
        '    }'
    )

    ui_theme_rs = root / "crates/sunrise-client/src/ui_theme.rs"
    replace_exact(
        ui_theme_rs,
        'pub fn draw_boot(atlas: &HudAtlas, batch: &mut HudBatch, logs: &[String]) {\n'
        '    // Pure black under everything: the frame\'s panorama (the title artwork\n'
        '    // once the bundle is in) must not leak through.\n'
        '    batch.fill(\n'
        '        atlas,\n'
        '        0.0,\n'
        '        0.0,\n'
        '        batch.width,\n'
        '        batch.height,\n'
        '        color::hex(0x000000, 255),\n'
        '    );\n'
        '    wordmark(atlas, batch);\n'
        '    draw_boot_log(atlas, batch, logs);\n'
        '}',
        'pub fn draw_boot(atlas: &HudAtlas, batch: &mut HudBatch, _logs: &[String]) {\n'
        f'{splash_fn}\n'
        '}\n\n'
        '#[allow(dead_code)]',
    )
    replace_exact(
        ui_theme_rs,
        'pub fn draw_boot_log(atlas: &HudAtlas, batch: &mut HudBatch, logs: &[String]) {\n'
        '    if logs.is_empty() {\n'
        '        return;\n'
        '    }',
        '#[allow(unreachable_code)]\n'
        'pub fn draw_boot_log(atlas: &HudAtlas, batch: &mut HudBatch, logs: &[String]) {\n'
        '    if true {\n'
        '        let _ = (atlas, batch, logs);\n'
        '        return;\n'
        '    }',
    )

    act_rs = root / "crates/sunrise-client/src/android_control_theme.rs"
    replace_exact(
        act_rs,
        'pub fn draw_boot(atlas: &HudAtlas, batch: &mut HudBatch, logs: &[String]) {\n'
        '    // Pure black under everything: the frame\'s panorama (the title artwork\n'
        '    // once the bundle is in) must not leak through.\n'
        '    batch.fill(\n'
        '        atlas,\n'
        '        0.0,\n'
        '        0.0,\n'
        '        batch.width,\n'
        '        batch.height,\n'
        '        color::hex(0x000000, 255),\n'
        '    );\n'
        '    wordmark(atlas, batch);\n'
        '    draw_boot_log(atlas, batch, logs);\n'
        '}',
        'pub fn draw_boot(atlas: &HudAtlas, batch: &mut HudBatch, _logs: &[String]) {\n'
        f'{splash_fn}\n'
        '}\n\n'
        '#[allow(dead_code)]',
    )
    replace_exact(
        act_rs,
        'pub fn draw_boot_log(atlas: &HudAtlas, batch: &mut HudBatch, logs: &[String]) {\n'
        '    if logs.is_empty() {\n'
        '        return;\n'
        '    }',
        '#[allow(unreachable_code)]\n'
        'pub fn draw_boot_log(atlas: &HudAtlas, batch: &mut HudBatch, logs: &[String]) {\n'
        '    if true {\n'
        '        let _ = (atlas, batch, logs);\n'
        '        return;\n'
        '    }',
    )


def patch_accounts_sync(root: Path) -> None:
    sa_lib = root / "crates/starling-account/src/lib.rs"
    replace_exact(
        sa_lib,
        '/// The selected account with a token good for playing, renewed (and saved) if needed: what the\n'
        '/// game asks for when it starts, and again before joining a server.',
        '/// Imports or updates a synced online profile from Nemesis Launcher (`nemesis-accounts-sync.json`).\n'
        '#[allow(clippy::too_many_arguments)]\n'
        'pub fn import_synced_account(\n'
        '    dir: &Path,\n'
        '    store: &dyn SecretStore,\n'
        '    provider: Provider,\n'
        '    uuid: &str,\n'
        '    name: &str,\n'
        '    access_token: &str,\n'
        '    refresh_token: &str,\n'
        '    expires_at: u64,\n'
        '    xuid: Option<String>,\n'
        '    select: bool,\n'
        ') -> Result<(), String> {\n'
        '    let _lock = account_lock();\n'
        '    let mut list = Accounts::load(dir);\n'
        '    let prev_selected = list.selected.clone();\n'
        '    let prev_offline_selected = list.offline_selected.clone();\n'
        '    let undashed = uuid.replace(\'-\', "").to_lowercase();\n'
        '    let tmp_key = match provider {\n'
        '        Provider::Microsoft => undashed.clone(),\n'
        '        Provider::Ely => format!("ely{undashed}"),\n'
        '    };\n'
        '    let existing = list.accounts.iter().find(|a| a.key() == tmp_key).cloned();\n'
        '    let account = Account {\n'
        '        provider,\n'
        '        uuid: undashed,\n'
        '        name: name.to_owned(),\n'
        '        skin: existing.as_ref().and_then(|a| a.skin.clone()),\n'
        '        cape: existing.as_ref().and_then(|a| a.cape.clone()),\n'
        '    };\n'
        '    let secrets = Secrets {\n'
        '        provider,\n'
        '        refresh_token: refresh_token.to_owned(),\n'
        '        minecraft_token: access_token.to_owned(),\n'
        '        minecraft_expires_at: expires_at,\n'
        '        xuid,\n'
        '    };\n'
        '    list.add(store, account, &secrets)?;\n'
        '    if !select {\n'
        '        list.selected = prev_selected;\n'
        '        list.offline_selected = prev_offline_selected;\n'
        '    }\n'
        '    list.save(dir)\n'
        '}\n\n'
        '/// Imports an offline profile from Nemesis Launcher (`nemesis-accounts-sync.json`).\n'
        'pub fn import_synced_offline(dir: &Path, name: &str, select: bool) -> Result<(), String> {\n'
        '    let name = name.trim();\n'
        '    if !valid_offline_name(name) {\n'
        '        return Ok(());\n'
        '    }\n'
        '    let _lock = account_lock();\n'
        '    let mut list = Accounts::load(dir);\n'
        '    if !list.offline.iter().any(|n| n == name) {\n'
        '        list.offline.push(name.to_owned());\n'
        '    }\n'
        '    if select {\n'
        '        list.offline_selected = Some(name.to_owned());\n'
        '        list.selected = None;\n'
        '    }\n'
        '    list.save(dir)\n'
        '}\n\n'
        '/// The selected account with a token good for playing, renewed (and saved) if needed: what the\n'
        '/// game asks for when it starts, and again before joining a server.',
    )

    acc_rs = root / "crates/sunrise-client/src/accounts.rs"
    replace_exact(
        acc_rs,
        '/// Saved profiles, including offline names; metadata only, never credentials.\n'
        'pub fn profiles() -> starling_account::Accounts {\n'
        '    shared()\n'
        '        .profiles\n'
        '        .get_or_insert_with(|| starling_account::Accounts::load(&dir()))\n'
        '        .clone()\n'
        '}',
        '/// Imports `nemesis-accounts-sync.json` written by Nemesis Launcher into SealedStore.\n'
        'pub fn sync_from_launcher() {\n'
        '    use std::sync::atomic::AtomicU64;\n'
        '    static LAST_SYNC_MS: AtomicU64 = AtomicU64::new(0);\n'
        '    let candidates = [\n'
        '        crate::logging::private_home().join("nemesis-accounts-sync.json"),\n'
        '        crate::logging::private_home().join("starling").join("nemesis-accounts-sync.json"),\n'
        '        crate::logging::game_home().join("nemesis-accounts-sync.json"),\n'
        '    ];\n'
        '    let Some(raw) = candidates.iter().find_map(|p| std::fs::read_to_string(p).ok()) else {\n'
        '        return;\n'
        '    };\n'
        '    let Ok(json) = serde_json::from_str::<serde_json::Value>(&raw) else {\n'
        '        return;\n'
        '    };\n'
        '    let stamp = json.get("updated_at_ms").and_then(|v| v.as_u64()).unwrap_or(1);\n'
        '    let prev = LAST_SYNC_MS.load(Ordering::Relaxed);\n'
        '    if stamp <= prev {\n'
        '        return;\n'
        '    }\n'
        '    let sel_type = json.get("selected_type").and_then(|v| v.as_str()).unwrap_or("");\n'
        '    let sel_key = json\n'
        '        .get("selected_key")\n'
        '        .and_then(|v| v.as_str())\n'
        '        .unwrap_or("")\n'
        '        .replace(\':\', "");\n'
        '    let st = store();\n'
        '    let acc_dir = dir();\n'
        '    if let Some(arr) = json.get("accounts").and_then(|v| v.as_array()) {\n'
        '        for item in arr {\n'
        '            let Some(name) = item.get("name").and_then(|v| v.as_str()) else { continue };\n'
        '            let uuid = item.get("uuid").and_then(|v| v.as_str()).unwrap_or("").replace(\'-\', "").to_lowercase();\n'
        '            let access = item.get("access_token").and_then(|v| v.as_str()).unwrap_or("");\n'
        '            let refresh = item.get("refresh_token").and_then(|v| v.as_str()).unwrap_or("");\n'
        '            let expires_at = item.get("expires_at").and_then(|v| v.as_u64()).unwrap_or(0);\n'
        '            let xuid = item.get("xuid").and_then(|v| v.as_str()).map(str::to_owned);\n'
        '            let is_ely = item.get("provider").and_then(|v| v.as_str()) == Some("ely");\n'
        '            let provider = if is_ely { Provider::Ely } else { Provider::Microsoft };\n'
        '            let key = if is_ely { format!("ely{uuid}") } else { uuid.clone() };\n'
        '            let select = sel_type != "offline" && !sel_key.is_empty() && sel_key == key;\n'
        '            let _ = starling_account::import_synced_account(\n'
        '                &acc_dir, st.as_ref(), provider, &uuid, name, access, refresh, expires_at, xuid, select,\n'
        '            );\n'
        '        }\n'
        '    }\n'
        '    if let Some(arr) = json.get("offline").and_then(|v| v.as_array()) {\n'
        '        for item in arr {\n'
        '            let Some(name) = item.as_str() else { continue };\n'
        '            let select = sel_type == "offline" && sel_key == name;\n'
        '            let _ = starling_account::import_synced_offline(&acc_dir, name, select);\n'
        '        }\n'
        '    }\n'
        '    LAST_SYNC_MS.store(stamp, Ordering::Relaxed);\n'
        '    shared().profiles = Some(starling_account::Accounts::load(&acc_dir));\n'
        '}\n\n'
        '/// Saved profiles, including offline names; metadata only, never credentials.\n'
        'pub fn profiles() -> starling_account::Accounts {\n'
        '    sync_from_launcher();\n'
        '    shared()\n'
        '        .profiles\n'
        '        .get_or_insert_with(|| starling_account::Accounts::load(&dir()))\n'
        '        .clone()\n'
        '}',
    )
    replace_exact(
        acc_rs,
        'pub fn resume() {\n'
        '    if profiles().player().is_none() {\n'
        '        return;\n'
        '    }',
        'pub fn resume() {\n'
        '    sync_from_launcher();\n'
        '    if profiles().player().is_none() {\n'
        '        return;\n'
        '    }',
    )


def patch_options_main_page(root: Path) -> None:
    """Nemesis changes to the Options > Main page of the Rust edition.

    - The vanilla Video Settings row is removed: video is configured on the launcher's own
      Nemesis settings (the Sodium-style screens), not in two competing places.
    - The Sunrise Settings row is relabelled to Nemesis Settings; the page itself is unchanged.
    """
    layout = root / "crates/sunrise-client-render/src/options_ui/layout.rs"
    replace_exact(
        layout,
        '                    // OptionsScreen\'s Video Settings button: VideoSettingsScreen. Sunrise\'s\n'
        '                    // graphics settings are on Sunrise Settings.\n'
        '                    ("options.video", Some(Page::Video)),\n',
        '                    // Nemesis: the vanilla Video row is not shown; video is configured\n'
        '                    // on the launcher\'s own Nemesis settings (Sodium), not twice.\n',
    )

    # The row label itself is handled by the generic brand pass in patch_rebrand_sunrise,
    # which rewrites "Sunrise" in the values of every lang file (keys stay).


def patch_rebrand_sunrise(root: Path) -> None:
    """Nemesis rebrand: user-visible "Sunrise" becomes "Nemesis".

    The settings screens and the in-game launcher still carry the upstream brand in
    hardcoded literals and in the language files. This keeps the rebrand consistent with
    the earlier Nemesis Settings rename (patch_options_main_page).

    Deliberately NOT touched:
      - code identifiers (Page::Sunrise, SunriseRow, SourceId::Sunrise, Kind::Sunrise);
      - language KEYS (the English-sentence keys double as tr() fallbacks);
      - lowercase identifiers, paths and URLs (sunrise-touch.json, sunrise-mods,
        playsunrise.net, controls/goycontrol);
      - the wire protocol (sunrise-protocol channel names, S2C payload ids);
      - thousands of internal diagnostic lines and doc comments that mention
        "Sunrise"; they are developer-facing, not UI;
    Player-visible log lines ARE renamed: the crash-report header, the log's first
    line, and the "resources loaded" line (with the two log-parser test fixtures).
      - lowercase identifiers, paths and URLs of the upstream registry the game talks
        to (playsunrise.net, the LOADER tag "sunrise", the v2 index location, the
        Windows folder migration source);
        those name a real third-party service, renaming them would be a false claim;
      - attribution lines naming the Sunrise project as the maker/endorsement policy
        ("Made by Sunrise", "Not made or endorsed by the Sunrise project",
        "The Sunrise contributors");
      - test-only fixture literals (assert messages, forged crash-report lines).
    Crash-report system-detail keys ARE renamed ("Sunrise Version" -> "Nemesis Version").
    """
    import json

    render = root / "crates/sunrise-client-render/src"
    client = root / "crates/sunrise-client/src"
    ha = client / "ha_launcher"

    # ---- Settings shell chrome: the big wordmark over the search field ----
    replace_exact(
        render / "settings_shell.rs",
        '    let sunrise = Text::literal("Sunrise");\n',
        '    let sunrise = Text::literal("Nemesis");\n',
    )

    # ---- Boot wordmarks (both platform branches) ----
    replace_exact(
        client / "ui_theme.rs",
        '        ("Starling", "Minecraft on Android, in Rust")',
        '        ("Nemesis", "Minecraft on Android, in Rust")',
    )
    replace_exact(
        client / "ui_theme.rs",
        '        ("Sunrise", "Rust based minecraft client")',
        '        ("Nemesis", "Rust based minecraft client")',
    )

    # ---- Windows boot splash (brand wordmark) ----
    replace_exact(
        root / "crates/sunrise-threads/src/boot_paint.rs",
        '        let text: Vec<u16> = "Sunrise".encode_utf16().collect();',
        '        let text: Vec<u16> = "Nemesis".encode_utf16().collect();',
    )

    # ---- In-game launcher (Browse/import): source label and raw English strings ----
    browser = ha / "browser.rs"
    replace_exact(browser,
                  '            SourceId::Sunrise => "Sunrise",',
                  '            SourceId::Sunrise => "Nemesis",')
    replace_exact(browser,
                  "    \"Sunrise's shader packs are on Sunrise's registry: pick Sunrise.\";",
                  '    "Nemesis shader packs are on the Nemesis registry: pick Nemesis.";')
    replace_exact(browser,
                  '            Some(other) => Support::No(format!("Made for Sunrise on {other}.")),',
                  '            Some(other) => Support::No(format!("Made for Nemesis on {other}.")),')
    replace_exact(browser,
                  '            Support::Partial("Sunrise runs the mods it can port, from your own downloads.".into())',
                  '            Support::Partial("Nemesis runs the mods it can port, from your own downloads.".into())')
    replace_exact(browser,
                  '        Kind::Shader => Support::No("Not one of Sunrise\'s own shader packs.".into()),',
                  '        Kind::Shader => Support::No("Not one of Nemesis\'s own shader packs.".into()),')
    replace_exact(browser,
                  '                    "Made for {newest}: Sunrise ports mods made for 1.21 and later."',
                  '                    "Made for {newest}: Nemesis ports mods made for 1.21 and later."')
    # DATAPACK_SUPPORT: raw user-facing literal (line-wrapped const) — rename the brand token.
    replace_exact(browser,
                  "pub const DATAPACK_SUPPORT: &str = \"Sunrise runs a data pack's",
                  "pub const DATAPACK_SUPPORT: &str = \"Nemesis runs a data pack's")

    installed = ha / "browser" / "installed.rs"
    for old, new in [
        ("\"{} doesn't run in Sunrise: {why}\",", "\"{} doesn't run in Nemesis: {why}\","),
        ('None => format!("{} has no version Sunrise runs.", project.title),',
         'None => format!("{} has no version Nemesis runs.", project.title),'),
        ("\"{} needs {id} on {}, which isn't a pack Sunrise loads (a Java mod?).\",",
         "\"{} needs {id} on {}, which isn't a pack Nemesis loads (a Java mod?).\","),
        ("nothing in Sunrise yet", "nothing in Nemesis yet"),
    ]:
        replace_exact(installed, old, new)

    replace_exact(ha / "browser" / "java.rs",
                  '"{} has no Fabric, NeoForge or Forge version Sunrise can port.",',
                  '"{} has no Fabric, NeoForge or Forge version Nemesis can port.",')
    replace_exact(ha / "browser" / "java.rs",
                  "\"{} doesn't run in Sunrise: {}\",",
                  "\"{} doesn't run in Nemesis: {}\",")
    replace_exact(ha / "browser" / "modrinth.rs",
                  '"Modrinth: {id} is not a pack Sunrise loads."',
                  '"Modrinth: {id} is not a pack Nemesis loads."')
    replace_exact(ha / "browser" / "curseforge.rs",
                  '"CurseForge: {id} is not a pack Sunrise loads."',
                  '"CurseForge: {id} is not a pack Nemesis loads."')

    # ---- Catalog / import: file-type labels, status lines, size errors ----
    catalog = ha / "catalog.rs"
    for old, new in [
        ('"Sunrise Mod (.smod)"', '"Nemesis Mod (.smod)"'),
        ('"Sunrise Shader (.sshader)"', '"Nemesis Shader (.sshader)"'),
        ('"Sunrise Native Mod (.hnmod)"', '"Nemesis Native Mod (.hnmod)"'),
        ('"Sunrise Native Mod (.smod)"', '"Nemesis Native Mod (.smod)"'),
        ('"Sunrise mod exceeds 32 MiB"', '"Nemesis mod exceeds 32 MiB"'),
        ('"No Sunrise shader packs match this search. Try another query or import a .sshader."',
         '"No Nemesis shader packs match this search. Try another query or import a .sshader."'),
        ('"Downloading Sunrise mod package..."', '"Downloading Nemesis mod package..."'),
        ('"Built-in Sunrise Mod  •  {b_desc}  •  {b_id}"', '"Built-in Nemesis Mod  •  {b_desc}  •  {b_id}"'),
    ]:
        replace_all(catalog, old, new)

    replace_all(ha / "content_files.rs", "Sunrise mod exceeds 32 MiB", "Nemesis mod exceeds 32 MiB")
    replace_exact(ha / "content_files.rs",
                  '.map_err(|e| format!("Invalid Sunrise mod: {e}"))?;',
                  '.map_err(|e| format!("Invalid Nemesis mod: {e}"))?;')

    document_store = ha / "document_store.rs"
    for old, new in [
        ('"Invalid Sunrise document"', '"Invalid Nemesis document"'),
        ('"This name is reserved by the Sunrise launcher."', '"This name is reserved by the Nemesis launcher."'),
        ('"Path escapes the Sunrise home directory."', '"Path escapes the Nemesis home directory."'),
        ('"Symbolic links are not permitted in Sunrise directories."',
         '"Symbolic links are not permitted in Nemesis directories."'),
        ('Some("smod") => "Sunrise Mod (.smod)".into(),', 'Some("smod") => "Nemesis Mod (.smod)".into(),'),
        ('Some("sshader") => "Sunrise Shader (.sshader)".into(),', 'Some("sshader") => "Nemesis Shader (.sshader)".into(),'),
    ]:
        replace_exact(document_store, old, new)

    replace_exact(ha / "launcher_pages.rs",
                  '                    "Sunrise Built-in • Tap for versions, Modrinth info & screenshots",',
                  '                    "Nemesis Built-in • Tap for versions, Modrinth info & screenshots",')
    replace_exact(ha / "launcher_pages.rs",
                  '                        author: "Sunrise Built-in".into(),',
                  '                        author: "Nemesis Built-in".into(),')

    # ---- Clipboard label (Android) and controllers' log lines (shown in Logs) ----
    replace_exact(ha / "platform.rs",
                  '        let label = JObject::from(env.new_string("Sunrise")?);',
                  '        let label = JObject::from(env.new_string("Nemesis")?);')
    gamepad = root / "extras/mods/controllers/src/gamepad.rs"
    controllers_lib = root / "extras/mods/controllers/src/lib.rs"
    replace_all(gamepad, "Sunrise Controllers:", "Nemesis Controllers:")
    replace_all(controllers_lib, "Sunrise Controllers:", "Nemesis Controllers:")
    # The built-in mod's display name (what the Mods pages and native-libs rows show as
    # "<name> <version>"): the brand, not the id. The id `sunrise_controllers` stays.
    replace_exact(root / "extras/mods/controllers/sunrise-mod.toml",
                  'name = "Sunrise Controllers"',
                  'name = "Nemesis Controllers"')

    # ---- Raw user-facing literals outside the lang files ----
    # GPU pass/texture debug labels (visible in the in-game GPU profiler and debug overlay):
    # everything string-quoted starting with "Sunrise " in the graphics backends becomes Nemesis.
    gfx = render / "gfx"
    blanket = list(sorted(gfx.rglob("*.rs"))) + [
        render / "gfx.rs",
        render / "hud" / "cit_glint.rs",
        render / "hud" / "renderer.rs",
        root / "crates/sunrise-client/src/debug_overlay.rs",
        root / "crates/sunrise-client-gameplay/src/game/interface/debug_lines_client.rs",
        # English-sentence literals that double as lang keys (the lang keys are renamed too).
        render / "graphics_ui.rs",
        render / "shader_ui.rs",
    ]

    def blanket_rename(rs_file):
        text = rs_file.read_text(encoding="utf-8")
        if '"Sunrise ' in text:
            rs_file.write_text(text.replace('"Sunrise ', '"Nemesis '), encoding="utf-8")

    for rs_file in blanket:
        if rs_file.is_file():
            blanket_rename(rs_file)

    # English-sentence literals that double as lang keys (the lang keys are renamed too); their
    # interior "Sunrise" is not caught by the anchored blanket above.
    replace_exact(render / "graphics_ui.rs",
                  "\"Shader packs, Sunrise's and shaders/ folder ones, and their options.\",",
                  "\"Shader packs, Nemesis's and shaders/ folder ones, and their options.\",")
    replace_exact(render / "graphics_ui.rs",
                  '"This feature is not yet available in Sunrise."',
                  '"This feature is not yet available in Nemesis."')
    replace_exact(render / "shader_ui.rs",
                  '"A Sunrise shader pack."',
                  '"A Nemesis shader pack."')
    # Importer/toast copy the player reads, still pointing at the old brand.
    shader_catalog = ha / "shader_catalog.rs"
    replace_exact(shader_catalog,
                  '"This shader requires additional projects which Sunrise cannot install automatically"',
                  '"This shader requires additional projects which Nemesis cannot install automatically"')
    replace_exact(shader_catalog,
                  '"This ZIP is a native Sunrise shader pack. Use Import file to install it as .sshader"',
                  '"This ZIP is a native Nemesis shader pack. Use Import file to install it as .sshader"')
    replace_exact(root / "crates/sunrise-client-gameplay/src/game/network/remote/menu_interactions_client.rs",
                  '"(Sunrise cannot show {menu} screens yet)"',
                  '"(Nemesis cannot show {menu} screens yet)"')
    replace_exact(root / "crates/sunrise-client/src/net.rs",
                  '"This server is in online mode. Sign in with your Microsoft account in the Sunrise launcher to join it.";',
                  '"This server is in online mode. Sign in with your Microsoft account in the Nemesis launcher to join it.";')
    replace_exact(root / "crates/sunrise-client/src/android_control_theme.rs",
                  '"Signature Sunrise dark violet",',
                  '"Signature Nemesis dark violet",')
    # The toast and file-manager folder the app writes screenshots/reports to.
    replace_all(ha / "gallery.rs", "SunriseAndroid", "NemesisAndroid")
    replace_all(ha / "documents.rs", "SunriseAndroid", "NemesisAndroid")
    replace_exact(ha / "gallery.rs",
                  '"Allow storage access to export this file; the original remains in Sunrise"',
                  '"Allow storage access to export this file; the original remains in Nemesis"')
    replace_exact(root / "crates/sunrise-client/src/import.rs",
                  '"these resources are for another Minecraft version (data version {}, Sunrise needs {wanted})",',
                  '"these resources are for another Minecraft version (data version {}, Nemesis needs {wanted})",')
    replace_exact(root / "crates/sunrise-client/src/title/draw.rs",
                  'format!("Sunrise {} (Rust)", sunrise_core::VANILLA_VERSION)',
                  'format!("Nemesis {} (Rust)", sunrise_core::VANILLA_VERSION)')
    loading = root / "crates/sunrise-client-gameplay/src/game/runtime/loading_screen/starling.rs"
    replace_exact(loading, '"Sunrise could not start",', '"Nemesis could not start",')
    replace_exact(loading,
                  "Starling needs the Minecraft resources sunrise-prepare makes from your \\",
                  "Nemesis needs the Minecraft resources sunrise-prepare makes from your \\")
    replace_exact(root / "crates/sunrise-client-gameplay/src/game/runtime/agent_settings.rs",
                  '"Sunrise agent control (this computer only)',
                  '"Nemesis agent control (this computer only)')
    replace_exact(ha / "launcher_pages.rs",
                  '"Export current layout JSON to Sunrise Reports & controls folder",',
                  '"Export current layout JSON to Reports & controls folder",')
    replace_exact(ha / "launcher_pages.rs",
                  '"Theme reset to Sunrise default (Obsidian Violet)."',
                  '"Theme reset to Nemesis default (Obsidian Violet)."')
    replace_exact(root / "crates/sunrise-discord/src/lib.rs",
                  '"large_text": "Sunrise"',
                  '"large_text": "Nemesis"')

    # Player-facing fallbacks and help text (their lang values were renamed above too).
    replace_exact(root / "crates/sunrise-client-gameplay/src/game/interface/shader_packs.rs",
                  '"turned on in Sunrise Settings"',
                  '"turned on in Nemesis Settings"')
    perf_link = root / "crates/sunrise-client-gameplay/src/game/interface/perf_link.rs"
    replace_exact(perf_link,
                  '"this server isn\'t running Sunrise",',
                  '"this server isn\'t running Nemesis",')
    replace_exact(perf_link,
                  "it may not run a Sunrise with server profiles",
                  "it may not run Nemesis with server profiles")
    options_help = root / "crates/sunrise-client-gameplay/src/game/interface/options.rs"
    replace_exact(options_help,
                  "Sunrise's graphics settings (graphics.txt) by key",
                  "Nemesis's graphics settings (graphics.txt) by key")
    replace_exact(options_help,
                  "set a Sunrise graphics setting",
                  "set a Nemesis graphics setting")

    # ---- Player-facing strings that name the product elsewhere in the app ----
    # Mod browser / launcher menu (ha_launcher): install failures and source verdicts.
    browser_sunrise = ha / "browser/sunrise.rs"
    replace_all(browser_sunrise,
                "isn't in Sunrise's registry.",
                "isn't in the registry.")
    replace_exact(browser_sunrise,
                  "is a {} in Sunrise's registry: this launcher can't install those yet.",
                  "is a {} in the registry: this launcher can't install those yet.")
    replace_exact(browser_sunrise,
                  "Sunrise's registry has no data packs.",
                  "The registry has no data packs.")
    replace_exact(browser_sunrise,
                  "needs a newer Sunrise than the game you play",
                  "needs a newer Nemesis than the game you play")
    replace_exact(browser_sunrise,
                  "Built by the launcher on Sunrise {}",
                  "Built by the launcher on Nemesis {}")
    # Revocation reason surfaced as "X was taken down: {reason}" in the browser.
    replace_exact(root / "crates/sunrise-mod-package/src/index/starling.rs",
                  "taken down by Sunrise's registry",
                  "taken down by the registry")
    installed = ha / "browser/installed.rs"
    replace_exact(installed,
                  "and Sunrise doesn't read its {} yet.",
                  "and Nemesis doesn't read its {} yet.")
    # Shader-compile error surfacing the sprite-array split limit.
    replace_exact(render / "gfx.rs",
                  "arrays of {split} Sunrise draws from",
                  "arrays of {split} Nemesis draws from")
    # Comments stamped into generated shader sources.
    replace_exact(render / "gfx/native_sky.rs",
                  "// Sunrise's sky (terrain.wgsl)",
                  "// Nemesis's sky (terrain.wgsl)")
    replace_exact(render / "gfx/native_material.rs",
                  "// Sunrise's terrain (terrain.wgsl)",
                  "// Nemesis's terrain (terrain.wgsl)")
    replace_exact(render / "gfx/native_shadow.rs",
                  "// Sunrise's terrain (terrain.wgsl)",
                  "// Nemesis's terrain (terrain.wgsl)")
    replace_exact(render / "gfx/weather.rs",
                  "// Sunrise's weather (entity.wgsl)",
                  "// Nemesis's weather (entity.wgsl)")
    replace_exact(render / "mark_sprite.rs",
                  ".expect(\"Sunrise's mark is PNG\")",
                  ".expect(\"Nemesis's mark is PNG\")")
    replace_exact(render / "options_ui.rs",
                  "Sunrise's keys come after every vanilla mapping, in their own order",
                  "Nemesis's keys come after every vanilla mapping, in their own order")
    replace_exact(render / "gfx/expression_blocks.rs",
                  "past the {VANILLA_SLOT} Sunrise binds it in",
                  "past the {VANILLA_SLOT} Nemesis binds it in")
    # Custom-item-texture rule loader: product name in the warning.
    replace_exact(render / "cit.rs",
                  "is not a rule Sunrise can read",
                  "is not a rule Nemesis can read")
    # HTTP user agents identify the client to its services.
    replace_exact(render / "bluemap.rs",
                  '.user_agent(&format!("Sunrise/{}", sunrise_core::release::VERSION))',
                  '.user_agent(&format!("Nemesis/{}", sunrise_core::release::VERSION))')
    replace_all(root / "crates/sunrise-server-profiles-http/src/lib.rs",
                '"Sunrise/{}"',
                '"Nemesis/{}"')
    replace_exact(root / "crates/sunrise-perf-share/src/share.rs",
                  '.user_agent("Sunrise/0.1")',
                  '.user_agent("Nemesis/0.1")')

    # Fatal startup errors (the player reads these when the game can't start) and
    # version-mismatch messages in the friends flow.
    startup = root / "crates/sunrise-gameplay-common/src/game.rs"
    replace_exact(startup,
                  "Sunrise is started from its launcher: download it at {} (Download). It needs",
                  "Nemesis is started from its launcher: download it at {} (Download). It needs")
    replace_exact(startup,
                  "Sunrise's prepared game files are missing: no {MANIFEST} in {}",
                  "Nemesis's prepared game files are missing: no {MANIFEST} in {}")
    replace_exact(startup,
                  "Sunrise's prepared game files at {} are damaged: {problem}",
                  "Nemesis's prepared game files at {} are damaged: {problem}")
    replace_exact(startup,
                  "Sunrise's prepared game files in {} are stale or damaged:",
                  "Nemesis's prepared game files in {} are stale or damaged:")
    launch_options = root / "crates/sunrise-gameplay-common/src/game/runtime/launch_options.rs"
    replace_exact(launch_options,
                  "Sunrise — Minecraft Java Edition {} in Rust",
                  "Nemesis — Minecraft Java Edition {} in Rust")
    replace_exact(launch_options,
                  "Add Sunrise's /pregen command",
                  "Add Nemesis's /pregen command")
    # Player-visible log lines (a bug report that carries the log names the build).
    crash_level = root / "crates/sunrise-level/src/crash.rs"
    replace_exact(crash_level,
                  '"Sunrise crashed: {}\\n{}"',
                  '"Nemesis crashed: {}\\n{}"')
    world_rest = root / "crates/sunrise-gameplay-common/src/game/world/world_rest_common.rs"
    replace_exact(world_rest,
                  '"Sunrise: resources loaded in {:.1}s; {} block states, {} items, {} biomes; {} worker threads",',
                  '"Nemesis: resources loaded in {:.1}s; {} block states, {} items, {} biomes; {} worker threads",')
    entry = root / "crates/sunrise-client/src/entry.rs"
    replace_exact(entry,
                  'log::info!("Starling {apk} (Sunrise {})", crash::version()),',
                  'log::info!("Starling {apk} (Nemesis {})", crash::version()),')
    replace_exact(entry,
                  '        None => log::info!("Sunrise {}", crash::version()),',
                  '        None => log::info!("Nemesis {}", crash::version()),')
    replace_exact(entry,
                  "    #[cfg(not(target_os = \"android\"))]\n    log::info!(\"Sunrise {}\", crash::version());",
                  "    #[cfg(not(target_os = \"android\"))]\n    log::info!(\"Nemesis {}\", crash::version());")
    # The two log-parser fixtures modelling the same emit, kept in sync with it.
    resources_fixture = '"[12:34:56] [Render thread/INFO]: Sunrise: resources loaded in 1.0s; 1240 block states, 1500 items, 62 biomes; 8 worker threads"'
    resources_fixture_new = '"[12:34:56] [Render thread/INFO]: Nemesis: resources loaded in 1.0s; 1240 block states, 1500 items, 62 biomes; 8 worker threads"'
    for fixture_path in ["crates/sunrise-client/src/android_control_theme.rs",
                         "crates/sunrise-client/src/ui_theme.rs"]:
        replace_exact(root / fixture_path, resources_fixture, resources_fixture_new)
    friends_invite = root / "crates/sunrise-friends/src/invite.rs"
    replace_exact(friends_invite,
                  "This invite comes from another version of Sunrise. Update both games.",
                  "This invite comes from another version of Nemesis. Update both games.")
    friends_direct = root / "crates/sunrise-friends/src/direct.rs"
    replace_exact(friends_direct,
                  '"not a Sunrise stream"',
                  '"not a Nemesis stream"')
    replace_exact(friends_direct,
                  '"not a Sunrise host"',
                  '"not a Nemesis host"')
    replace_exact(root / "crates/sunrise-friends/src/portmap.rs",
                  '"Sunrise (play with friends)"',
                  '"Nemesis (play with friends)"')

    # ---- Language files: rename the brand inside string VALUES only; keys stay ----
    # (English-sentence keys listed in KEY_RENAMES are renamed in both .rs literals and lang files.)
    KEY_RENAMES = {
        "Sunrise Preset": "Nemesis Preset",
        "A Sunrise shader pack.": "A Nemesis shader pack.",
        "Shader packs, Sunrise's and shaders/ folder ones, and their options.":
            "Shader packs, Nemesis's and shaders/ folder ones, and their options.",
        "This feature is not yet available in Sunrise.":
            "This feature is not yet available in Nemesis.",
        "Always opens Sunrise's keyboard.": "Always opens Nemesis's keyboard.",
        "Opens Steam's keyboard on a Steam Deck under Steam, and Sunrise's otherwise.":
            "Opens Steam's keyboard on a Steam Deck under Steam, and Nemesis's otherwise.",
    }
    VALUE_SKIPS = {
        # Attribution: the people who wrote the client are credited as Sunrise contributors.
        "The Sunrise contributors",
    }
    lang_dirs = [
        root / "crates/sunrise-client/assets/sunrise/lang",
        root / "crates/sunrise-official/assets/lang",
        root / "crates/sunrise-discord/assets/lang",
        root / "extras/mods/controllers/assets/sunrise_controllers/lang",
    ]
    def walk(node):
        if isinstance(node, dict):
            renamed = {}
            for key, value in node.items():
                renamed[KEY_RENAMES.get(key, key)] = walk(value)
            return renamed
        if isinstance(node, list):
            return [walk(item) for item in node]
        if isinstance(node, str):
            if node in VALUE_SKIPS:
                return node
            return node.replace("Sunrise", "Nemesis").replace("SUNRISE", "NEMESIS")
        return node

    lang_files = []
    for lang_dir in lang_dirs:
        if not lang_dir.is_dir():
            continue
        lang_files.extend(sorted(lang_dir.glob("*.json")))
    # Review copies of the lang files (Thai/Turkish, manually checked) stay in sync.
    for rel in ["tools/lang_review/game/th_th.json", "tools/lang_review/game/tr_tr.json",
                "tools/lang_review/sunrise-discord/th_th.json"]:
        review_file = root / rel
        if review_file.is_file():
            lang_files.append(review_file)

    for lang_file in lang_files:
        data = json.loads(lang_file.read_text(encoding="utf-8"))
        lang_file.write_text(
            json.dumps(walk(data), ensure_ascii=False, indent=2) + "\n",
            encoding="utf-8",
        )

    # Test fixtures asserting the renamed bundled values and fallbacks.
    lang_rs = root / "crates/sunrise-game-data/src/lang.rs"
    replace_exact(lang_rs, 'Some("Sunrise Extras")', 'Some("Nemesis Extras")')
    replace_exact(lang_rs, 'Some("Дополнения Sunrise")', 'Some("Дополнения Nemesis")')
    replace_exact(lang_rs, 'Some("Sunrise 附加功能")', 'Some("Nemesis 附加功能")')
    replace_exact(lang_rs, 'Some("Dodatki Sunrise")', 'Some("Dodatki Nemesis")')
    replace_exact(lang_rs, 'Some("Додатки Sunrise")', 'Some("Додатки Nemesis")')
    replace_exact(lang_rs, 'Some("Sunrise Ekstraları")', 'Some("Nemesis Ekstraları")')
    replace_all(lang_rs, 'Some("Extras de Sunrise")', 'Some("Extras de Nemesis")')
    replace_exact(
        root / "crates/sunrise-client/src/cut_layout/game/native_hooks/enchantment_and_lang_tests.rs",
        'Some("Sunrise Extras".to_owned())',
        'Some("Nemesis Extras".to_owned())')
    for f in [root / "crates/sunrise-client/src/crash_retention.rs",
              root / "crates/sunrise-client/src/telemetry.rs",
              root / "crates/sunrise-level/src/crash.rs"]:
        replace_all(f, '"Sunrise Version"', '"Nemesis Version"')
    replace_exact(root / "crates/sunrise-level/src/crash.rs",
                  r'"-- System Details --\nDetails:\n\tSunrise Version: 0.1.0\n',
                  r'"-- System Details --\nDetails:\n\tNemesis Version: 0.1.0\n')
    replace_exact(root / "crates/sunrise-client/src/no_resources.rs",
                  '"Official Sunrise with launcher, mods and updates: playsunrise.net"',
                  '"Official Nemesis with launcher, mods and updates: playsunrise.net"')
    replace_all(root / "crates/sunrise-official/src/lib.rs",
                'fallback: "This server is for the Sunrise client: %s",',
                'fallback: "This server is for the Nemesis client: %s",')
    menu_focus = root / "crates/sunrise-client/src/cut_layout/game/interface/menu_focus_tests.rs"
    replace_exact(menu_focus,
                  '"Sunrise Settings must expose a focusable search field"',
                  '"Nemesis Settings must expose a focusable search field"')
    replace_exact(menu_focus,
                  "\"Sunrise Settings' Gameplay list at scale 3 exposes a scrollable area\"",
                  "\"Nemesis Settings' Gameplay list at scale 3 exposes a scrollable area\"")
    policy = root / "crates/sunrise-reconnect/src/policy.rs"
    replace_exact(policy,
                  '"This server is in online mode. Sunrise only joins offline-mode servers.",',
                  '"This server is in online mode. Nemesis only joins offline-mode servers.",')
    replace_all(policy,
                '"This server is in online mode. Sign in with your Microsoft account in the Sunrise launcher to join it."',
                '"This server is in online mode. Sign in with your Microsoft account in the Nemesis launcher to join it."')
    replace_exact(policy,
                  '"该服务器为在线模式服务器。请先在 Sunrise 启动器中登录 Microsoft 账户再加入。"',
                  '"该服务器为在线模式服务器。请先在 Nemesis 启动器中登录 Microsoft 账户再加入。"')

    # Locales that transliterated the brand instead of writing Latin: replace their token too.
    token_files = [
        ("crates/sunrise-client/assets/sunrise/lang/hi_in.json", [("क्षितिज", "नेमेसिस")]),
        ("crates/sunrise-client/assets/sunrise/lang/sk_sk.json", [("sunrisetu", "Nemesisu")]),
    ]
    for rel, replacements in token_files:
        lang_file = root / rel
        data = json.loads(lang_file.read_text(encoding="utf-8"))

        def swap(node):
            if isinstance(node, dict):
                return {key: swap(value) for key, value in node.items()}
            if isinstance(node, list):
                return [swap(item) for item in node]
            if isinstance(node, str):
                for old_token, new_token in replacements:
                    node = node.replace(old_token, new_token)
                return node
            return node

        lang_file.write_text(
            json.dumps(swap(data), ensure_ascii=False, indent=2) + "\n",
            encoding="utf-8",
        )


def patch_scrollbar_smooth(root: Path) -> None:
    """Settings scrollbar: flat, pixel-snapped track and thumb, flush with the ends.

    The vanilla scroller sprites are 9-sliced translucent strips that smear and uneven out at
    fractional GUI scales, which reads as glitchy while the list moves. Draw flat fills instead:
    a dark translucent track, a light pixel-snapped thumb, flush with the track at both ends.
    """
    ui = root / "crates/sunrise-client-render/src/ui.rs"
    # The thumb never sits short of the track's end.
    replace_exact(
        ui,
        "    let y = top + ((scroll / (content - height)) * (height - bar)).floor();\n"
        "    Some((y, bar))",
        "    let y = (top + ((scroll / (content - height)) * (height - bar)).floor()).min(bottom - bar);\n"
        "    Some((y, bar))",
    )
    replace_exact(
        ui,
        "    let Some((y, bar)) = scrollbar_thumb(top, bottom, content, scroll) else {\n"
        "        return;\n"
        "    };\n"
        "    let height = bottom - top;\n"
        "    nine_slice(\n"
        "        batch,\n"
        "        atlas,\n"
        "        \"widget/scroller_background\",\n"
        "        x,\n"
        "        top,\n"
        "        6.0,\n"
        "        height,\n"
        "        u32::MAX,\n"
        "    );\n"
        "    nine_slice(batch, atlas, \"widget/scroller\", x, y, 6.0, bar, u32::MAX);",
        "    let Some((y, bar)) = scrollbar_thumb(top, bottom, content, scroll) else {\n"
        "        return;\n"
        "    };\n"
        "    let height = bottom - top;\n"
        "    // Flat, pixel-snapped track and thumb: nothing left to smear at any scale.\n"
        "    batch.fill(atlas, x, top, 6.0, height, 0x8C00_0000);\n"
        "    batch.fill(atlas, x, y, 6.0, bar, 0xFFC8_C8C8);",
    )

    style = root / "crates/sunrise-client-render/src/graphics_style.rs"
    replace_exact(
        style,
        "    let [x, y, w, h] = track;\n"
        "    ui::nine_slice(\n"
        "        batch,\n"
        "        atlas,\n"
        "        \"widget/scroller_background\",\n"
        "        x,\n"
        "        y,\n"
        "        w,\n"
        "        h,\n"
        "        WHITE,\n"
        "    );\n"
        "    let [x, y, w, h] = thumb;\n"
        "    ui::nine_slice(batch, atlas, \"widget/scroller\", x, y, w, h, WHITE);",
        "    let [x, y, w, h] = track;\n"
        "    batch.fill(atlas, x, y, w, h, 0x8C00_0000);\n"
        "    let [x, y, w, h] = thumb;\n"
        "    batch.fill(atlas, x, y, w, h, 0xFFC8_C8C8);",
    )


def patch_hotbar_touch_gestures(root: Path) -> None:
    """The touch hotbar's gestures (workstream B): a tap selects its slot, as it always did;
    a horizontal swipe inside the strip walks the selection (#6); a finger held on the strip
    throws one item at a time (#7, as holding Q drops the stack item by item); and two taps
    within a beat swap the main and offhand hands (#8).

    Implemented in `mobile_controls/mod.rs`: a `HotbarTouch` record on `MobileControls` tracks the
    finger that pressed the hotbar, the swipe and the release are fed from `mobile_touch`'s
    per-event path (ahead of the ignored-finger swallow), and the hold's throw ticks from
    `mobile_frame`.
    """
    rs = root / "crates/sunrise-client-gameplay/src/game/starling/mobile_controls/mod.rs"

    # A record of the finger down on the hotbar, and the tap memory for the double tap.
    replace_exact(rs,
        "#[derive(Default)]\n"
        "pub(super) struct MobileControls {\n"
        "    pub controls: sunrise_client::android_controls::TouchControls,\n"
        "    pub keypad: sunrise_client::keypad::Keypad,\n"
        "    pub ui: sunrise_client::android_control_ui::TouchUi,\n"
        "    custom_keys: std::collections::HashSet<KeyCode>,\n",
        "/// The finger down on the hotbar: which it is, where it pressed and when, and how far\n"
        "/// it has walked since. Feeds the swipe (#6) and, through the ignored-finger path, the\n"
        "/// hold-to-throw ticked in `mobile_frame` (#7); the release feeds the double tap (#8).\n"
        "struct HotbarTouch {\n"
        "    id: u64,\n"
        "    start: [f32; 2],\n"
        "    since: std::time::Instant,\n"
        "    moved: bool,\n"
        "    last_drop: Option<std::time::Instant>,\n"
        "}\n"
        "\n"
        "#[derive(Default)]\n"
        "pub(super) struct MobileControls {\n"
        "    pub controls: sunrise_client::android_controls::TouchControls,\n"
        "    pub keypad: sunrise_client::keypad::Keypad,\n"
        "    pub ui: sunrise_client::android_control_ui::TouchUi,\n"
        "    custom_keys: std::collections::HashSet<KeyCode>,\n"
        "    /// The finger pressing the hotbar, for the swipe and the hold (#6, #7).\n"
        "    hotbar: Option<HotbarTouch>,\n"
        "    /// When the last hotbar tap released, for the double tap (#8).\n"
        "    last_hotbar_tap: Option<std::time::Instant>,\n")

    # The hold-to-throw ticker, run every frame while the finger is down. NOTE: it runs on the
    # original file; `patch_direct_game_mode` runs before this and only touches the aux/draw
    # paths, so this anchor is unaffected by it.
    replace_exact(rs,
        "        tc.update_visibility(shown, dt);\n",
        "        tc.update_visibility(shown, dt);\n"
        "        // A finger on the hotbar that the aux-touch path let go of some other way (a\n"
        "        // system cancel, or a release over a floating menu, which clears every finger):\n"
        "        // drop the record, or the throw would never end.\n"
        "        if self.client.mobile.hotbar.as_ref().is_some_and(|hot| {\n"
        "            !tc.owns_pointer(hot.id)\n"
        "        }) {\n"
        "            self.client.mobile.hotbar = None;\n"
        "        }\n"
        "        // A finger held on the hotbar without moving throws the stack one item at a\n"
        "        // time, as holding Q does (#7). The press itself is the tap's: the throw starts\n"
        "        // once the finger has been still a moment.\n"
        "        let drop_due = self.client.mobile.hotbar.as_ref().is_some_and(|hot| {\n"
        "            !hot.moved\n"
        "                && !in_menu\n"
        "                && !matches!(self.client.screen, Screen::Inventory | Screen::Creative)\n"
        "                && hot.since.elapsed() >= std::time::Duration::from_millis(450)\n"
        "                && hot.last_drop.map_or(true, |at| {\n"
        "                    at.elapsed() >= std::time::Duration::from_millis(120)\n"
        "                })\n"
        "        });\n"
        "        if drop_due {\n"
        "            if let Some(hot) = &mut self.client.mobile.hotbar {\n"
        "                hot.last_drop = Some(std::time::Instant::now());\n"
        "            }\n"
        "        }\n")

    # The per-event interceptor for the tracked finger, ahead of the aux-touch path (which
    # would swallow Cancelled, and could swallow Ended for fingers over menus). Started is
    # handled at the tap branch below; Cancelled is cleaned up and falls through to the rest
    # of the path, which releases touch keys. Not inside the NEMESIS_DIRECT_GAME gate on
    # purpose: the hotbar works with the direct-game build too.
    replace_exact(rs,
        "        if std::env::var_os(\"NEMESIS_DIRECT_GAME\").is_none() {\n"
        "            match self.android_aux_touch(t, events, id) {\n",
        "        // A finger down on the hotbar owns its own phases: a move walks the selection\n"
        "        // (#6) and a release ends it (#8's double tap). The Started press is handled\n"
        "        // at the hotbar's tap branch below. Ended is swallowed here; Cancelled is\n"
        "        // cleaned up and falls through (the path below releases touch keys).\n"
        "        if let Some(hot) = &mut self.client.mobile.hotbar {\n"
        "            if hot.id == t.id {\n"
        "                if matches!(t.phase, TouchPhase::Moved | TouchPhase::Started) {\n"
        "                    let step = 20.0f32;\n"
        "                    let mut shift = 0i32;\n"
        "                    let dx = p[0] - hot.start[0];\n"
        "                    if dx.abs() >= step {\n"
        "                        shift = (dx / step).trunc() as i32;\n"
        "                        hot.start[0] += shift as f32 * step;\n"
        "                        hot.moved = true;\n"
        "                    }\n"
        "                    if shift != 0 {\n"
        "                        self.selected = (self.selected as i32 + shift).rem_euclid(9) as usize;\n"
        "                    }\n"
        "                    return;\n"
        "                }\n"
        "                if matches!(t.phase, TouchPhase::Ended | TouchPhase::Cancelled) {\n"
        "                    let tap = matches!(t.phase, TouchPhase::Ended)\n"
        "                        && !hot.moved\n"
        "                        && hot.last_drop.is_none()\n"
        "                        && hot.since.elapsed() < std::time::Duration::from_millis(350);\n"
        "                    self.client.mobile.hotbar = None;\n"
        "                    if tap {\n"
        "                        let now = std::time::Instant::now();\n"
        "                        let double = self.client.mobile.last_hotbar_tap.is_some_and(|at| {\n"
        "                            now.duration_since(at) < std::time::Duration::from_millis(350)\n"
        "                        });\n"
        "                        if double {\n"
        "                            self.client.mobile.last_hotbar_tap = None;\n"
        "                            self.android_dispatch_custom_token(\"action:key.swapOffhand\", true);\n"
        "                            self.android_dispatch_custom_token(\"action:key.swapOffhand\", false);\n"
        "                        } else {\n"
        "                            self.client.mobile.last_hotbar_tap = Some(now);\n"
        "                        }\n"
        "                    }\n"
        "                    // `consume_ignored` would eat the finger now; end it here.\n"
        "                    let _ = self.client.mobile.controls.consume_ignored(t.id, true);\n"
        "                    if matches!(t.phase, TouchPhase::Ended) {\n"
        "                        return;\n"
        "                    }\n"
        "                    // Cancelled: fall through to the rest of the path.\n"
        "                }\n"
        "            }\n"
        "        }\n"
        "        if std::env::var_os(\"NEMESIS_DIRECT_GAME\").is_none() {\n"
        "            match self.android_aux_touch(t, events, id) {\n")


    # The throw itself: after the frame's flags have been taken from `tc` (its last use in the
    # frame), while it is free to borrow the game.
    replace_exact(rs,
        "        let settings = std::mem::take(&mut tc.settings_requested);\n"
        "        if let Some(held_use) = tap {\n",
        "        let settings = std::mem::take(&mut tc.settings_requested);\n"
        "        // The held hotbar finger throws the stack one item at a time (#7); sent here,\n"
        "        // when `tc` is done for the frame.\n"
        "        if drop_due {\n"
        "            self.android_dispatch_custom_token(\"action:key.drop\", true);\n"
        "            self.android_dispatch_custom_token(\"action:key.drop\", false);\n"
        "        }\n"
        "        if let Some(held_use) = tap {\n")

    # The press itself: record the finger alongside the tap's selection. A second finger is not
    # tracked over the first's.
    replace_exact(rs,
        "        {\n"
        "            self.selected = slot;\n"
        "            self.client.mobile.controls.ignore(t.id);\n"
        "            return;\n"
        "        }\n",
        "        {\n"
        "            self.selected = slot;\n"
        "            self.client.mobile.controls.ignore(t.id);\n"
        "            if self.client.mobile.hotbar.is_none() {\n"
        "                self.client.mobile.hotbar = Some(HotbarTouch {\n"
        "                    id: t.id,\n"
        "                    start: p,\n"
        "                    since: std::time::Instant::now(),\n"
        "                    moved: false,\n"
        "                    last_drop: None,\n"
        "                });\n"
        "            }\n"
        "            return;\n"
        "        }\n")


def patch_browse_label(root: Path) -> None:
    """Rename the in-game mods/packs "Catalog" button to "Browse".

    Internal identifiers (Action::Catalog, the Act enum, shader UI items) are left alone;
    only the user-visible labels change. `tr()` falls back to the key when no lang entry
    exists (no lang files define "catalog"), so this renders as "Browse" everywhere.
    """
    pack_screen = root / "crates/sunrise-client-render/src/pack_screen.rs"
    replace_all(pack_screen, '"Catalog"', '"Browse"')
    replace_exact(
        pack_screen,
        "// The same 150 from the left of Open Folder to the right of Catalog.",
        "// The same 150 from the left of Open Folder to the right of Browse.",
    )

    layout = root / "crates/sunrise-client-render/src/options_ui/layout.rs"
    replace_exact(layout, 'tr("Catalog"),', 'tr("Browse"),')

    catalog = root / "crates/sunrise-client-gameplay/src/game/starling/mod_catalog.rs"
    replace_all(catalog, '"Catalog"', '"Browse"')

    # The shader packs page's catalog button (Item::Catalog): same rename.
    shader_ui = root / "crates/sunrise-client-render/src/shader_ui.rs"
    replace_exact(shader_ui, 'Item::Catalog => (lang::get("Catalog"), None),',
                  'Item::Catalog => (lang::get("Browse"), None),')


NEW_DRAW_LIST = """/// The projects, two per row, as cards: the monogram tile, the name, what it is, and its action.
fn draw_list(
    ui: &mut Ui<'_>,
    card: &Catalog,
    shared: &Shared,
    edge: f32,
    drawn: &mut Vec<([f32; 4], Act)>,
) {
    let content_x = RAIL_W + MARGIN;
    let (top, bottom) = (HEAD_H + 8.0, ui.h - FOOT_H);
    let content_w = edge - content_x;
    let card_w = (content_w - GRID_GAP) / 2.0;
    let rows = shared.feed.rows();
    let pairs = rows.len().div_ceil(2);
    let scrolled = card.list.offset;
    for pair in list::rows_shown(scrolled, bottom - top, GRID_ROW_H, pairs) {
        for slot in 0..2usize {
            let i = pair * 2 + slot;
            if i >= rows.len() {
                break;
            }
            let project = &rows[i];
            let x = content_x + slot as f32 * (card_w + GRID_GAP);
            let y = top + pair as f32 * GRID_ROW_H - scrolled;
            ui.rounded(x, y, card_w, CARD_H, 14.0, color::raised());
            // The monogram tile.
            let mut hash: u32 = 5381;
            for b in project.title.bytes() {
                hash = hash.wrapping_mul(33).wrapping_add(b as u32);
            }
            let tile = [x + 14.0, y + 14.0, 76.0, 76.0];
            ui.rounded(tile[0], tile[1], tile[2], tile[3], 16.0, TILES[hash as usize % TILES.len()]);
            let initials: String = {
                let mut words = project.title.split_whitespace();
                match (words.next(), words.next()) {
                    (Some(a), Some(b)) => {
                        let mut s = String::new();
                        if let Some(c) = a.chars().next() {
                            s.push(c.to_ascii_uppercase());
                        }
                        if let Some(c) = b.chars().next() {
                            s.push(c.to_ascii_uppercase());
                        }
                        s
                    }
                    (Some(a), None) => a.chars().take(2).map(|c| c.to_ascii_uppercase()).collect(),
                    (None, _) => "?".to_owned(),
                }
            };
            ui.text_centered(
                Face::Semibold,
                30.0,
                tile[0] + tile[2] / 2.0,
                tile[1] + 21.0,
                color::WHITE,
                &initials,
            );
            // The name and what it is, beside the tile.
            let text_w = card_w - 118.0;
            let full_title = if starling_catalog::is_native_mod(project) {
                format!("{} (native mod)", project.title)
            } else {
                project.title.clone()
            };
            let name = fitted(ui, Face::Semibold, 21.0, text_w, &full_title);
            ui.text(Face::Semibold, 21.0, x + 104.0, y + 12.0, color::text(), &name);
            let about = starling_catalog::caution(project)
                .unwrap_or_else(|| project.summary.clone());
            let mut line_y = y + 40.0;
            for line in fitted_lines(ui, Face::Regular, 15.5, text_w, 2, &about) {
                ui.text(Face::Regular, 15.5, x + 104.0, line_y, color::MUTED, &line);
                line_y += 21.0;
            }
            // The action, along the bottom of the card.
            let action = [x + 14.0, y + CARD_H - 52.0, card_w - 28.0, 42.0];
            if shared.installing.as_deref() == Some(project.title.as_str()) {
                label(ui, action, color::MUTED, "Installing");
            } else if card.installed.contains(&project.id) {
                let gap = 10.0;
                let state_w = (action[2] - gap) * 0.62;
                let state_rect = [action[0], action[1], state_w, action[3]];
                let remove_rect =
                    [action[0] + state_w + gap, action[1], action[2] - state_w - gap, action[3]];
                if shared.updates.contains(&project.id) {
                    plate(ui, state_rect, "Update", true);
                    if let Some(part) = list::shown_part(state_rect, top, bottom) {
                        drawn.push((part, Act::Update(i)));
                    }
                } else {
                    ui.rounded(state_rect[0], state_rect[1], state_rect[2], state_rect[3],
                        10.0, color::raised());
                    label(ui, state_rect, color::MUTED, "Installed");
                }
                ui.rounded(remove_rect[0], remove_rect[1], remove_rect[2], remove_rect[3],
                    10.0, color::hover());
                label(ui, remove_rect, color::text(), "Remove");
                if let Some(part) = list::shown_part(remove_rect, top, bottom) {
                    drawn.push((part, Act::Remove(i)));
                }
            } else {
                ui.rounded(action[0], action[1], action[2], action[3], 12.0, CRIMSON);
                label(ui, action, color::WHITE, "Install");
                if let Some(part) = list::shown_part(action, top, bottom) {
                    drawn.push((part, Act::Install(i)));
                }
            }
        }
    }

    let y = top + content_h(rows.len()) - END_H - scrolled;
    if y >= bottom {
        return;
    }
    let (line, ink) = match shared.feed.tail() {
        Tail::Loading => (loading_line(card.shelf, rows.is_empty()), color::MUTED),
        Tail::More => (loading_line(card.shelf, false), color::MUTED),
        Tail::End if rows.is_empty() => ("Nothing found.".to_owned(), color::MUTED),
        Tail::End => ("That's all of them.".to_owned(), color::MUTED),
        Tail::Failed(why) => (why.clone(), color::text()),
    };
    let text_w = (content_w - 20.0).max(0.0);
    let lines = fitted_lines(ui, Face::Regular, BODY_TEXT, text_w, 2, &line);
    let mut line_y = y + (END_H - lines.len() as f32 * BODY_LINE) / 2.0;
    for line in lines {
        ui.text(Face::Regular, BODY_TEXT, content_x + 4.0, line_y, ink, &line);
        line_y += BODY_LINE;
    }
    if matches!(shared.feed.tail(), Tail::Failed(_)) {
        let rect = [
            edge - ROW_BUTTON_W,
            y + (END_H - ROW_BUTTON_H) / 2.0,
            ROW_BUTTON_W,
            ROW_BUTTON_H,
        ];
        plate(ui, rect, "Try again", false);
        if let Some(part) = list::shown_part(rect, top, bottom) {
            drawn.push((part, Act::Retry));
        }
    }
}

"""
NEW_DRAW_HEAD_AND_RAIL = """/// The search box and the Done button, above the grid.
fn draw_head(ui: &mut Ui<'_>, card: &Catalog, edge: f32, drawn: &mut Vec<([f32; 4], Act)>) {
    let content_x = RAIL_W + MARGIN;
    let done_w = 150.0;
    let right = edge - done_w - 12.0;
    let search = [content_x, 15.0, (right - content_x).max(140.0), 62.0];
    ui.rounded(
        search[0],
        search[1],
        search[2],
        search[3],
        10.0,
        color::raised(),
    );
    if card.typing {
        ui.border(
            search[0],
            search[1],
            search[2],
            search[3],
            10.0,
            color::ACCENT,
        );
    }
    let (typed, ink) = if card.query.is_empty() && !card.typing {
        ("Search...", color::MUTED)
    } else {
        (card.query.as_str(), color::text())
    };
    let typed = fitted(
        ui,
        Face::Regular,
        BODY_TEXT,
        search[2] - 32.0 - CLEAR_W,
        typed,
    );
    ui.text_line(
        Face::Regular,
        BODY_TEXT,
        search[3],
        search[0] + 16.0,
        search[1],
        ink,
        &typed,
    );
    if card.typing {
        let end = search[0] + 16.0 + ui.measure(Face::Regular, BODY_TEXT, &typed);
        ui.fill(end + 1.0, search[1] + 18.0, 2.0, 36.0, color::ACCENT);
    }
    if !card.query.is_empty() {
        let clear = [
            search[0] + search[2] - CLEAR_W,
            search[1],
            CLEAR_W,
            search[3],
        ];
        label(ui, clear, color::MUTED, "Clear");
        drawn.push((clear, Act::Clear));
    }
    drawn.push((search, Act::Search));
    // Done, in crimson.
    let done = [edge - done_w, 15.0, done_w, 62.0];
    ui.rounded(done[0], done[1], done[2], done[3], 12.0, CRIMSON);
    label(ui, done, color::WHITE, "Done");
    drawn.push((done, Act::Close));
}

/// The left rail: the three shelves, and the wordmark at its foot.
fn draw_rail(
    ui: &mut Ui<'_>,
    card: &Catalog,
    drawn: &mut Vec<([f32; 4], Act)>,
) {
    ui.text_line(Face::Semibold, 15.0, 20.0, MARGIN + 2.0, MARGIN, color::MUTED, "BROWSE");
    let mut y = 54.0;
    for (shelf, name) in SHELVES {
        let lit = card.shelf == shelf;
        if lit {
            ui.rounded(MARGIN, y, RAIL_W - MARGIN * 2.0, RAIL_ITEM_H, 12.0, color::raised());
            ui.fill(MARGIN, y + 12.0, 5.0, RAIL_ITEM_H - 24.0, CRIMSON);
        }
        let ink = if lit { color::text() } else { color::MUTED };
        let name = fitted(ui, Face::Semibold, BODY_TEXT, RAIL_W - MARGIN * 2.0 - 44.0, name);
        ui.text_line(
            Face::Semibold,
            BODY_TEXT,
            RAIL_ITEM_H,
            MARGIN + 24.0,
            y,
            ink,
            &name,
        );
        drawn.push(([MARGIN, y, RAIL_W - MARGIN * 2.0, RAIL_ITEM_H], Act::Shelf(shelf)));
        y += RAIL_ITEM_H + 6.0;
    }
    // The wordmark, just above the footer.
    let base = ui.h - FOOT_H;
    let tile = 44.0;
    let ty = base - tile - 18.0;
    ui.rounded(MARGIN, ty, tile, tile, 10.0, CRIMSON);
    ui.text_centered(Face::Semibold, 24.0, MARGIN + tile / 2.0, ty + 9.0, color::WHITE, "N");
    ui.text_line(
        Face::Semibold,
        16.0,
        24.0,
        MARGIN + tile + 12.0,
        ty + 10.0,
        color::hex(0x24a5f5, 255),
        "NEMESIS",
    );
}

"""

def replace_span(path: Path, start: str, end: str, new: str) -> None:
    text = path.read_text(encoding="utf-8")
    i = text.index(start)
    j = text.index(end, i)
    path.write_text(text[:i] + new + text[j:], encoding="utf-8")


def patch_catalog_overhaul(root: Path) -> None:
    """The mock-approved catalog (design/catalog-overhaul.png): left shelf rail, search + crimson
    Done on top, two-column cards with monogram tiles and crimson Install, a status line at the
    foot, over a dimmed view of the game."""
    rs = root / "crates/sunrise-client-gameplay/src/game/starling/mod_catalog.rs"

    replace_exact(rs,
        "use super::native_builds::{density, wrapped};",
        "use super::native_builds::{density, running as running_native, wrapped};")

    replace_exact(rs,
        "const MARGIN: f32 = 16.0;\n"
        "/// What's above and below the list.\n"
        "const HEAD_H: f32 = 158.0;\n"
        "const FOOT_H: f32 = 78.0;\n"
        "/// A row and the gap under it: three and a half rows show on a phone.\n"
        "const ROW_H: f32 = 132.0;\n"
        "const ROW_GAP: f32 = 12.0;\n"
        "/// A row's button.\n"
        "const ROW_BUTTON_W: f32 = 190.0;",
        "const MARGIN: f32 = 16.0;\n"
        "/// The left rail's width.\n"
        "const RAIL_W: f32 = 236.0;\n"
        "/// What's above and below the grid.\n"
        "const HEAD_H: f32 = 92.0;\n"
        "const FOOT_H: f32 = 84.0;\n"
        "/// A card and the gap under it: two cards per row.\n"
        "const GRID_ROW_H: f32 = 196.0;\n"
        "const GRID_GAP: f32 = 14.0;\n"
        "/// A card's height.\n"
        "const CARD_H: f32 = 182.0;\n"
        "/// A shelf in the left rail.\n"
        "const RAIL_ITEM_H: f32 = 64.0;\n"
        "/// A row's button.\n"
        "const ROW_BUTTON_W: f32 = 190.0;")

    # Grid constants for the mock's crimson accent and monogram tiles.
    replace_exact(rs,
        "const CONFIRM_H: f32 = 270.0;\n",
        "const CONFIRM_H: f32 = 270.0;\n"
        "/// Crimson for the primary action (Done / Install): #E0243C, in the HUD's byte order.\n"
        "const CRIMSON: u32 = color::hex(0x3c24e0, 255);\n"
        "/// The monogram tiles, picked by a hash of the title.\n"
        "const TILES: [u32; 4] = [\n"
        "    color::hex(0x2b56e2, 255), // ember\n"
        "    color::hex(0x3bb9e8, 255), // gold\n"
        "    color::hex(0x8e6e4e, 255), // steel\n"
        "    color::hex(0x3b7d2f, 255), // leaf\n"
        "];\n")

    # draw_confirm still sets the question in TITLE_TEXT; the grid uses its own sizes.
    replace_exact(rs, "const NEAR_END: f32 = 3.0 * ROW_H;", "const NEAR_END: f32 = 2.0 * GRID_ROW_H;")

    replace_exact(rs,
        "/// The list's height with `rows` rows and its last line.\n"
        "fn content_h(rows: usize) -> f32 {\n"
        "    rows as f32 * ROW_H + END_H\n"
        "}",
        "/// The grid's height with `rows` entries two per row, and its last line.\n"
        "fn content_h(rows: usize) -> f32 {\n"
        "    rows.div_ceil(2) as f32 * GRID_ROW_H + END_H\n"
        "}")

    # Installed pill splitter no longer used by the grid.
    replace_span(rs,
        "fn installed_parts(",
        "\n/// The question over everything while the player is asked",
        "")

    # The cards, two per row.
    replace_span(rs,
        "fn draw_list(",
        "\n/// The title, Close, the three shelves and the search box.",
        NEW_DRAW_LIST)

    # Search + Done on top, and the new rail.
    replace_span(rs,
        "fn draw_head(",
        "\n/// The versions toggle on its shelf",
        NEW_DRAW_HEAD_AND_RAIL)

    # The foot: the toggles stay; the status text becomes the mock's caption when idle.
    replace_exact(rs,
        "        let mut y = foot;\n"
        "        for line in fitted_lines(ui, Face::Regular, BODY_TEXT, status_w, 2, notice) {\n"
        "            ui.text(Face::Regular, BODY_TEXT, MARGIN, y, ink, &line);\n"
        "            y += BODY_LINE;\n"
        "        }\n"
        "    }\n"
        "}",
        "        let mut y = foot;\n"
        "        for line in fitted_lines(ui, Face::Regular, BODY_TEXT, status_w, 2, notice) {\n"
        "            ui.text(Face::Regular, BODY_TEXT, MARGIN, y, ink, &line);\n"
        "            y += BODY_LINE;\n"
        "        }\n"
        "    } else {\n"
        "        let caption = if running_native().is_some() {\n"
        "            \"Now: a build with your native mods.\"\n"
        "        } else {\n"
        "            \"Now: Rust from the APK, without native mods.\"\n"
        "        };\n"
        "        let line = fitted(ui, Face::Regular, BODY_TEXT, status_w, caption);\n"
        "        ui.text(Face::Regular, BODY_TEXT, MARGIN, foot, color::MUTED, &line);\n"
        "    }\n"
        "}",
    )

    # The frame: dim the game underneath, draw the rail.
    replace_exact(rs,
        "        ui.fill(0.0, 0.0, w, h, color::bg());\n"
        "        draw_list(&mut ui, card, &shared, edge, &mut drawn);\n"
        "        // The rows go under these two.\n"
        "        ui.fill(0.0, 0.0, w, HEAD_H, color::bg());\n"
        "        ui.fill(0.0, h - FOOT_H, w, FOOT_H, color::bg());\n"
        "        draw_head(&mut ui, card, edge, &mut drawn);",
        "        ui.fill(0.0, 0.0, w, h, color::with_alpha(color::bg(), 0.78));\n"
        "        draw_list(&mut ui, card, &shared, edge, &mut drawn);\n"
        "        // The grid goes under these two.\n"
        "        ui.fill(0.0, 0.0, w, HEAD_H, color::with_alpha(color::bg(), 0.88));\n"
        "        ui.fill(0.0, h - FOOT_H, w, FOOT_H, color::with_alpha(color::bg(), 0.88));\n"
        "        draw_rail(&mut ui, card, &mut drawn);\n"
        "        draw_head(&mut ui, card, edge, &mut drawn);",
    )

    # native_builds: let the screen see which build it runs.
    nb = root / "crates/sunrise-client-gameplay/src/game/starling/native_builds.rs"
    replace_exact(nb,
        "/// The build this game runs, when it is one (StarlingActivity names it).\n"
        "fn running() -> Option<String> {",
        "/// The build this game runs, when it is one (StarlingActivity names it).\n"
        "pub(super) fn running() -> Option<String> {")

def patch_title_screen_cleanup(root: Path) -> None:
    """The title screen's clean-up (workstream B): remove the top-left "Playing as…" account
    chip, the compact fps chip drawn over menus, and the Bedrock-style player preview (with its
    name and "Customize..." button) at the right of the main menu — the preview's code is gone
    too, not just its draw call.

    Note: the in-game Account screen was only reachable through the chip; it stays in the
    binary (and is still reachable from tests) but nothing opens it from the menu. Skin
    Customization remains reachable via Options → Skin Customization... . The fps Overlay
    setting still applies in the world. The wardrobe's preview (Options → Skin
    Customization) shares the model machinery, which is kept.
    """
    # 1. The top-left account chip in Mode::Main (title/preset_buttons.rs).
    preset = root / "crates/sunrise-client/src/title/preset_buttons.rs"
    replace_exact(preset,
        "                if crate::accounts::in_game() {\n"
        "                    buttons.push(b(4.0, 4.0, 120.0, &account::main_label(), true, 80));\n"
        "                }\n",
        "                // Nemesis: the account chip is gone; sign-in happens in the launcher.\n")

    # The label helper only the chip used goes with it.
    account = root / "crates/sunrise-client/src/title/account.rs"
    replace_span(account,
        "pub(super) fn main_label() -> String {\n",
        "fn rows(h: f32) -> usize {",
        "")

    # 2. The compact fps chip over menus (sunrise-perf-overlay).
    overlay = root / "crates/sunrise-perf-overlay/src/lib.rs"
    replace_span(overlay,
        "    /// Starling: over a menu (`Canvas::over_menu`), on a phone, the frames per second alone in a\n",
        "    pub fn draw(&self, mode: Overlay, canvas: &mut dyn Canvas) {",
        "")
    replace_exact(overlay,
        "        if cfg!(target_os = \"android\") && canvas.over_menu() {\n"
        "            self.draw_compact(canvas);\n"
        "            return;\n"
        "        }\n",
        "        if cfg!(target_os = \"android\") && canvas.over_menu() {\n"
        "            // Nemesis: no compact fps chip over menus.\n"
        "            return;\n"
        "        }\n")

    # 3. The Bedrock-style player preview and everything only it used, gone: the model
    #    drawing, the name tag, the Customize... button, the layout, the drag/turn/press
    #    machinery, the constants, the fields and the imports (CI builds with -D warnings;
    #    a never-read item is an error, not a warning). The wardrobe preview shares the
    #    model machinery (read_title_player / title_mob_tables / the `title` field), which
    #    stays.
    own_skin = root / "crates/sunrise-client-gameplay/src/game/starling/own_skin.rs"
    # From title_main's doc comment through draw_title_player's closing brace: the model, its
    # layout, its drag/press/release handlers and the draw entry point itself.
    replace_span(own_skin,
        "    /// Whether the title screen is on its main page, where its player stands.\n",
        "    /// The title screen's player's model",
        "")
    # TitleLayout, BUTTON_WIDTH and title_layout_in.
    replace_span(own_skin,
        "/// Where the title screen's player stands (GUI pixels).\n",
        "impl crate::game::ClientGame<'_> {",
        "")
    # Constants only the preview used.
    replace_exact(own_skin,
        "/// Degrees the title screen's player turns per GUI pixel dragged.\n"
        "const TITLE_TURN_PER_PIXEL: f32 = 2.0;\n\n",
        "")
    replace_exact(own_skin,
        "/// How far the title screen's player is turned toward the menu, in degrees, as Bedrock's stands.\n"
        "const TITLE_TURN: f32 = 25.0;\n",
        "")
    replace_exact(own_skin,
        "/// How long the title screen waits for a skin to come before it shows the default one.\n"
        "const SKIN_WAIT: Duration = Duration::from_secs(3);\n\n",
        "")
    # Fields only the preview read or wrote.
    replace_exact(own_skin,
        "    /// When the title screen first had its player to show (a skin to come is waited for a while),\n"
        "    /// and whether it shows now (its drag and button answer only then).\n"
        "    title_since: Option<Instant>,\n"
        "    title_visible: bool,\n"
        "    /// How far a drag turned it, and the drag going on: where it began and the turn then.\n"
        "    title_turn: f32,\n"
        "    title_drag: Option<(f32, f32)>,\n",
        "")
    # TitlePlayer keeps only the model (the wardrobe preview wears it).
    replace_exact(own_skin,
        "/// The title screen's player: the model wearing the own skin, and the name worlds open with.\n"
        "pub(in crate::game) struct TitlePlayer {\n"
        "    mob: Mob,\n"
        "    name: String,\n"
        "}",
        "/// The title screen's player: the model wearing the own skin.\n"
        "pub(in crate::game) struct TitlePlayer {\n"
        "    mob: Mob,\n"
        "}")
    replace_exact(own_skin,
        "        self.client.own_skin.title = Some(TitlePlayer {\n"
        "            mob: Mob::new(0, kind, Vec3::ZERO, 0.0),\n"
        "            name: String::new(),\n"
        "        });",
        "        self.client.own_skin.title = Some(TitlePlayer {\n"
        "            mob: Mob::new(0, kind, Vec3::ZERO, 0.0),\n"
        "        });")
    # Imports only the stubbed preview used, and one it shared (HudBatch was used only by it).
    replace_exact(own_skin, "    hud::HudBatch,\n", "")

    # Comments that still spoke of the preview.
    replace_exact(own_skin,
        "    /// The title screen's player, its skin and name looked at every frame.\n"
        "    title: Option<TitlePlayer>,",
        "    /// The title screen's player's model, kept for the wardrobe preview before the world's.\n"
        "    title: Option<TitlePlayer>,")
    replace_exact(own_skin,
        "    /// The title screen's player's model (its skin and name come every frame): the world's\n",
        "    /// The title screen's player's model (its skin comes every frame): the world's\n")
    # Imports only the preview used.
    replace_exact(own_skin, "    text::Text,\n", "")
    replace_exact(own_skin, "    title::Mode,\n", "")
    replace_exact(own_skin, "    options_ui::Page,\n", "")
    replace_exact(own_skin, "    ui,\n", "")

    # The wardrobe imported Page through own_skin for the preview's sake; now it takes it from
    # sunrise_client directly.
    wardrobe = root / "crates/sunrise-client-gameplay/src/game/starling/own_skin/wardrobe.rs"
    replace_exact(wardrobe, "use super::{Page, Worn};\n", "use super::Worn;\n")
    replace_exact(wardrobe,
        "    options_ui::AccountCape,\n",
        "    options_ui::{AccountCape, Page},\n")

    # The chip's removal made `buttons` immutable in Mode::Main.
    replace_exact(preset,
        "            Mode::Main => {\n"
        "                let mut buttons = self.main_buttons(w, h);\n",
        "            Mode::Main => {\n"
        "                let buttons = self.main_buttons(w, h);\n")

    # 3.5 The stale comment the chip left behind.
    replace_exact(preset,
        "                // Starling's account, where the game signs in itself: in the top left corner,\n"
        "                // clear of the logo, so vanilla's buttons stay as they are.\n"
        "                // Nemesis: the account chip is gone; sign-in happens in the launcher.\n",
        "                // Sign-in happens in the launcher; there are no account buttons here.\n")

    # 4. The preview's call sites.
    game_client = root / "crates/sunrise-client-gameplay/src/game/game_client.rs"
    replace_exact(game_client,
        "                            // Starling: the title screen's player turns under the pointer.\n"
        "                            self.drag_title_player();\n",
        "")
    replace_exact(game_client,
        "            self.draw_title_player(&mut batch);\n",
        "")
    replace_exact(game_client,
        "            if !pressed {\n"
        "                if left && self.client.screen != Screen::Options {\n"
        "                    self.release_title_player();\n"
        "                }\n"
        "                return Ok(left",
        "            if !pressed {\n"
        "                return Ok(left")
    replace_exact(game_client,
        "            if left && self.title_player_at(self.client.cursor) {\n"
        "                self.press_title_player();\n"
        "                return Ok(true);\n"
        "            }\n",
        "")

    touch_mod = root / "crates/sunrise-client-gameplay/src/game/starling/touch/mod.rs"
    replace_exact(touch_mod,
        "        // The title screen's player turns under the finger whichever way it moves.\n"
        "        if self.on_title_player((x, y)) {\n"
        "            return true;\n"
        "        }\n",
        "")


def patch_extra_options_button(root: Path) -> None:
    """Nemesis: the way into the launcher's menu is a button the game draws itself.

    A NativeActivity owns its window's surface, so no view laid over the game is ever
    composited; the button is therefore part of the game's own title and menu screens, and a
    press asks the launcher for its menu through StarlingActivity.openExtraOptions.
    """
    # 1. The platform hook the button calls: nothing happens where no platform registered one.
    platform = root / "crates/sunrise-client/src/platform.rs"
    replace_exact(platform,
        "static HOOKS: OnceLock<Hooks> = OnceLock::new();\n",
        "static HOOKS: OnceLock<Hooks> = OnceLock::new();\n"
        "\n"
        "/// Nemesis: how the game asks the launcher for its menu. The title and menu screens carry\n"
        "/// an EXTRA OPTIONS button of the launcher's own; pressing it calls this.\n"
        "static EXTRA_OPTIONS: OnceLock<fn()> = OnceLock::new();\n"
        "\n"
        "/// Registers the launcher's menu opener, once, before the game starts.\n"
        "pub fn set_extra_options(open: fn()) {\n"
        "    let _ = EXTRA_OPTIONS.set(open);\n"
        "}\n"
        "\n"
        "/// Asks the launcher for its menu; nothing happens where none was registered.\n"
        "pub fn open_extra_options() {\n"
        "    if let Some(open) = EXTRA_OPTIONS.get() {\n"
        "        open();\n"
        "    }\n"
        "}\n")

    # 2. Android: the opener is StarlingActivity.openExtraOptions.
    android = root / "crates/sunrise-client/src/android.rs"
    replace_exact(android,
        "/// The active network's DNS servers (StarlingActivity.dnsServers), for SRV lookups.\n",
        "/// Nemesis: the EXTRA OPTIONS button on the game's own menus asks the launcher for its\n"
        "/// menu (StarlingActivity.openExtraOptions).\n"
        "fn open_extra_options() {\n"
        "    with_activity(|env, activity| {\n"
        "        env.call_method(activity, \"openExtraOptions\", \"()V\", &[]).map(drop)\n"
        "    });\n"
        "}\n"
        "\n"
        "/// The active network's DNS servers (StarlingActivity.dnsServers), for SRV lookups.\n")
    replace_exact(android,
        "    sunrise_protocol::set_name_servers(dns_servers);\n",
        "    crate::platform::set_extra_options(open_extra_options);\n"
        "    sunrise_protocol::set_name_servers(dns_servers);\n")

    # 3. The button, in the top left corner of every screen of the title menu.
    preset = root / "crates/sunrise-client/src/title/preset_buttons.rs"
    replace_exact(preset,
        "pub(super) const ADDED_IDS: u8 = sunrise_hooks::title::FIRST_ID;\n",
        "pub(super) const ADDED_IDS: u8 = sunrise_hooks::title::FIRST_ID;\n"
        "\n"
        "/// Nemesis: the launcher's own button, and the id its press carries.\n"
        "pub(super) const EXTRA_OPTIONS_ID: u8 = 81;\n"
        "\n"
        "/// Where the EXTRA OPTIONS button sits: the top left corner, clear of the logo, the\n"
        "/// edition banner and vanilla's centred buttons.\n"
        "pub(super) fn extra_options_rect() -> [f32; 4] {\n"
        "    [4.0, 4.0, 110.0, 20.0]\n"
        "}\n")
    replace_exact(preset,
        "        let b = button;\n        match &self.mode {\n",
        "        let b = button;\n        let mut out = match &self.mode {\n")
    replace_exact(preset,
        "                .collect(),\n        }\n    }\n}\n\n/// A plain 20-pixel-high button at `x`, `y`, `w` wide.\n",
        "                .collect(),\n        };\n"
        "        // Nemesis: the launcher's button, on every screen of the title menu.\n"
        "        let rect = extra_options_rect();\n"
        "        out.push(b(\n"
        "            rect[0],\n"
        "            rect[1],\n"
        "            rect[2],\n"
        "            &lang::get_or(\"sunrise.title.extra_options\", \"EXTRA OPTIONS\"),\n"
        "            true,\n"
        "            EXTRA_OPTIONS_ID,\n"
        "        ));\n"
        "        out\n"
        "    }\n}\n\n/// A plain 20-pixel-high button at `x`, `y`, `w` wide.\n")

    # 4. Its press: the launcher's, never one of the game's own actions.
    title = root / "crates/sunrise-client/src/title.rs"
    replace_exact(title,
        "        let mut counts: std::collections::HashMap<String, u32> = std::collections::HashMap::new();\n",
        "        // Nemesis: the EXTRA OPTIONS button is the launcher's, so its press never reaches\n"
        "        // the game's own buttons: it asks the launcher for its menu.\n"
        "        {\n"
        "            let [bx, by, bw, bh] = preset_buttons::extra_options_rect();\n"
        "            if (bx..bx + bw).contains(&x) && (by..by + bh).contains(&y) {\n"
        "                crate::platform::open_extra_options();\n"
        "                return (Action::None, true, true);\n"
        "            }\n"
        "        }\n"
        "        let mut counts: std::collections::HashMap<String, u32> = std::collections::HashMap::new();\n")

    # 5. The same button on the in-game menu (the pause screen), drawn and pressed there.
    screens = root / "crates/sunrise-client-gameplay/src/game/interface/screens.rs"
    replace_exact(screens,
        "/// The pause menu grid's origin: GridLayout of two 98px columns (padding 4),\n",
        "/// Nemesis: where the launcher's EXTRA OPTIONS button sits on the in-game menu: the top\n"
        "/// left corner, clear of the centred rows and the icon row under them.\n"
        "fn extra_options_rect() -> [f32; 4] {\n"
        "    [4.0, 4.0, 110.0, 20.0]\n"
        "}\n"
        "\n"
        "/// The pause menu grid's origin: GridLayout of two 98px columns (padding 4),\n")
    replace_exact(screens,
        "        let mut tooltip = None;\n"
        "        let draw_pause_button =\n",
        "        // Nemesis: the launcher's EXTRA OPTIONS button, top left of the in-game menu.\n"
        "        let extra = extra_options_rect();\n"
        "        let extra_label = Text::literal(sunrise_game_data::lang::get_or(\n"
        "            \"sunrise.title.extra_options\",\n"
        "            \"EXTRA OPTIONS\",\n"
        "        ));\n"
        "        ui::button(\n"
        "            batch,\n"
        "            atlas,\n"
        "            extra[0],\n"
        "            extra[1],\n"
        "            extra[2],\n"
        "            extra[3],\n"
        "            &extra_label,\n"
        "            true,\n"
        "            ui::hovered(self.client.cursor, extra[0], extra[1], extra[2], extra[3]),\n"
        "        );\n"
        "        let mut tooltip = None;\n"
        "        let draw_pause_button =\n")
    replace_exact(screens,
        "    fn pause_click_inner(&mut self) -> Result<bool> {\n"
        "        let (w, h) = {\n",
        "    fn pause_click_inner(&mut self) -> Result<bool> {\n"
        "        // Nemesis: the EXTRA OPTIONS button is the launcher's, so its press is answered\n"
        "        // before any of the game's own buttons and never becomes one of their actions.\n"
        "        {\n"
        "            let [bx, by, bw, bh] = extra_options_rect();\n"
        "            if ui::hovered(self.client.cursor, bx, by, bw, bh) {\n"
        "                self.play_audio_button_click();\n"
        "                sunrise_client::platform::open_extra_options();\n"
        "                return Ok(true);\n"
        "            }\n"
        "        }\n"
        "        let (w, h) = {\n")


def patch_rename_settings_keys(root: Path) -> None:
    """Rename the engine's player-settings and save-data file/key names.

    The user asked for the Nemesis-branded settings/save names, accepting that
    existing installs' settings reset. These are runtime file and key names, not
    developer docs. Renamed everywhere the game reads/writes or its own tooling
    writes them: *.rs, *.py, *.java, *.toml (outside historical changelogs under
    changes/), *.json and .gitignore.

    NOT renamed:
      - docs/ and *.md (upstream documentation kept as-is);
      - changes/*.toml (historical changelogs; rewriting them falsifies history);
      - the engine's internal data-format files (sunrise-resources.json,
        sunrise-prepare.json, sunrise-native.json, sunrise-mods.txt is renamed:
        it holds the player's enabled-mods toggles);
      - SUNRISE_* environment variables (the launcher <-> game contract);
      - "sunrise.*" lang KEYS (internal identifiers; the values already say Nemesis);
      - "sunrise.key.category" (a lang key), "sunrise.extras.shader_pack_key" (caption);
      - the wire protocol and the upstream registry (sunrise-protocol, playsunrise.net).
    """
    renames = [
        ("sunrise-extras.txt", "nemesis-extras.txt"),
        ("sunrise-graphics.txt", "nemesis-graphics.txt"),
        ("sunrise-touch.json", "nemesis-touch.json"),
        ("sunrise-pad.txt", "nemesis-pad.txt"),
        ("sunrise-keypad.json", "nemesis-keypad.json"),
        ("sunrise-controller.txt", "nemesis-controller.txt"),
        ("sunrise-player.txt", "nemesis-player.txt"),  # also covers the .part tmp file
        ("sunrise-bluemap.txt", "nemesis-bluemap.txt"),
        ("sunrise-appearance.json", "nemesis-appearance.json"),
        ("sunrise-skins.json", "nemesis-skins.json"),
        ("sunrise-mods.txt", "nemesis-mods.txt"),
        ("SunriseCollider", "NemesisCollider"),
        ("sunrise.shader_pack_key", "nemesis.shader_pack_key"),
    ]
    skip_dirs = {".git", "target", "node_modules", "docs", "changes"}
    allowed_suffixes = {".rs", ".py", ".java", ".toml", ".json", ".gitignore"}
    totals = {old: 0 for old, _ in renames}
    for path in root.rglob("*"):
        if not path.is_file():
            continue
        if set(path.parts) & skip_dirs:
            continue
        if path.suffix.lower() not in allowed_suffixes and path.name != ".gitignore":
            continue
        try:
            text = path.read_text(encoding="utf-8")
        except (UnicodeDecodeError, ValueError):
            continue
        original = text
        for old, new in renames:
            count = text.count(old)
            if count:
                totals[old] += count
                text = text.replace(old, new)
        if text != original:
            path.write_text(text, encoding="utf-8")
    for old, new in renames:
        print(f"    renamed {totals[old]:4d} x  {old} -> {new}")


def patch_rename_mod_folders(root: Path) -> None:
    """Rename the engine's mod folder names to the Nemesis ones.

    The launcher (ContentInstaller, RustClientManager, GameFolder) moved the mod folders to
    nemesis-mods and nemesis-native-mods; the engine side goes with it here. The registry URL the
    game downloads mods from (sunrise-org.github.io/sunrise-mods) is a third-party service and
    keeps its name. Runs after patch_rename_settings_keys, which has already renamed
    sunrise-mods.txt to nemesis-mods.txt.
    """
    renames = [
        ("sunrise-native-mods", "nemesis-native-mods"),
        ("sunrise-mods", "nemesis-mods"),
    ]
    url_sentinel = "\x00SUNRISE_REGISTRY_URL\x00"
    skip_dirs = {".git", "target", "node_modules", "docs", "changes"}
    allowed_suffixes = {".rs", ".py", ".java", ".toml", ".json", ".gitignore"}
    totals = {old: 0 for old, _ in renames}
    for path in root.rglob("*"):
        if not path.is_file():
            continue
        if set(path.parts) & skip_dirs:
            continue
        if path.suffix.lower() not in allowed_suffixes and path.name != ".gitignore":
            continue
        try:
            text = path.read_text(encoding="utf-8")
        except (UnicodeDecodeError, ValueError):
            continue
        original = text
        text = text.replace("sunrise-org.github.io/sunrise-mods", url_sentinel)
        for old, new in renames:
            count = text.count(old)
            if count:
                totals[old] += count
                text = text.replace(old, new)
        text = text.replace(url_sentinel, "sunrise-org.github.io/sunrise-mods")
        if text != original:
            path.write_text(text, encoding="utf-8")
    for old, new in renames:
        print(f"    renamed {totals[old]:4d} x  {old} -> {new}")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("starling_dir", type=Path)
    parser.add_argument("--version", default="0.9.3.1")
    parser.add_argument("--version-code", type=int, default=101)
    args = parser.parse_args()

    root = args.starling_dir.resolve()
    patch_build_apk(root, args.version, args.version_code)
    patch_branding(root)
    patch_updates(root)
    patch_touch_controls(root)
    patch_direct_game_mode(root)
    patch_touch_profile_live(root)
    patch_headless_preparer(root)
    patch_prepare_watchdog(root)
    patch_shared_folder_repair(root)
    patch_connect_cancel_touch(root)
    patch_launcher_cape(root)
    patch_boot_splash(root)
    patch_accounts_sync(root)
    patch_browse_label(root)
    patch_scrollbar_smooth(root)
    patch_hotbar_touch_gestures(root)
    patch_title_screen_cleanup(root)
    patch_extra_options_button(root)
    patch_options_main_page(root)
    patch_rebrand_sunrise(root)
    patch_rename_settings_keys(root)
    patch_rename_mod_folders(root)
    patch_catalog_overhaul(root)
    print(f"Successfully patched Starling at {root} -> Rust {args.version} (code {args.version_code})")


if __name__ == "__main__":
    main()
