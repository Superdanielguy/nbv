package dev.servercontrol.mod;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

/**
 * What the server's ServerControl plugin says this client may do. Nothing is locked until a server with the plugin
 * says so, and everything is unlocked again on leaving: singleplayer and other servers are untouched.
 */
public final class Locks {
	static volatile boolean fog, bright;
	/** bumped when the locks change, so cached settings are rebuilt */
	public static volatile int version;

	static void init() {
		ClientPlayConnectionEvents.JOIN.register((h, s, mc) -> set(0));
		ClientPlayConnectionEvents.DISCONNECT.register((h, mc) -> set(0));
	}

	static void set(int flags) {
		fog = (flags & 1) != 0;
		bright = (flags & 2) != 0;
		version++;
	}

	/** fog can't go below vanilla */
	public static boolean fogLocked() { return fog; }

	/** no fullbright */
	public static boolean brightLocked() { return bright; }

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
