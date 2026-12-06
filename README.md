# ServerControl

A Paper 26.2 plugin and a Fabric 26.2 client mod that let the server control players' gameplay settings.

- **Fog Lock**: fog can't be thinned or removed (Sodium Extra, BactroMod, or any other mod): never less than vanilla.
- **Block Fullbright**: brightness capped at vanilla's max, no night vision without the effect.
- **Require the Mod**: players without the mod are kicked on join.

`/servercontrol` (or `/sc`) opens the settings menu (ops). `/sc reload` reloads config.yml. `/scupdate` checks for a new build.

Every push to `main` builds both jars and publishes a `build-N` release. The plugin downloads new builds by itself
(used after a restart). The mod updates itself at launch, and the server also sends players its own mod build when
theirs is older.
