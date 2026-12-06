package dev.nbv.mod.mixin;

import dev.nbv.mod.Locks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * BactroMod reads its settings through Config.load() every frame. On a NBV server it gets a copy of your
 * settings with fog and brightness back at vanilla (every fog on, gamma multiplier 1, night vision untouched);
 * everything else you set (item sizes, shield offset...) stays. Skipped when BactroMod isn't installed.
 */
@Pseudo
@Mixin(targets = "de.daniel.bactromod.config.Config", remap = false)
public abstract class BactroModMixin {
	private static Object nbv$from, nbv$copy;
	private static long nbv$at;
	private static int nbv$ver;

	@Inject(method = "load", at = @At("RETURN"), cancellable = true, require = 0, remap = false)
	@SuppressWarnings({"rawtypes", "unchecked"})
	private static void nbv$vanillaFogAndBrightness(CallbackInfoReturnable cir) {
		boolean fog = Locks.fogLocked(), bright = Locks.brightLocked();
		if (!fog && !bright) return;
		Object cfg = cir.getReturnValue();
		if (cfg == null) return;
		long now = System.currentTimeMillis();
		if (cfg != nbv$from || nbv$copy == null || now - nbv$at > 1000 || nbv$ver != Locks.version) {
			try {
				Object c = cfg.getClass().getConstructor().newInstance();
				for (Field f : cfg.getClass().getFields()) {
					if (Modifier.isStatic(f.getModifiers()) || Modifier.isFinal(f.getModifiers())) continue;
					f.set(c, f.get(cfg));
				}
				if (fog) for (String n : new String[]{"atmosphericFog", "waterFog", "lavaFog", "powderSnowFog", "blindnessFog", "darknessFog"}) set(c, n, true);
				if (bright) { set(c, "nightVision", true); set(c, "gammaMultiplier", 1); }
				nbv$ver = Locks.version;
				nbv$copy = c;
				nbv$from = cfg;
				nbv$at = now;
			} catch (Throwable t) {
				return;
			}
		}
		cir.setReturnValue(nbv$copy);
	}

	private static void set(Object o, String name, Object v) {
		try {
			Field f = o.getClass().getField(name);
			if (f.getType() == boolean.class) f.setBoolean(o, (Boolean) v);
			else if (f.getType() == int.class) f.setInt(o, ((Number) v).intValue());
		} catch (Throwable ignored) {}
	}
}
