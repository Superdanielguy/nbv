package dev.servercontrol.mod;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keeps the mod up to date (settings in config/servercontrol-updater.properties). At launch it checks the repo's
 * latest "build-N" release; a newer ServerControlMod jar is downloaded next to this one as "*.jar.pending" (the game ignores that name), and when the game
 * closes the old jar is swapped for it. So: a new build comes out, you relaunch, and you're on it.
 */
public final class ModUpdater {
	private ModUpdater() {}

	static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
			.followRedirects(HttpClient.Redirect.NEVER).build();

	static void start() {
		Thread t = new Thread(() -> log(check()), "ServerControl updater");
		t.setDaemon(true);
		t.start();
	}

	/** checks now, off the game thread, and tells the player in chat (the /modupdate command) */
	static void checkNow(java.util.function.Consumer<String> reply) {
		Thread t = new Thread(() -> {
			String r = check();
			log(r);
			reply.accept(r);
		}, "ServerControl updater");
		t.setDaemon(true);
		t.start();
	}

	static void log(String s) {
		System.out.println("[ServerControl updater] " + s);
		// a new build is waiting: say so on screen too
		if (s.contains("relaunch")) toast("ServerControl mod updated", s.replace("build", "Build"));
	}

	/** a little popup in the corner of the screen */
	static void toast(String title, String text) {
		try {
			net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
			mc.execute(() -> {
				try {
					// the toast manager moved around between versions: find it, and SystemToast.add, by type
					Object tm = null;
					for (Object owner : new Object[]{mc, mc.gui}) {
						for (java.lang.reflect.Method m : owner.getClass().getMethods())
							if (m.getParameterCount() == 0 && m.getReturnType().getSimpleName().equals("ToastManager")) { tm = m.invoke(owner); break; }
						if (tm != null) break;
					}
					if (tm == null) return;
					for (java.lang.reflect.Method m : net.minecraft.client.gui.components.toasts.SystemToast.class.getMethods()) {
						if (!m.getName().equals("add") || m.getParameterCount() != 4 || !m.getParameterTypes()[0].isInstance(tm)) continue;
						m.invoke(null, tm, net.minecraft.client.gui.components.toasts.SystemToast.SystemToastId.PERIODIC_NOTIFICATION,
								net.minecraft.network.chat.Component.literal(title), net.minecraft.network.chat.Component.literal(text));
						break;
					}
				} catch (Throwable ignored) {}
			});
		} catch (Throwable ignored) {}
	}

	// ------------------------------------------------------------------ updates sent by the server

	/** this mod's jar in the mods folder, or null when not running from one */
	static Path myJar() {
		Optional<ModContainer> me = FabricLoader.getInstance().getModContainer(ServerControlMod.ID);
		if (me.isEmpty()) return null;
		List<Path> paths = me.get().getOrigin().getPaths();
		if (paths.isEmpty()) return null;
		Path jar = paths.get(0);
		return Files.isRegularFile(jar) && jar.getFileName().toString().endsWith(".jar") ? jar : null;
	}

	/** the version of the mod's sources this jar was built from (stamped by CI) */
	static String mySrc() {
		try (var in = ModUpdater.class.getResourceAsStream("/servercontrol_src.txt")) {
			return in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
		} catch (IOException e) {
			return "";
		}
	}

	static int myBuild() {
		return FabricLoader.getInstance().getModContainer(ServerControlMod.ID).map(m -> build(m.getMetadata().getVersion().getFriendlyString())).orElse(0);
	}

