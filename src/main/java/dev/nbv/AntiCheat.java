package dev.nbv;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * The anti-cheat checks (the same three as ServerSideAntiCheat, without needing ProtocolLib):
 * 1. client brand: the name the client gives itself on joining (vanilla, fabric, meteor...)
 * 2. mod channels: network channels a mod registers when joining
 * 3. mod probe: for each listed Modrinth mod, one of its translation keys is fetched from its jar; on joining, an anvil
 *    opens with a name tag named with that key. The client fills the rename box with the name as it shows it and sends
 *    it back: with the mod installed the key comes back as the mod's text, without it as the bare key.
 * A player caught by any of them is kicked.
 */
public final class AntiCheat implements Listener {
    static final String BRANDS = "anticheat.brands", CHANNELS = "anticheat.channels", MODS = "anticheat.mods";
    static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build();

    /** mod id to its probe key ("" = couldn't get one) */
    static final Map<String, String> keys = new ConcurrentHashMap<>();
    static final Map<String, String> fetchError = new ConcurrentHashMap<>();
    static File cacheFile;

    static NBV pl() { return NBV.get(); }

    public static void enable(NBV pl) {
        cacheFile = new File(pl.getDataFolder(), "anticheat-cache.yml");
        YamlConfiguration c = YamlConfiguration.loadConfiguration(cacheFile);
        for (String k : c.getKeys(false)) keys.put(k, c.getString(k, ""));
        Bukkit.getPluginManager().registerEvents(new AntiCheat(), pl);
        Bukkit.getScheduler().runTaskAsynchronously(pl, AntiCheat::fetchMissing);
    }

    static boolean on() { return pl().getConfig().getBoolean("anticheat.enabled", true); }
    static boolean check(String which) { return on() && pl().getConfig().getBoolean("anticheat." + which + "-check", true); }

    static List<String> list(String path) { return new ArrayList<>(pl().getConfig().getStringList(path)); }

    static boolean exempt(Player p) {
        if (p.hasPermission("nbv.anticheat.bypass")) return true;
        return p.isOp() && pl().getConfig().getBoolean("anticheat.ops-bypass", true);
    }

    static void kick(Player p, String reason) {
        Bukkit.getScheduler().runTask(pl(), () -> {
            if (!p.isOnline()) return;
            String msg = pl().getConfig().getString("anticheat.kick-message", "&c[AntiCheat] &fUnapproved client modification detected: &e%reason%");
            pl().getLogger().info("Anti-cheat kicked " + p.getName() + ": " + reason);
            for (Player o : Bukkit.getOnlinePlayers()) if (o.hasPermission("nbv.admin") && o != p) o.sendMessage(Txt.c("&8[NBV] &7" + p.getName() + " was kicked: &e" + reason));
            p.kick(Txt.c(msg.replace("%reason%", reason)));
        });
    }

