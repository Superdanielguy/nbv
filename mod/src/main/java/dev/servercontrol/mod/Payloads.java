package dev.servercontrol.mod;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** raw bytes on the plugin's channels: servercontrol:net (server to mod) and servercontrol:reply (mod to server) */
public final class Payloads {
	public record Net(byte[] data) implements CustomPacketPayload {
		public static final Type<Net> TYPE = new Type<>(Identifier.fromNamespaceAndPath("servercontrol", "net"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Net> CODEC = StreamCodec.of((buf, p) -> buf.writeBytes(p.data()), buf -> {
			byte[] b = new byte[buf.readableBytes()];
			buf.readBytes(b);
			return new Net(b);
		});
		@Override public Type<Net> type() { return TYPE; }
	}

	public record Reply(byte[] data) implements CustomPacketPayload {
		public static final Type<Reply> TYPE = new Type<>(Identifier.fromNamespaceAndPath("servercontrol", "reply"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Reply> CODEC = StreamCodec.of((buf, p) -> buf.writeBytes(p.data()), buf -> {
			byte[] b = new byte[buf.readableBytes()];
			buf.readBytes(b);
			return new Reply(b);
		});
		@Override public Type<Reply> type() { return TYPE; }
	}

	private Payloads() {}
}
