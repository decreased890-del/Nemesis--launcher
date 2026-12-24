# Why capes weren't showing in game

A cape equipped in the Skin Library reaches the game by two separate routes. Both were broken;
the Rust one is fixed in the engine patches, the Java one is fixed here.

## Rust edition (Starling engine)

A cape equipped in the launcher is written as `nemesis-cape.png` next to `options.txt`, and the
patched engine reads that file as the player's cape:

- `status_client.rs` turns `show_cape` on while the file exists — the game rewrites `options.txt`
  from memory, so a cape equipped mid-session would otherwise stay hidden behind a stale
  "Cape: off".
- `wardrobe.rs` overrides the profile's remembered cape choice with `Local("nemesis-cape")` while
  the file exists.
- `wardrobe.rs::cape_image` decodes `nemesis-cape.png` itself, rather than going through
  `Library::image`, which only accepts `wardrobe-` names and 64-character ids and would refuse
  the launcher's name outright.

The launcher must therefore write the file at exactly **64x32** — `read_cape` rejects every other
size — which `normalizeCapeForRust` already does.

## Java edition (CustomSkinLoader) — fixed here

`CustomSkinLoader` resolves a load list entry's paths **relative to its own folder**
(`LegacyLoader.getTextureUrl`: `new File(CustomSkinLoader.DATA_DIR, url)`), and its `LocalSkin`
profile reads:

```
LocalSkin/skins/{USERNAME}.png
LocalSkin/capes/{USERNAME}.png
LocalSkin/elytras/{USERNAME}.png
```

The launcher wrote to `CustomSkinLoader/capes/` and `CustomSkinLoader/skins/` — one level up from
where anything looks — and its generated config named the files as
`CustomSkinLoader/capes/{USERNAME}.png`, which resolves to
`CustomSkinLoader/CustomSkinLoader/capes/…`: a folder inside the one the mod reads. Nothing was
ever found, so no cape (and no local skin) appeared in the Java edition.

The config was broken in three further ways, each enough on its own to lose the cape:

- `if (cfg.exists()) return;` — a config written once was never repaired, so every player who had
  ever run the game kept the broken list;
- an `"enable"` key and an `"enableDynamicSkull"` key, neither of which is a field of the mod's
  `Config` (the real switch is `enableCape`);
- the entry carried no `elytra` path.

### What this branch does

- Textures are written where the load list looks: `CustomSkinLoader/LocalSkin/{skins,capes}/`.
- The config is read, repaired and rewritten instead of being skipped when it exists. The
  `LocalSkin` entry is kept only if it names exactly the files written above; otherwise it is
  replaced with the mod's own paths, and placed **first** in the list so a cape equipped in the
  launcher outranks the account's own.
- Every other source the player configured is preserved, in its order, and the mod's default
  `ElyBy` / `Mojang` sources are appended only when missing, never duplicated. A player who has
  turned capes off (`"enableCape": false`) keeps them off.
- Unknown keys from older builds are dropped, and files an older build wrote in the wrong folder
  are **moved** into `LocalSkin/` rather than deleted — a cape equipped before this build keeps
  showing after the update. A file already in `LocalSkin/` wins, so a fresh copy is never
  overwritten by a stale one.
- The startup account sync now writes the Java copy too, so an existing install heals on the next
  launch instead of waiting for the player to equip the cape again.

### Checking it on a device

After equipping a cape, the Java edition should have:

```
<game dir>/CustomSkinLoader/LocalSkin/capes/<username>.png
<game dir>/CustomSkinLoader/CustomSkinLoader.json   (loadlist[0].name == "LocalSkin")
```

and the Rust edition:

```
<player dir>/nemesis-cape.png                       (64x32)
```

## Verification and limits

- The Rust patches were applied end to end to the pinned upstream commit (`7a34d592…`) with the
  same command CI runs, and the patched `cape_image`, choice override and `show_cape` gate read
  back correct.
- The Java file parses cleanly, and the config merge was exercised against four real inputs: no
  config, this repo's older broken config, a player config with their own sources, and an already
  correct config. In every case the mod's resolved cape path equals the path the launcher writes.
- **No compilation was possible** in the build sandbox (no `javac`, no Rust toolchain, package
  indexes unavailable), so a CI build is the real confirmation.
