package dev.servercontrol.mod.mixin;

import dev.servercontrol.mod.Locks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Lightmap;
import net.minecraft.client.renderer.state.LightmapRenderState;
import net.minecraft.world.effect.MobEffects;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * On a ServerControl server, no fullbright: right before the lightmap is drawn, brightness is capped at the normal
 * maximum ("Bright"), and night vision only lights things up when you really have Night Vision.
 */
@Mixin(Lightmap.class)
public abstract class LightmapMixin {

	@Inject(method = "render", at = @At("HEAD"))
	private void servercontrol$noFullbright(LightmapRenderState state, CallbackInfo ci) {
		if (!Locks.brightLocked()) return;
		if (state.brightness > 1f) { state.brightness = 1f; state.needsUpdate = true; }
		if (state.brightness < 0f) state.brightness = 0f;
		Minecraft mc = Minecraft.getInstance();
		if (state.nightVisionEffectIntensity > 0f && (mc.player == null || !mc.player.hasEffect(MobEffects.NIGHT_VISION))) {
			state.nightVisionEffectIntensity = 0f;
			state.needsUpdate = true;
		}
	}
}
