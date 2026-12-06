package dev.servercontrol.mod;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

/**
 * What the server's ServerControl plugin says this client may do (the same as Authority's ServerFog): on a server
 * with the plugin, both locks are on from the moment you join until the server says otherwise; in singleplayer and on
 * other servers nothing is touched.
 */
public final class Locks {
	/** what the server switched on; both on until told otherwise */
	static volatile boolean fog = true, bright = true;
	/** got a packet from the plugin since joining */
	static volatile boolean seen;
	/** bumped when the locks change, so cached settings are rebuilt */
	public static volatile int version;

	static void init() {
		ClientPlayConnectionEvents.JOIN.register((h, s, mc) -> reset());
		ClientPlayConnectionEvents.DISCONNECT.register((h, mc) -> reset());
	}

	static void reset() {
		seen = false;
		fog = true;
		bright = true;
		version++;
	}

	static void set(int flags) {
		seen = true;
		fog = (flags & 1) != 0;
		bright = (flags & 2) != 0;
		version++;
	}

	/** true while connected to a server with the ServerControl plugin */
	public static boolean forced() {
		net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
		if (mc.getConnection() == null || mc.level == null) return false;
		if (seen) return true;
		try {
			return net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.canSend(Payloads.Reply.TYPE);
		} catch (Throwable t) {
			return false;
		}
	}

	/** on a ServerControl server with the fog lock on: fog can't go below vanilla */
	public static boolean fogLocked() { return fog && forced(); }

	/** on a ServerControl server with the fullbright block on */
	public static boolean brightLocked() { return bright && forced(); }

	private static Object vanilla;
	private static boolean triedVanilla;

	/** Sodium Extra's fog settings at its own defaults (vanilla), or null without Sodium Extra */
	public static Object vanillaSodiumFog() {
		if (!triedVanilla) {
			triedVanilla = true;
			try {
				vanilla = Class.forName("me.flashyreese.mods.sodiumextra.client.config.SodiumExtraGameOptions$AtmosphericFogSettings").getConstructor().newInstance();
			} catch (Throwable t) {
				vanilla = null;
			}
		}
		return vanilla;
	}

	private Locks() {}
}
