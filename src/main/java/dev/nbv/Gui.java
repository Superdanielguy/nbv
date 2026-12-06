package dev.nbv;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * /nbv: the settings menus. Main: the client locks and the anti-cheat. Anti-cheat: the checks on/off and their lists.
 * Lists: every entry (right-click removes it) and an Add button (type the new entry in chat).
 */
public final class Gui implements Listener {
    /** players typing a new list entry in chat: which list */
    static final Map<UUID, String> awaiting = new ConcurrentHashMap<>();

    enum Page { MAIN, ANTICHEAT, LIST }

    static final class Holder implements InventoryHolder {
        final Page page;
        String path;
        int pageNo;
        Inventory inv;
        Holder(Page page) { this.page = page; }
        @Override public Inventory getInventory() { return inv; }
    }

    static NBV pl() { return NBV.get(); }

    // ---------------------------------------------------------------- main

    static final int FOG = 10, BRIGHT = 12, MOD = 14, AC = 16, STATUS = 22;

    public static void open(Player p) {
        Holder h = new Holder(Page.MAIN);
        h.inv = Bukkit.createInventory(h, 27, Txt.c("&8NBV"));
        fillMain(h.inv);
        p.openInventory(h.inv);
    }

    static void fillMain(Inventory inv) {
        NBV pl = pl();
        background(inv);
        inv.setItem(FOG, toggle(Material.WHITE_WOOL, "Fog Lock", pl.fogLock(), List.of(
                "&7Fog can't be thinned or turned off",
                "&7by Sodium Extra, BactroMod or other mods:",
                "&7never less than vanilla's fog.")));
        inv.setItem(BRIGHT, toggle(Material.GLOWSTONE, "Block Fullbright", pl.blockFullbright(), List.of(
                "&7Brightness is capped at vanilla's max",
                "&7(\"Bright\"), and no night vision",
                "&7without the actual effect.")));
        inv.setItem(MOD, toggle(Material.COMMAND_BLOCK, "Require the Mod", pl.requireMod(), List.of(
                "&7Players without the NBV mod",
                "&7are kicked when they join.",
                "&8(Without the mod, the locks don't apply to them.)")));
        boolean ac = pl.getConfig().getBoolean("anticheat.enabled", true);
        inv.setItem(AC, item(ac ? Material.IRON_SWORD : Material.WOODEN_SWORD, (ac ? "&a" : "&c") + "Anti-Cheat", List.of(
                "&7Kicks players using banned clients",
                "&7or mods (brand, channels, mod probe).",
                "",
                ac ? "&a● ON" : "&c● OFF",
                "&eClick to open")));
        int modded = 0;
        for (Player p : Bukkit.getOnlinePlayers()) if (pl.hasMod(p)) modded++;
        inv.setItem(STATUS, item(Material.BOOK, "&fStatus", List.of(
                "&7Players online with the mod: &f" + modded + "&7/&f" + Bukkit.getOnlinePlayers().size(),
                "&7Build: &f" + pl.getPluginMeta().getVersion())));
    }

    // ---------------------------------------------------------------- anti-cheat

    static final int AC_ON = 4, AC_BRAND = 11, AC_CHANNEL = 13, AC_MODS = 15, AC_OPS = 22, AC_BACK = 18;

    static void openAntiCheat(Player p) {
        Holder h = new Holder(Page.ANTICHEAT);
        h.inv = Bukkit.createInventory(h, 27, Txt.c("&8NBV » Anti-Cheat"));
        fillAntiCheat(h.inv);
        p.openInventory(h.inv);
    }

    static boolean cfg(String key, boolean def) { return pl().getConfig().getBoolean(key, def); }

