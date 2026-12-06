package dev.servercontrol;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/**
 * Talking to the mod. Server to mod on "servercontrol:net", mod to server on "servercontrol:reply"; each message is
 * an id byte then its data.
 *   1 locks (byte: bit 1 fog lock, bit 2 no fullbright)
 *   2 the mod build the server wants (int build, int size, utf source version)
 *   3 a part of that mod jar (int build, int index, int parts, int total, int length, bytes)
 *   mod to server: 7 update status (int status, int their build)
 */
public final class Net {
    public static final String OUT = "servercontrol:net", IN = "servercontrol:reply";

    interface Body { void write(DataOutputStream o) throws IOException; }

    static byte[] bytes(int id, Body body) {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(b);
            o.writeByte(id);
            body.write(o);
            return b.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static void send(Player p, byte[] data) {
        p.sendPluginMessage(ServerControl.get(), OUT, data);
    }

    static void register(ServerControl pl) {
        Bukkit.getMessenger().registerOutgoingPluginChannel(pl, OUT);
        Bukkit.getMessenger().registerIncomingPluginChannel(pl, IN, (channel, p, data) -> {
            try (DataInputStream in = new DataInputStream(new java.io.ByteArrayInputStream(data))) {
                int id = in.readByte();
                if (id == 7) {
                    int status = in.readInt(), theirs = in.readInt();
                    ModSync.reply(p, status, theirs);
                }
            } catch (IOException ignored) {}
        });
    }

    public static void locks(Player p, boolean fog, boolean bright) {
        send(p, bytes(1, o -> o.writeByte((fog ? 1 : 0) | (bright ? 2 : 0))));
    }
}
