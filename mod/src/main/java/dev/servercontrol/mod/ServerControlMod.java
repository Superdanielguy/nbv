package dev.servercontrol.mod;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

public final class ServerControlMod implements ClientModInitializer {
	public static final String ID = "servercontrol";

	@Override
	public void onInitializeClient() {
		Locks.init();
		ModUpdater.start();
		PayloadTypeRegistry.clientboundPlay().register(Payloads.Net.TYPE, Payloads.Net.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(Payloads.Reply.TYPE, Payloads.Reply.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(Payloads.Net.TYPE, (payload, ctx) -> ctx.client().execute(() -> handle(payload.data())));
	}

	static void handle(byte[] data) {
		try {
			ByteBuffer b = ByteBuffer.wrap(data);
			switch (b.get()) {
				case 1 -> Locks.set(b.get());
				case 2 -> {
					int want = b.getInt(), size = b.getInt();
					int n = b.getShort() & 0xFFFF;
					byte[] s = new byte[n];
					b.get(s);
					ModUpdater.serverWants(want, size, new String(s, StandardCharsets.UTF_8));
				}
				case 3 -> {
					int bn = b.getInt(), idx = b.getInt(), parts = b.getInt(), total = b.getInt(), len = b.getInt();
					ModUpdater.serverPart(bn, idx, parts, total, b.array(), b.position(), len);
				}
				default -> {}
			}
		} catch (RuntimeException ignored) {}
	}
}
