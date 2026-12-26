package io.github.longshou.mcyukkuri.network;

import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.status.PlaytestMarkService;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Playtest mark ("记一笔") messages: the client freezes the server ring at key press ({@link Freeze}), receives the
 * allocated mark directory id and sequence number ({@link Ack}), then sends the player's optional one-line note ({@link Save}).
 */
public final class PlaytestMarkPayload {
    private static final int ID_MAX = 64;
    private static final int TEXT_MAX = 240;

    private PlaytestMarkPayload() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(Freeze.TYPE, Freeze.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player)
                PlaytestMarkService.freeze(player, payload.requestId(), payload.lookedAtId());
        }));
        registrar.playToServer(Save.TYPE, Save.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player)
                PlaytestMarkService.save(player, payload.markId(), payload.sentence());
        }));
        registrar.playToClient(Ack.TYPE, Ack.CODEC,
                (payload, context) -> context.enqueueWork(() -> { if (Ack.receiver != null) Ack.receiver.accept(payload); }));
    }

    public record Freeze(int requestId, int lookedAtId) implements CustomPacketPayload {
        public static final Type<Freeze> TYPE = new Type<>(MCYukkuri.id("mark_freeze"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Freeze> CODEC = StreamCodec.of(
                (buf, p) -> { buf.writeVarInt(p.requestId()); buf.writeVarInt(p.lookedAtId()); },
                buf -> new Freeze(buf.readVarInt(), buf.readVarInt()));

        @Override public Type<Freeze> type() { return TYPE; }
    }

    public record Save(String markId, String sentence) implements CustomPacketPayload {
        public static final Type<Save> TYPE = new Type<>(MCYukkuri.id("mark_save"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Save> CODEC = StreamCodec.of(
                (buf, p) -> { buf.writeUtf(p.markId(), ID_MAX); buf.writeUtf(p.sentence(), TEXT_MAX); },
                buf -> new Save(buf.readUtf(ID_MAX), buf.readUtf(TEXT_MAX)));

        @Override public Type<Save> type() { return TYPE; }
    }

    public record Ack(int requestId, String markId, int number) implements CustomPacketPayload {
        public static final Type<Ack> TYPE = new Type<>(MCYukkuri.id("mark_ack"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Ack> CODEC = StreamCodec.of(
                (buf, p) -> { buf.writeVarInt(p.requestId()); buf.writeUtf(p.markId(), ID_MAX); buf.writeVarInt(p.number()); },
                buf -> new Ack(buf.readVarInt(), buf.readUtf(ID_MAX), buf.readVarInt()));
        private static Consumer<Ack> receiver;

        public static void installClientReceiver(Consumer<Ack> consumer) { receiver = consumer; }

        @Override public Type<Ack> type() { return TYPE; }
    }
}
