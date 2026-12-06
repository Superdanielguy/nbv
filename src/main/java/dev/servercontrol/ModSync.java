package dev.servercontrol;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Keeps everyone's mod on the same build as the server. The plugin jar carries the mod jar of its own build
 * (CI puts it in as modjar/ServerControlMod.jar). When someone with the mod joins, the server tells their mod which build
 * it needs; an older mod asks for it, the server sends it over (no GitHub, no token), the mod saves it to swap in when
 * the game closes, and the player is told to relaunch. They can't play on an old mod: anyone who doesn't end up on the
 * right build is kicked with that message.
 */
public final class ModSync {
    private ModSync() {}

    /** the mod jar inside this plugin and its build (0 = none, e.g. a local build: then nothing is checked) */
    static byte[] jar;
    static int build;
    /** which version of the mod's sources it is (unchanged sources = no update needed, whatever the build number) */
    static String src = "";
    /** players we're waiting to hear back from */
    static final Map<UUID, Long> ASKED = new HashMap<>();
    static final int CHUNK = 200_000;

    static void load() {
        if (jar != null) return;
        try (InputStream in = ServerControl.class.getResourceAsStream("/modjar/ServerControlMod.jar");
             InputStream bn = ServerControl.class.getResourceAsStream("/modjar/build.txt");
             InputStream sr = ServerControl.class.getResourceAsStream("/modjar/src.txt")) {
            if (in == null || bn == null) { jar = new byte[0]; return; }
            jar = in.readAllBytes();
            build = Integer.parseInt(new String(bn.readAllBytes()).trim());
            if (sr != null) src = new String(sr.readAllBytes()).trim();
        } catch (Exception e) {
            jar = new byte[0];
            build = 0;
        }
    }

    static boolean enabled() {
        load();
        return build > 0 && jar.length > 1000 && ServerControl.get().getConfig().getBoolean("require-latest-mod", true);
    }

    /** right after the "has the mod" check passes on join */
    static void ask(Player p) {
        if (!enabled() || p.hasPermission("servercontrol.bypassmod")) return;
        ASKED.put(p.getUniqueId(), System.currentTimeMillis());
        p.sendPluginMessage(ServerControl.get(), Net.OUT, Net.bytes(2, o -> { o.writeInt(build); o.writeInt(jar.length); o.writeUTF(src); }));
        // a mod from before this check never answers: it's too old to update itself, so it has to be replaced by hand
        later(200, () -> {
            Long at = ASKED.get(p.getUniqueId());
            if (!p.isOnline() || at == null || at > System.currentTimeMillis()) return; // answered, or the jar is on its way
            ASKED.remove(p.getUniqueId());
            String link = ServerControl.get().getConfig().getString("mod-link", "");
            p.kick(Txt.c("&cYour &fServerControl mod &cis too old to update itself.\n&7Replace it with the newest build (" + build + ")"
                    + (link == null || link.isBlank() ? "" : ":\n&f" + link) + "&7, then rejoin.\n&8After that it updates itself."));
        });
    }

    /**
     * the mod's answer: 0 = it's on this build (or newer), 1 = it's older and wants the jar,
     * 2 = it already has this build downloaded and waiting (they need to relaunch), 3 = it saved the jar we sent
     */
    static void reply(Player p, int status, int theirs) {
        if (!enabled()) return;
        switch (status) {
            case 0 -> ASKED.remove(p.getUniqueId());
            case 1 -> {
                ASKED.put(p.getUniqueId(), System.currentTimeMillis() + 60_000); // sending can take a moment
                later(1200, () -> {
                    if (!p.isOnline() || !ASKED.containsKey(p.getUniqueId())) return;
                    ASKED.remove(p.getUniqueId());
                    p.kick(Txt.c("&cUpdating your &fServerControl mod &cdidn't finish.\n&7Rejoin to try again."));
                });
                p.sendActionBar(Txt.c("&eUpdating your ServerControl mod to build " + build + "..."));
                int parts = (jar.length + CHUNK - 1) / CHUNK;
                for (int i = 0; i < parts; i++) {
                    int from = i * CHUNK, len = Math.min(CHUNK, jar.length - from), idx = i;
                    // a part per tick so the connection isn't flooded
                    later(1 + i, () -> {
                        if (!p.isOnline()) return;
                        p.sendPluginMessage(ServerControl.get(), Net.OUT, Net.bytes(3, o -> {
                            o.writeInt(build); o.writeInt(idx); o.writeInt(parts); o.writeInt(jar.length);
                            o.writeInt(len); o.write(jar, from, len);
                        }));
                    });
                }
            }
            case 2, 3 -> {
                ASKED.remove(p.getUniqueId());
                p.kick(Txt.c("&aYour &fServerControl mod &awas updated to build " + build + "!\n\n&fClose Minecraft fully and launch it again&7,\n&7then rejoin."));
            }
            default -> {}
        }
    }

    static void quit(Player p) { ASKED.remove(p.getUniqueId()); }

    static void later(long ticks, Runnable r) {
        Bukkit.getScheduler().runTaskLater(ServerControl.get(), r, ticks);
    }
}
