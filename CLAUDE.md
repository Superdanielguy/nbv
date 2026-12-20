# NBV: notes for Claude

Handed over from the Claude chat that built this repo (December 2026). The user is Superdanielguy. They write
casually and fast (typos are normal); answer plainly and briefly. Their main project is Authority SMP
(`Superdanielguy/authority-smp-plugin`, has its own CLAUDE.md); NBV reuses its fog and fullbright code and its
updater.

## What this is

- **Plugin**: a Paper 26.2 plugin (`src/`, `dev.nbv`). It is built against paper-api only, without the server jar.
- **Mod**: a Fabric 26.2 client mod (`mod/`, `dev.nbv.mod`) that enforces what the server says.
- **`/nbv`** (alias `/sc`, ops) opens a chest GUI (`Gui.java`):
  - **Fog Lock**: fog never below vanilla. Sodium Extra's and BactroMod's fog are forced to vanilla.
  - **Block Fullbright**: gamma capped at 1.0, BactroMod's gamma multiplier set to 1, night vision only with the
    real effect.
  - **Require the Mod**: kicks anyone whose mod hasn't registered the `nbv:net` channel within 5 seconds.
  - **Anti-Cheat** (`AntiCheat.java`): the three checks from the ServerSideAntiCheat plugin, without ProtocolLib.
    1. **client brand**: a substring match;
    2. **registered channels**: an exact match;
    3. **anvil translation probe**: a translation key is pulled from each listed Modrinth mod's newest Fabric jar
       and cached in `anticheat-cache.yml`. On join, a "Checking..." anvil holds a name tag named with that key, and
       `PrepareAnvilEvent`'s rename text shows whether the client resolved it.
    - The lists can be edited in the GUI (right-click removes, Add takes the entry from chat).
    - Ops bypass is on by default.
- **Locks in the mod** (`Locks.java`): on from the moment you join a server with the plugin (detected with
  `canSend(nbv:reply)`), until the server says otherwise, like Authority's `ServerFog`. Nothing changes elsewhere.
- **Network**: server to mod on `nbv:net`: id 1 locks, 2 the mod build the server wants, 3 mod jar parts. Mod to
  server on `nbv:reply`: id 7 update status.

## Build and release

- **CI** (`.github/workflows/build.yml`): builds the mod, puts it in the plugin as `modjar/NBVMod.jar`, builds the
  plugin, and on main publishes release `build-N` (`NBV.jar`, `NBVMod-1.0.N.jar`). It keeps the last 15 releases.
  There is no local Minecraft toolchain, so check every change on CI.
- **Public repo**: no token is needed. The plugin self-updates (`Updater`, `/nbvupdate`) and fills new config keys
  into an existing config.yml. The mod self-updates at launch, and the server pushes its mod build to older clients
  (`ModSync`).
- **Latest at handover**: build-3.

## Rules (same as for Authority)

- **No unrequested changes**: do what they ask, and offer extras instead of adding them.
- **Sending jars**: send them as **.zip**, because their browser blocks .jar downloads.
- **Tokens**: never ask for or paste any.

## Open / untested

- **Not tested**: nothing has been tested on a real server yet. The anvil probe may not work on 26.2 if Mojang
  closed the translation trick; the user was asked to test it with Ops Bypass off and Xaero's Minimap installed.
- **Resource-pack idea**: they asked how well fullbright could be blocked without a mod. The suggestion was a
  required server resource pack that overrides the lightmap core shader (Iris/Sodium can bypass it), plus adding
  fullbright mods such as Gamma Utils to the probe list. Not built; offered as an `/nbv` toggle.
