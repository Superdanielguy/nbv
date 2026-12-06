package dev.servercontrol.mod.mixin;

import dev.servercontrol.mod.Locks;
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
 * On a ServerControl server, fog can't be removed. Right before the fog values go to the GPU (after every other mod has
 * had its turn), the world fog is put back to at least the vanilla amount: never thinner than the dimension's own fog,
 * and render-distance fog that a mod switched off comes back. Stronger fog (rain, water, a boss) is left alone.
 */
@Mixin(value = FogRenderer.class, priority = 2000)
public abstract class FogRendererMixin {
	@Shadow private static boolean fogEnabled;

	private static Camera servercontrol$camera;
	private static float servercontrol$partial;
	private static int servercontrol$chunks;

	@Inject(method = "setupFog", at = @At("HEAD"))
	private void servercontrol$capture(Camera camera, int chunks, DeltaTracker delta, float darken, ClientLevel level, CallbackInfoReturnable<FogData> cir) {
		servercontrol$camera = camera;
		servercontrol$partial = delta.getGameTimeDeltaPartialTick(false);
		servercontrol$chunks = chunks;
	}

	/** as setupFog hands its result out (after the other mods' changes, so anything that reads it sees the fog) */
	@Inject(method = "setupFog", at = @At("RETURN"))
	private void servercontrol$forceFogOut(Camera camera, int chunks, DeltaTracker delta, float darken, ClientLevel level, CallbackInfoReturnable<FogData> cir) {
		servercontrol$force(cir.getReturnValue());
	}

	/** and once more right before it goes to the GPU */
	@Inject(method = "updateBuffer(Lnet/minecraft/client/renderer/fog/FogData;)V", at = @At("HEAD"))
	private void servercontrol$forceFog(FogData fog, CallbackInfo ci) {
		servercontrol$force(fog);
	}

	private static void servercontrol$force(FogData fog) {
		if (fog == null) return;
		if (!Locks.fogLocked()) return;
		fogEnabled = true;
		Camera cam = servercontrol$camera;
		if (cam == null) return;
		try {
			var probe = cam.attributeProbe();
			float start = (Float) probe.getValue(EnvironmentAttributes.FOG_START_DISTANCE, servercontrol$partial);
			float end = (Float) probe.getValue(EnvironmentAttributes.FOG_END_DISTANCE, servercontrol$partial);
			float sky = (Float) probe.getValue(EnvironmentAttributes.SKY_FOG_END_DISTANCE, servercontrol$partial);
			float cloud = (Float) probe.getValue(EnvironmentAttributes.CLOUD_FOG_END_DISTANCE, servercontrol$partial);
			fog.environmentalStart = Math.min(fog.environmentalStart, start);
			fog.environmentalEnd = Math.min(fog.environmentalEnd, end);
			fog.skyEnd = Math.min(fog.skyEnd, sky);
			fog.cloudEnd = Math.min(fog.cloudEnd, cloud);
		} catch (RuntimeException ignored) {}
		// render-distance fog: only if something switched it off (LOD mods that push it further out keep working)
		if (fog.renderDistanceEnd > 1.0e6f || fog.renderDistanceStart > 1.0e6f) {
			float rd = servercontrol$chunks * 16f;
			fog.renderDistanceEnd = rd;
			fog.renderDistanceStart = rd - Math.max(4f, Math.min(64f, rd / 10f));
		}
	}
}
