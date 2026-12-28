package io.github.longshou.mcyukkuri.network;

import io.github.longshou.mcyukkuri.MCYukkuri;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import java.util.Objects;
import java.util.function.Consumer;

/** Server-to-client mirror update for a ground urine puddle owned by {@code life/UrinePuddles}. */
public record PuddlePayload(int id, boolean remove, double x, double y, double z,
                            float size, float yaw, float lifeLeft, float drainRate)
        implements CustomPacketPayload {
    public static final Type<PuddlePayload> TYPE = new Type<>(MCYukkuri.id("puddle_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PuddlePayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeVarInt(p.id());
                buf.writeBoolean(p.remove());
                if (!p.remove()) {
                    buf.writeDouble(p.x()); buf.writeDouble(p.y()); buf.writeDouble(p.z());
                    buf.writeFloat(p.size()); buf.writeFloat(p.yaw());
                    buf.writeFloat(p.lifeLeft()); buf.writeFloat(p.drainRate());
                }
            },
            buf -> {
                int id = buf.readVarInt();
                boolean remove = buf.readBoolean();
                return remove ? new PuddlePayload(id, true, 0, 0, 0, 0, 0, 0, 0)
                        : new PuddlePayload(id, false, buf.readDouble(), buf.readDouble(), buf.readDouble(),
                                buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat());
            });

    private static volatile Consumer<PuddlePayload> clientReceiver = p -> {
        throw new IllegalStateException("Puddle client receiver not installed");
    };

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TYPE, STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> clientReceiver.accept(payload)));
    }

    public static void installClientReceiver(Consumer<PuddlePayload> receiver) {
        clientReceiver = Objects.requireNonNull(receiver);
    }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