	static void reply(int status, int b) {
		java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate(9);
		buf.put((byte) 7).putInt(status).putInt(b);
		try {
			net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new Payloads.Reply(buf.array()));
		} catch (RuntimeException ignored) {}
	}

	static byte[] incoming;
	static int incomingBuild, incomingGot;
	static boolean[] incomingParts;

	/** packet 33: the server says it needs build `want` (its jar is `size` bytes) */
	public static void serverWants(int want, int size, String src) {
		int mine = myBuild();
		Path jar = myJar();
		// running from the dev environment, already on it (or newer), or the mod's sources haven't changed since: fine
		if (jar == null || mine >= want || (!src.isEmpty() && src.equals(mySrc()))) { reply(0, mine); return; }
		try {
			Path pending = newestPending(jar.getParent());
			if (pending != null && build(pending.getFileName().toString()) >= want) {
				swapOnExit(jar, pending);
				reply(2, mine);
				return;
			}
		} catch (IOException ignored) {}
		incoming = new byte[Math.max(0, size)];
		incomingBuild = want;
		incomingGot = 0;
		incomingParts = null;
		reply(1, mine);
	}

	/** packet 34: one part of the jar */
	public static void serverPart(int b, int idx, int parts, int total, byte[] data, int off, int len) {
		if (incoming == null || b != incomingBuild || total != incoming.length) return;
		if (incomingParts == null) incomingParts = new boolean[parts];
		if (idx < 0 || idx >= parts || incomingParts[idx]) return;
		System.arraycopy(data, off, incoming, idx * 200_000, len);
		incomingParts[idx] = true;
		if (++incomingGot < parts) return;
		byte[] all = incoming;
		incoming = null;
		Path jar = myJar();
		if (jar == null || all.length < 1000 || all[0] != 'P' || all[1] != 'K') return;
		try {
			Path mods = jar.getParent();
			String name = "ServerControlMod-1.0." + b + ".jar";
			Path part = mods.resolve(name + ".part"), ready = mods.resolve(name + ".pending");
			Files.write(part, all);
			Files.move(part, ready, StandardCopyOption.REPLACE_EXISTING);
			pendingSwap = ready;
			swapOnExit(jar, ready);
			log("build " + b + " received from the server: relaunch the game to use it");
			reply(3, myBuild());
		} catch (IOException e) {
			log("couldn't save the update from the server: " + e);
		}
	}

	/** looks for a newer build and downloads it; returns what happened */
	static synchronized String check() {
		try {
			Optional<ModContainer> me = FabricLoader.getInstance().getModContainer(ServerControlMod.ID);
			if (me.isEmpty()) return "the mod isn't loaded?";
			List<Path> paths = me.get().getOrigin().getPaths();
			if (paths.isEmpty()) return "can't find the mod's jar";
			Path jar = paths.get(0);
			// only a real jar in a mods folder (not when running from the dev environment)
			if (!Files.isRegularFile(jar) || !jar.getFileName().toString().endsWith(".jar")) return "not running from a mods folder";
			Path mods = jar.getParent();
			int mine = build(me.get().getMetadata().getVersion().getFriendlyString());

			// a build downloaded last time that didn't get swapped in yet (the game crashed or was killed)
			Path pending = newestPending(mods);
			int waiting = pending == null ? 0 : build(pending.getFileName().toString());
			if (waiting > mine) swapOnExit(jar, pending);

			Path cfgFile = FabricLoader.getInstance().getConfigDir().resolve("servercontrol-updater.properties");
			java.util.Properties cfg = new java.util.Properties();
			if (Files.exists(cfgFile)) try (var in = Files.newBufferedReader(cfgFile, StandardCharsets.UTF_8)) { cfg.load(in); }
			else Files.writeString(cfgFile, """
					# ServerControl mod auto-update: at launch it checks the repo's latest build and swaps it in when the game closes.
					# enabled=false turns it off. A token is only needed if the repo is private.
					enabled=true
					repo=Superdanielguy/servercontrol
					token=
					""", StandardCharsets.UTF_8);
			if (cfg.getProperty("enabled", "true").trim().equalsIgnoreCase("false")) return "auto-update is off";
			String token = cfg.getProperty("token", "").trim(), repo = cfg.getProperty("repo", "Superdanielguy/servercontrol").trim();

			HttpResponse<String> res = HTTP.send(api("https://api.github.com/repos/" + repo + "/releases/latest", token)
					.header("Accept", "application/vnd.github+json").build(), HttpResponse.BodyHandlers.ofString());
			if (res.statusCode() == 404) return "no release yet";
			if (res.statusCode() != 200) return "GitHub said " + res.statusCode();
			String body = res.body();
			Matcher tag = Pattern.compile("\"tag_name\"\\s*:\\s*\"build-(\\d+)\"").matcher(body);
			if (!tag.find()) return "no build release found";
			int latest = Integer.parseInt(tag.group(1));
			if (latest <= mine) return "up to date (build " + mine + ")";
			if (latest <= waiting) return "build " + waiting + " is downloaded already: relaunch the game to use it";
			Matcher asset = Pattern.compile("\"url\"\\s*:\\s*\"(https://api\\.github\\.com/repos/[^\"]+/releases/assets/\\d+)\"[^{}]*?\"name\"\\s*:\\s*\"(ServerControlMod-[^\"]+\\.jar)\"").matcher(body);
			if (!asset.find()) return "build " + latest + " has no mod jar";
			Path part = mods.resolve(asset.group(2) + ".part"), ready = mods.resolve(asset.group(2) + ".pending");
			if (!download(asset.group(1), token, part)) { Files.deleteIfExists(part); return "downloading build " + latest + " failed"; }
			Files.move(part, ready, StandardCopyOption.REPLACE_EXISTING);
			// an older download that never got used isn't needed any more
			if (pending != null && !pending.equals(ready)) Files.deleteIfExists(pending);
			pendingSwap = ready;
			swapOnExit(jar, ready);
			return "build " + latest + " downloaded (you're on " + mine + "): relaunch the game to use it";
		} catch (Exception e) {
			return "couldn't check for updates: " + e;
		}
	}

	/** the build number at the end of a version / file name like 1.0.83 or ServerControlMod-1.0.83.jar.pending */
	static int build(String s) {
		Matcher m = Pattern.compile("(\\d+)(?:\\.jar)?(?:\\.pending)?$").matcher(s);
		return m.find() ? Integer.parseInt(m.group(1)) : 0;
	}

	static Path newestPending(Path mods) throws IOException {
		Path best = null;
		try (var s = Files.list(mods)) {
			for (Path p : (Iterable<Path>) s::iterator) {
				String n = p.getFileName().toString();
				if (n.startsWith("ServerControlMod-") && n.endsWith(".jar.pending") && (best == null || build(n) > build(best.getFileName().toString()))) best = p;
			}
		}
		return best;
	}

	static HttpRequest.Builder api(String url, String token) {
		HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30))
				.header("X-GitHub-Api-Version", "2022-11-28")
				.header("User-Agent", "ServerControl-mod-updater");
		if (token != null && !token.isBlank()) b.header("Authorization", "Bearer " + token);
		return b;
	}

	static boolean download(String assetUrl, String token, Path to) throws Exception {
		HttpResponse<Path> res = HTTP.send(api(assetUrl, token).header("Accept", "application/octet-stream").build(), HttpResponse.BodyHandlers.ofFile(to));
		if (res.statusCode() / 100 == 3) {
			String loc = res.headers().firstValue("location").orElse(null);
			if (loc == null) return false;
			res = HTTP.send(HttpRequest.newBuilder(URI.create(loc)).timeout(Duration.ofMinutes(2)).header("User-Agent", "ServerControl-mod-updater").build(),
					HttpResponse.BodyHandlers.ofFile(to));
		}
		if (res.statusCode() != 200 || Files.size(to) < 1000) return false;
		try (var in = Files.newInputStream(to)) {
			byte[] sig = in.readNBytes(2);
			return sig.length == 2 && sig[0] == 'P' && sig[1] == 'K';
		}
	}

	static boolean hooked;

	/**
	 * When the game closes: remove the running jar and rename the pending one to a .jar. Windows keeps the running
	 * jar locked until the game has fully exited, so there a small Java process ({@link Swap}) waits for that first.
	 */
	/** the download that gets swapped in when the game closes (the newest one) */
	static volatile Path pendingSwap;

	static synchronized void swapOnExit(Path old, Path first) {
		if (pendingSwap == null) pendingSwap = first;
		if (hooked) return;
		hooked = true;
		Runtime.getRuntime().addShutdownHook(new Thread(() -> {
			Path pending = pendingSwap;
			String name = pending.getFileName().toString();
			Path fresh = pending.resolveSibling(name.substring(0, name.length() - ".pending".length()));
			try {
				if (System.getProperty("os.name", "").toLowerCase().contains("win")) {
					// a copy of the Swap class outside the mods folder (this jar is the one being replaced)
					Path dir = Path.of(System.getProperty("java.io.tmpdir"), "servercontrol-swap");
					Path cls = dir.resolve("dev/servercontrol/mod/Swap.class");
					Files.createDirectories(cls.getParent());
					try (var in = ModUpdater.class.getResourceAsStream("/dev/servercontrol/mod/Swap.class")) {
						if (in == null) return;
						Files.write(cls, in.readAllBytes());
					}
					String exe = ProcessHandle.current().info().command()
							.orElse(Path.of(System.getProperty("java.home"), "bin", "javaw.exe").toString());
					new ProcessBuilder(exe, "-cp", dir.toString(), "dev.servercontrol.mod.Swap",
							old.toAbsolutePath().toString(), pending.toAbsolutePath().toString(), fresh.toAbsolutePath().toString())
							.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
				} else {
					Files.deleteIfExists(old);
					Files.move(pending, fresh, StandardCopyOption.REPLACE_EXISTING);
				}
			} catch (Exception ignored) {
				// the pending jar just stays put (the game ignores it) and the swap is tried again next time
			}
		}, "ServerControl update swap"));
	}

}
