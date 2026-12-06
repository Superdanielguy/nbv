package dev.nbv;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Server-side control of client gameplay settings. The server decides (from /nbv) whether fog can be
 * thinned and whether fullbright is allowed; the NBV mod on each client enforces it.
 */
public final class NBV extends JavaPlugin implements Listener {
    private static NBV instance;
    /** players whose mod has said hello (registered our channel) */
    final Set<UUID> modded = new HashSet<>();

    public static NBV get() { return instance; }

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();
        // settings added in newer builds go into an existing config.yml (what's there already is kept)
        getConfig().options().copyDefaults(true);
        saveConfig();
        Net.register(this);
        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getPluginManager().registerEvents(new Gui(), this);
        AntiCheat.enable(this);
        Updater.enable(this);
    }

    public File jarFile() { return getFile(); }

    public boolean fogLock() { return getConfig().getBoolean("fog-lock", true); }
    public boolean blockFullbright() { return getConfig().getBoolean("block-fullbright", true); }
    public boolean requireMod() { return getConfig().getBoolean("require-mod", true); }

    public boolean hasMod(Player p) { return modded.contains(p.getUniqueId()); }

    /** tell every player's mod the current rules */
    public void pushLocks() {
        for (Player p : Bukkit.getOnlinePlayers()) if (hasMod(p)) Net.locks(p, fogLock(), blockFullbright());
    }

    @EventHandler
    public void onChannel(PlayerRegisterChannelEvent e) {
        if (!e.getChannel().equals(Net.OUT)) return;
        Player p = e.getPlayer();
        if (!modded.add(p.getUniqueId())) return;
        Net.locks(p, fogLock(), blockFullbright());
        ModSync.ask(p);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        // the mod registers its channel right as the player joins; give it a few seconds
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (!p.isOnline() || hasMod(p) || !requireMod() || p.hasPermission("nbv.bypassmod")) return;
            String link = getConfig().getString("mod-link", "");
            p.kick(Txt.c("&cThis server needs the &fNBV mod&c.\n&7Install it (Fabric, 26.2)"
                    + (link == null || link.isBlank() ? "" : ":\n&f" + link) + "&7, then rejoin."));
        }, 100);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        modded.remove(e.getPlayer().getUniqueId());
        ModSync.quit(e.getPlayer());
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] args) {
        if (cmd.getName().equalsIgnoreCase("nbvupdate")) {
            s.sendMessage(Txt.c("&7Checking for a new NBV build..."));
            Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
                String r = Updater.check(this);
                Bukkit.getScheduler().runTask(this, () -> s.sendMessage(Txt.c(r)));
            });
            return true;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            reloadConfig();
            pushLocks();
            s.sendMessage(Txt.c("&aNBV config reloaded."));
            return true;
        }
        if (!(s instanceof Player p)) {
            s.sendMessage("fog-lock=" + fogLock() + " block-fullbright=" + blockFullbright() + " require-mod=" + requireMod() + " (use /sc reload after editing config.yml)");
            return true;
        }
        Gui.open(p);
        return true;
    }
}