    static void fillAntiCheat(Inventory inv) {
        background(inv);
        inv.setItem(AC_ON, toggle(Material.IRON_SWORD, "Anti-Cheat", cfg("anticheat.enabled", true), List.of("&7All the checks below.")));
        inv.setItem(AC_BRAND, check(Material.NAME_TAG, "Client Brand", "brand", AntiCheat.BRANDS, List.of(
                "&7The name a client gives itself",
                "&7on joining (meteor, wurst, forge...).",
                "&7Kicks if it contains a listed word.")));
        inv.setItem(AC_CHANNEL, check(Material.REPEATER, "Mod Channels", "channel", AntiCheat.CHANNELS, List.of(
                "&7Network channels mods register",
                "&7on joining (litematica:main...).",
                "&7Kicks on an exact match.")));
        inv.setItem(AC_MODS, check(Material.ANVIL, "Mod Probe", "mod", AntiCheat.MODS, List.of(
                "&7Modrinth mod ids. Each is looked up,",
                "&7and on joining a quick anvil check",
                "&7shows whether the client has it.")));
        inv.setItem(AC_OPS, toggle(Material.GOLDEN_HELMET, "Ops Bypass", cfg("anticheat.ops-bypass", true), List.of(
                "&7Ops aren't checked.",
                "&8(Anyone with nbv.anticheat.bypass never is.)")));
        inv.setItem(AC_BACK, item(Material.ARROW, "&7Back", List.of()));
    }

    static ItemStack check(Material m, String name, String which, String path, List<String> lore) {
        boolean on = cfg("anticheat." + which + "-check", true);
        List<String> l = new ArrayList<>(lore);
        l.add("");
        l.add("&7Entries: &f" + AntiCheat.list(path).size());
        l.add(on ? "&a● ON" : "&c● OFF");
        l.add("&eLeft-click: &fedit the list");
        l.add("&eRight-click: &fturn " + (on ? "off" : "on"));
        ItemStack it = item(on ? m : Material.GRAY_DYE, (on ? "&a" : "&c") + name, l);
        if (on) it.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
        return it;
    }

    // ---------------------------------------------------------------- a list

    static final int LIST_BACK = 45, LIST_PREV = 48, LIST_ADD = 49, LIST_NEXT = 50;

    static String title(String path) {
        return switch (path) {
            case AntiCheat.BRANDS -> "Banned Brands";
            case AntiCheat.CHANNELS -> "Banned Channels";
            default -> "Banned Mods";
        };
    }

    static void openList(Player p, String path, int page) {
        Holder h = new Holder(Page.LIST);
        h.path = path;
        h.pageNo = page;
        h.inv = Bukkit.createInventory(h, 54, Txt.c("&8NBV » " + title(path)));
        fillList(h);
        p.openInventory(h.inv);
    }

