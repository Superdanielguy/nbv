package dev.nbv.mod.mixin;

import dev.nbv.mod.Locks;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Sodium Extra's fog controls act as vanilla while on a NBV server (skipped if Sodium Extra isn't installed) */
@Pseudo
@Mixin(targets = "me.flashyreese.mods.sodiumextra.client.fog.FogDistanceHelper", remap = false)
public abstract class SodiumExtraFogMixin {
	@Inject(method = "getAtmosphericSettings", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
	@SuppressWarnings({"rawtypes", "unchecked"})
	private static void nbv$vanillaAtmosphericFog(ClientLevel level, CallbackInfoReturnable cir) {
		if (!Locks.fogLocked()) return;
		Object v = Locks.vanillaSodiumFog();
		if (v != null) cir.setReturnValue(v);
	}

	@Inject(method = "shouldModifyProtectedGameplayFog", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
	private static void nbv$vanillaGameplayFog(CallbackInfoReturnable<Boolean> cir) {
		if (Locks.fogLocked()) cir.setReturnValue(false);
	}
}