    // ---------------------------------------------------------------- 1 + 2: brand and channels

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(pl(), () -> {
            if (!p.isOnline() || exempt(p)) return;
            if (check("brand")) {
                String brand = p.getClientBrandName();
                if (brand != null) {
                    String b = brand.toLowerCase(Locale.ROOT);
                    for (String bad : list(BRANDS)) if (!bad.isBlank() && b.contains(bad.toLowerCase(Locale.ROOT))) { kick(p, "client " + brand); return; }
                }
            }
            if (check("channel")) for (String ch : p.getListeningPluginChannels()) if (bannedChannel(ch)) { kick(p, "mod channel " + ch); return; }
            if (check("mod")) Probe.start(p);
        }, 20);
    }

    static boolean bannedChannel(String ch) {
        for (String bad : list(CHANNELS)) if (bad.equalsIgnoreCase(ch)) return true;
        return false;
    }

    @EventHandler
    public void onChannel(PlayerRegisterChannelEvent e) {
        if (!check("channel") || exempt(e.getPlayer())) return;
        if (bannedChannel(e.getChannel())) kick(e.getPlayer(), "mod channel " + e.getChannel());
    }

    // ---------------------------------------------------------------- 3: the anvil probe

    static final class Probe implements InventoryHolder {
        static final Map<UUID, Probe> running = new HashMap<>();
        final Player p;
        final List<Map.Entry<String, String>> todo = new ArrayList<>();
        int at = -1, reopened;
        String answer, prev;
        Inventory inv;
        BukkitTask task;
        boolean done;

        Probe(Player p) { this.p = p; }

        @Override public Inventory getInventory() { return inv; }

        static void start(Player p) {
            Probe pr = new Probe(p);
            for (String id : list(MODS)) {
                String key = keys.get(id.toLowerCase(Locale.ROOT));
                if (key != null && !key.isEmpty()) pr.todo.add(Map.entry(id, key));
            }
            if (pr.todo.isEmpty() || p.getOpenInventory().getTopInventory().getType() != InventoryType.CRAFTING) return;
            running.put(p.getUniqueId(), pr);
            pr.open();
            pr.task = Bukkit.getScheduler().runTaskTimer(pl(), pr::step, 3, 3);
        }

        void open() {
            inv = Bukkit.createInventory(this, InventoryType.ANVIL, Txt.c("&8Checking..."));
            p.openInventory(inv);
        }

        static ItemStack tag(String key) {
            ItemStack it = new ItemStack(Material.NAME_TAG);
            it.editMeta(m -> m.customName(Component.translatable(key)));
            return it;
        }

        /** every few ticks: read the answer to the last key, then show the next */
        void step() {
            if (done) return;
            if (!p.isOnline()) { finish(); return; }
            if (at >= 0) {
                String key = todo.get(at).getValue();
                if (answer != null) {
                    String bare = key.length() > 50 ? key.substring(0, 50) : key;
                    if (!answer.isEmpty() && !answer.equals(bare)) { finish(); kick(p, "mod " + todo.get(at).getKey()); return; }
                } else if (++waited < 6) return; // no answer yet: give it a moment
            }
            waited = 0;
            prev = answer;
            answer = null;
            if (++at >= todo.size()) { finish(); return; }
            inv.setItem(0, tag(todo.get(at).getValue()));
        }

        int waited;

        void finish() {
            done = true;
            if (task != null) task.cancel();
            running.remove(p.getUniqueId());
            if (inv != null) inv.clear();
            if (p.isOnline() && p.getOpenInventory().getTopInventory().getHolder() == this) p.closeInventory();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onAnvil(PrepareAnvilEvent e) {
        if (!(e.getInventory().getHolder() instanceof Probe pr) || pr.done) return;
        String t = e.getView().getRenameText();
        // (the server re-reports the last answer when the next name tag goes in: only a new answer counts)
        if (t != null && pr.at >= 0 && !t.equals(pr.prev)) pr.answer = t;
        e.setResult(null);
    }

    @EventHandler
    public void onProbeClick(InventoryClickEvent e) {
        if (e.getInventory().getHolder() instanceof Probe) e.setCancelled(true);
    }

    @EventHandler
    public void onProbeClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof Probe pr) || pr.done) return;
        e.getInventory().clear();
        // closed before it finished: open it again (a couple of times), the checks still have to run
        if (pr.reopened++ < 3) Bukkit.getScheduler().runTask(pl(), () -> { if (!pr.done && pr.p.isOnline()) { pr.open(); pr.at--; pr.answer = null; pr.waited = 0; } });
        else { pr.finish(); kick(pr.p, "closed the mod check"); }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Probe pr = Probe.running.get(e.getPlayer().getUniqueId());
        if (pr != null) pr.finish();
        Gui.awaiting.remove(e.getPlayer().getUniqueId());
    }

    // ---------------------------------------------------------------- probe keys from Modrinth

    static void fetchMissing() {
        boolean changed = false;
        for (String id : list(MODS)) {
            String k = id.toLowerCase(Locale.ROOT);
            if (keys.containsKey(k) && !keys.get(k).isEmpty()) continue;
            changed |= fetch(k);
        }
        if (changed) saveCache();
    }

    static synchronized void saveCache() {
        YamlConfiguration c = new YamlConfiguration();
        keys.forEach(c::set);
        try { c.save(cacheFile); } catch (Exception ignored) {}
    }

    static final Pattern LANG = Pattern.compile("assets/([^/]+)/lang/en_us\\.json");

    /** finds the newest Fabric build of a Modrinth project and takes a translation key from it */
    static boolean fetch(String id) {
        try {
            String loaders = URLEncoder.encode("[\"fabric\"]", StandardCharsets.UTF_8);
            HttpResponse<String> res = HTTP.send(get("https://api.modrinth.com/v2/project/" + URLEncoder.encode(id, StandardCharsets.UTF_8) + "/version?loaders=" + loaders),
                    HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() == 404) { fetchError.put(id, "not on Modrinth"); keys.put(id, ""); return true; }
            if (res.statusCode() != 200) { fetchError.put(id, "Modrinth said " + res.statusCode()); return false; }
            JsonArray versions = JsonParser.parseString(res.body()).getAsJsonArray();
            for (int v = 0; v < Math.min(3, versions.size()); v++) {
                JsonArray files = versions.get(v).getAsJsonObject().getAsJsonArray("files");
                String url = null;
                for (JsonElement f : files) if (f.getAsJsonObject().get("primary").getAsBoolean()) url = f.getAsJsonObject().get("url").getAsString();
                if (url == null && !files.isEmpty()) url = files.get(0).getAsJsonObject().get("url").getAsString();
                if (url == null) continue;
                HttpResponse<byte[]> jar = HTTP.send(get(url), HttpResponse.BodyHandlers.ofByteArray());
                if (jar.statusCode() != 200) continue;
                String key = keyFrom(jar.body());
                if (key != null) {
                    keys.put(id, key);
                    fetchError.remove(id);
                    pl().getLogger().info("Anti-cheat: probe key for " + id + " is " + key);
                    return true;
                }
            }
            fetchError.put(id, "no English text in its jar");
            keys.put(id, "");
            return true;
        } catch (Exception e) {
            fetchError.put(id, "couldn't reach Modrinth");
            return false;
        }
    }

    static HttpRequest get(String url) {
        return HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60)).header("User-Agent", "Superdanielguy/nbv").build();
    }

    /** a key from the mod's English lang file: one with the mod's own namespace in it, if there is one */
    static String keyFrom(byte[] jar) throws Exception {
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(jar))) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                var m = LANG.matcher(e.getName());
                if (!m.matches()) continue;
                String ns = m.group(1);
                JsonObject lang = JsonParser.parseString(new String(z.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
                String fallback = null;
                for (var en : lang.entrySet()) {
                    String k = en.getKey();
                    if (!en.getValue().isJsonPrimitive()) continue;
                    String val = en.getValue().getAsString();
                    if (val.isBlank() || val.equals(k) || val.contains("%")) continue;
                    if (k.contains(ns)) return k;
                    if (fallback == null) fallback = k;
                }
                if (fallback != null) return fallback;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- editing the lists (from the GUI)

    static void add(String path, String value) {
        List<String> l = list(path);
        String v = value.trim();
        if (path.equals(MODS)) v = v.toLowerCase(Locale.ROOT);
        for (String s : l) if (s.equalsIgnoreCase(v)) return;
        l.add(v);
        pl().getConfig().set(path, l);
        pl().saveConfig();
        if (path.equals(MODS)) {
            String id = v;
            Bukkit.getScheduler().runTaskAsynchronously(pl(), () -> { if (fetch(id)) saveCache(); });
        }
    }

    static void remove(String path, String value) {
        List<String> l = list(path);
        l.removeIf(s -> s.equalsIgnoreCase(value));
        pl().getConfig().set(path, l);
        pl().saveConfig();
    }

    /** chat typed after "Add" in a list: that's the new entry */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent e) {
        String path = Gui.awaiting.remove(e.getPlayer().getUniqueId());
        if (path == null) return;
        e.setCancelled(true);
        String text = Txt.plain(e.message()).trim();
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(pl(), () -> {
            if (!text.equalsIgnoreCase("cancel") && !text.isEmpty()) {
                add(path, text);
                p.sendMessage(Txt.c("&aAdded &f" + text + "&a."));
            }
            Gui.openList(p, path, 0);
        });
    }
}
