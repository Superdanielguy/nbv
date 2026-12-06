package dev.servercontrol.mod.mixin;

import dev.servercontrol.mod.Locks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * BactroMod reads its settings through Config.load() every frame. On a ServerControl server it gets a copy of your
 * settings with fog and brightness back at vanilla (every fog on, gamma multiplier 1, night vision untouched);
 * everything else you set (item sizes, shield offset...) stays. Skipped when BactroMod isn't installed.
 */
@Pseudo
@Mixin(targets = "de.daniel.bactromod.config.Config", remap = false)
public abstract class BactroModMixin {
	private static Object servercontrol$from, servercontrol$copy;
	private static long servercontrol$at;
	private static int servercontrol$ver;

	@Inject(method = "load", at = @At("RETURN"), cancellable = true, require = 0, remap = false)
	@SuppressWarnings({"rawtypes", "unchecked"})
	private static void servercontrol$vanillaFogAndBrightness(CallbackInfoReturnable cir) {
		boolean fog = Locks.fogLocked(), bright = Locks.brightLocked();
		if (!fog && !bright) return;
		Object cfg = cir.getReturnValue();
		if (cfg == null) return;
		long now = System.currentTimeMillis();
		if (cfg != servercontrol$from || servercontrol$copy == null || now - servercontrol$at > 1000 || servercontrol$ver != Locks.version) {
			try {
				Object c = cfg.getClass().getConstructor().newInstance();
				for (Field f : cfg.getClass().getFields()) {
					if (Modifier.isStatic(f.getModifiers()) || Modifier.isFinal(f.getModifiers())) continue;
					f.set(c, f.get(cfg));
				}
				if (fog) for (String n : new String[]{"atmosphericFog", "waterFog", "lavaFog", "powderSnowFog", "blindnessFog", "darknessFog"}) set(c, n, true);
				if (bright) { set(c, "nightVision", true); set(c, "gammaMultiplier", 1); }
				servercontrol$ver = Locks.version;
				servercontrol$copy = c;
				servercontrol$from = cfg;
				servercontrol$at = now;
			} catch (Throwable t) {
				return;
			}
		}
		cir.setReturnValue(servercontrol$copy);
	}

	private static void set(Object o, String name, Object v) {
		try {
			Field f = o.getClass().getField(name);
			if (f.getType() == boolean.class) f.setBoolean(o, (Boolean) v);
			else if (f.getType() == int.class) f.setInt(o, ((Number) v).intValue());
		} catch (Throwable ignored) {}
	}
}
