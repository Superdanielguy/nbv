package dev.servercontrol;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** /servercontrol: the settings menu (click a setting to switch it; it applies to everyone straight away) */
public final class Gui implements Listener {
    static final int FOG = 11, BRIGHT = 13, MOD = 15;

    static final class Holder implements InventoryHolder {
        Inventory inv;
        @Override public Inventory getInventory() { return inv; }
    }

    public static void open(Player p) {
        Holder h = new Holder();
        Inventory inv = Bukkit.createInventory(h, 27, Txt.c("&8ServerControl"));
        h.inv = inv;
        fill(inv);
        p.openInventory(inv);
    }

    static void fill(Inventory inv) {
        ServerControl pl = ServerControl.get();
        ItemStack pane = item(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
        for (int i = 0; i < inv.getSize(); i++) inv.setItem(i, pane);
        inv.setItem(FOG, toggle(Material.WHITE_WOOL, "Fog Lock", pl.fogLock(), List.of(
                "&7Fog can't be thinned or turned off",
                "&7by Sodium Extra, BactroMod or other mods:",
                "&7never less than vanilla's fog.")));
        inv.setItem(BRIGHT, toggle(Material.GLOWSTONE, "Block Fullbright", pl.blockFullbright(), List.of(
                "&7Brightness is capped at vanilla's max",
                "&7(\"Bright\"), and no night vision",
                "&7without the actual effect.")));
        inv.setItem(MOD, toggle(Material.COMMAND_BLOCK, "Require the Mod", pl.requireMod(), List.of(
                "&7Players without the ServerControl mod",
                "&7are kicked when they join.",
                "&8(Without the mod, nothing here applies to them.)")));
        int modded = 0;
        for (Player p : Bukkit.getOnlinePlayers()) if (pl.hasMod(p)) modded++;
        inv.setItem(22, item(Material.BOOK, "&fStatus", List.of(
                "&7Players online with the mod: &f" + modded + "&7/&f" + Bukkit.getOnlinePlayers().size(),
                "&7Build: &f" + pl.getPluginMeta().getVersion())));
    }

    static ItemStack toggle(Material m, String name, boolean on, List<String> lore) {
        List<String> l = new ArrayList<>(lore);
        l.add("");
        l.add(on ? "&a● ON &8- click to turn off" : "&c● OFF &8- click to turn on");
        ItemStack it = item(on ? m : Material.GRAY_DYE, (on ? "&a" : "&c") + name, l);
        if (on) it.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
        return it;
    }

    static ItemStack item(Material m, String name, List<String> lore) {
        ItemStack it = new ItemStack(m);
        it.editMeta(meta -> {
            meta.displayName(Txt.c(name));
            meta.lore(lore.stream().map(Txt::c).toList());
        });
        return it;
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Holder) || !(e.getWhoClicked() instanceof Player p)) return;
        e.setCancelled(true);
        if (e.getClickedInventory() != e.getInventory() || !p.hasPermission("servercontrol.admin")) return;
        String key = switch (e.getSlot()) {
            case FOG -> "fog-lock";
            case BRIGHT -> "block-fullbright";
            case MOD -> "require-mod";
            default -> null;
        };
        if (key == null) return;
        ServerControl pl = ServerControl.get();
        boolean now = !pl.getConfig().getBoolean(key, true);
        pl.getConfig().set(key, now);
        pl.saveConfig();
        pl.pushLocks();
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, now ? 1.4f : 0.9f);
        fill(e.getInventory());
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }
}
