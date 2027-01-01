package io.github.longshou.mcyukkuri.network;

import io.github.longshou.mcyukkuri.MCYukkuri;
import java.util.Objects;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Server-to-client mirror update for a persistent ground death stain owned by {@code body/DeathStains}. */
public record DeathStainPayload(int id, boolean remove, double x, double y, double z,
                                String model, String category, float radius, int wipeStage)
        implements CustomPacketPayload {
    public static final Type<DeathStainPayload> TYPE = new Type<>(MCYukkuri.id("death_stain_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, DeathStainPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeVarInt(p.id());
                buf.writeBoolean(p.remove());
                if (!p.remove()) {
                    buf.writeDouble(p.x()); buf.writeDouble(p.y()); buf.writeDouble(p.z());
                    buf.writeUtf(p.model(), 64);
                    buf.writeUtf(p.category(), 32);
                    buf.writeFloat(p.radius());
                    buf.writeVarInt(p.wipeStage());
                }
            },
            buf -> {
                int id = buf.readVarInt();
                boolean remove = buf.readBoolean();
                return remove ? new DeathStainPayload(id, true, 0, 0, 0, "", "", 0f, 3)
                        : new DeathStainPayload(id, false, buf.readDouble(), buf.readDouble(), buf.readDouble(),
                                buf.readUtf(64), buf.readUtf(32), buf.readFloat(), buf.readVarInt());
            });

    private static volatile Consumer<DeathStainPayload> clientReceiver = p -> {
        throw new IllegalStateException("Death stain client receiver not installed");
    };

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TYPE, STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> clientReceiver.accept(payload)));
    }

    public static void installClientReceiver(Consumer<DeathStainPayload> receiver) {
        clientReceiver = Objects.requireNonNull(receiver);
    }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
