package dev.nbv.mod.mixin;

import dev.nbv.mod.Locks;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.world.attribute.EnvironmentAttributes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * On a NBV server, fog can't be removed. Right before the fog values go to the GPU (after every other mod has
 * had its turn), the world fog is put back to at least the vanilla amount: never thinner than the dimension's own fog,
 * and render-distance fog that a mod switched off comes back. Stronger fog (rain, water, a boss) is left alone.
 */
@Mixin(value = FogRenderer.class, priority = 2000)
public abstract class FogRendererMixin {
	@Shadow private static boolean fogEnabled;

	private static Camera nbv$camera;
	private static float nbv$partial;
	private static int nbv$chunks;

	@Inject(method = "setupFog", at = @At("HEAD"))
	private void nbv$capture(Camera camera, int chunks, DeltaTracker delta, float darken, ClientLevel level, CallbackInfoReturnable<FogData> cir) {
		nbv$camera = camera;
		nbv$partial = delta.getGameTimeDeltaPartialTick(false);
		nbv$chunks = chunks;
	}

	/** as setupFog hands its result out (after the other mods' changes, so anything that reads it sees the fog) */
	@Inject(method = "setupFog", at = @At("RETURN"))
	private void nbv$forceFogOut(Camera camera, int chunks, DeltaTracker delta, float darken, ClientLevel level, CallbackInfoReturnable<FogData> cir) {
		nbv$force(cir.getReturnValue());
	}

	/** and once more right before it goes to the GPU */
	@Inject(method = "updateBuffer(Lnet/minecraft/client/renderer/fog/FogData;)V", at = @At("HEAD"))
	private void nbv$forceFog(FogData fog, CallbackInfo ci) {
		nbv$force(fog);
	}

	private static void nbv$force(FogData fog) {
		if (fog == null) return;
		if (!Locks.fogLocked()) return;
		fogEnabled = true;
		Camera cam = nbv$camera;
		if (cam == null) return;
		try {
			var probe = cam.attributeProbe();
			float start = (Float) probe.getValue(EnvironmentAttributes.FOG_START_DISTANCE, nbv$partial);
			float end = (Float) probe.getValue(EnvironmentAttributes.FOG_END_DISTANCE, nbv$partial);
			float sky = (Float) probe.getValue(EnvironmentAttributes.SKY_FOG_END_DISTANCE, nbv$partial);
			float cloud = (Float) probe.getValue(EnvironmentAttributes.CLOUD_FOG_END_DISTANCE, nbv$partial);
			fog.environmentalStart = Math.min(fog.environmentalStart, start);
			fog.environmentalEnd = Math.min(fog.environmentalEnd, end);
			fog.skyEnd = Math.min(fog.skyEnd, sky);
			fog.cloudEnd = Math.min(fog.cloudEnd, cloud);
		} catch (RuntimeException ignored) {}
		// render-distance fog: only if something switched it off (LOD mods that push it further out keep working)
		if (fog.renderDistanceEnd > 1.0e6f || fog.renderDistanceStart > 1.0e6f) {
			float rd = nbv$chunks * 16f;
			fog.renderDistanceEnd = rd;
			fog.renderDistanceStart = rd - Math.max(4f, Math.min(64f, rd / 10f));
		}
	}
}