    static void fillList(Holder h) {
        Inventory inv = h.inv;
        inv.clear();
        List<String> l = AntiCheat.list(h.path);
        int pages = Math.max(1, (l.size() + 44) / 45);
        h.pageNo = Math.max(0, Math.min(h.pageNo, pages - 1));
        for (int i = 0; i < 45; i++) {
            int idx = h.pageNo * 45 + i;
            if (idx >= l.size()) break;
            String v = l.get(idx);
            List<String> lore = new ArrayList<>();
            Material m = Material.PAPER;
            if (h.path.equals(AntiCheat.MODS)) {
                String key = AntiCheat.keys.get(v.toLowerCase(java.util.Locale.ROOT));
                String err = AntiCheat.fetchError.get(v.toLowerCase(java.util.Locale.ROOT));
                if (key != null && !key.isEmpty()) { lore.add("&7Checks for: &f" + key); m = Material.LIME_DYE; }
                else if (err != null) { lore.add("&cCan't be checked: " + err); m = Material.RED_DYE; }
                else { lore.add("&eLooking it up on Modrinth..."); m = Material.YELLOW_DYE; }
            }
            lore.add("");
            lore.add("&cRight-click: remove");
            inv.setItem(i, item(m, "&f" + v, lore));
        }
        ItemStack pane = item(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
        for (int i = 45; i < 54; i++) inv.setItem(i, pane);
        inv.setItem(LIST_BACK, item(Material.ARROW, "&7Back", List.of()));
        if (h.pageNo > 0) inv.setItem(LIST_PREV, item(Material.SPECTRAL_ARROW, "&7Previous page", List.of()));
        if (h.pageNo < pages - 1) inv.setItem(LIST_NEXT, item(Material.SPECTRAL_ARROW, "&7Next page", List.of()));
        String hint = switch (h.path) {
            case AntiCheat.BRANDS -> "&7a word in a client's name, like &fmeteor";
            case AntiCheat.CHANNELS -> "&7a channel, like &flitematica:main";
            default -> "&7a Modrinth id (from its page's URL), like &ffreecam";
        };
        inv.setItem(LIST_ADD, item(Material.LIME_CONCRETE, "&aAdd", List.of("&7Click, then type " + hint, "&7in chat (or &fcancel&7).")));
    }

    // ---------------------------------------------------------------- items

    static void background(Inventory inv) {
        ItemStack pane = item(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
        for (int i = 0; i < inv.getSize(); i++) inv.setItem(i, pane);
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

    static void flip(String key, boolean def) {
        pl().getConfig().set(key, !pl().getConfig().getBoolean(key, def));
        pl().saveConfig();
    }

    // ---------------------------------------------------------------- clicks

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Holder h) || !(e.getWhoClicked() instanceof Player p)) return;
        e.setCancelled(true);
        if (e.getClickedInventory() != e.getInventory() || !p.hasPermission("nbv.admin")) return;
        int slot = e.getSlot();
        boolean right = e.getClick() == ClickType.RIGHT || e.getClick() == ClickType.SHIFT_RIGHT;
        switch (h.page) {
            case MAIN -> {
                String key = switch (slot) {
                    case FOG -> "fog-lock";
                    case BRIGHT -> "block-fullbright";
                    case MOD -> "require-mod";
                    default -> null;
                };
                if (slot == AC) { click(p); openAntiCheat(p); return; }
                if (key == null) return;
                flip(key, true);
                pl().pushLocks();
                click(p);
                fillMain(e.getInventory());
            }
            case ANTICHEAT -> {
                switch (slot) {
                    case AC_ON -> flip("anticheat.enabled", true);
                    case AC_OPS -> flip("anticheat.ops-bypass", true);
                    case AC_BACK -> { click(p); open(p); return; }
                    case AC_BRAND, AC_CHANNEL, AC_MODS -> {
                        String which = slot == AC_BRAND ? "brand" : slot == AC_CHANNEL ? "channel" : "mod";
                        String path = slot == AC_BRAND ? AntiCheat.BRANDS : slot == AC_CHANNEL ? AntiCheat.CHANNELS : AntiCheat.MODS;
                        if (right) flip("anticheat." + which + "-check", true);
                        else { click(p); openList(p, path, 0); return; }
                    }
                    default -> { return; }
                }
                click(p);
                fillAntiCheat(e.getInventory());
            }
            case LIST -> {
                if (slot == LIST_BACK) { click(p); openAntiCheat(p); return; }
                if (slot == LIST_PREV) { h.pageNo--; click(p); fillList(h); return; }
                if (slot == LIST_NEXT) { h.pageNo++; click(p); fillList(h); return; }
                if (slot == LIST_ADD) {
                    awaiting.put(p.getUniqueId(), h.path);
                    p.closeInventory();
                    p.sendMessage(Txt.c("&eType the new entry for &f" + title(h.path) + " &ein chat &7(or &fcancel&7)."));
                    return;
                }
                if (slot < 45 && right) {
                    List<String> l = AntiCheat.list(h.path);
                    int idx = h.pageNo * 45 + slot;
                    if (idx >= l.size()) return;
                    AntiCheat.remove(h.path, l.get(idx));
                    p.playSound(p.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.6f, 0.8f);
                    fillList(h);
                }
            }
        }
    }

    static void click(Player p) {
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }
}
