package io.github.longshou.mcyukkuri.network;

import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.interaction.CareWheel;
import io.github.longshou.mcyukkuri.interaction.WheelService;
import io.github.longshou.mcyukkuri.interaction.WheelSnapshot;
import java.util.ArrayList;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * The care wheel's four messages: the client asks for the wheel of an individual ({@link Open}), the server answers with what applies
 * ({@link Sync}), the client sends the chosen action ({@link Act}, rechecked by the server like any click), or notifies the server
 * when the wheel closes without an action ({@link Close}) so a waiting yukkuri is released at once.
 */
public final class WheelPayload {
    private static final int KEY = 32, WORD = 64;

    private WheelPayload() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(Open.TYPE, Open.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) WheelService.open(player, payload.entityId());
        }));
        registrar.playToServer(Close.TYPE, Close.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) WheelService.close(player, payload.entityId());
        }));
        registrar.playToServer(Act.TYPE, Act.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) WheelService.act(player, payload.entityId(), payload.key());
        }));
        registrar.playToClient(Sync.TYPE, Sync.CODEC, (payload, context) -> context.enqueueWork(() -> Sync.receiver.accept(payload)));
    }

    public record Open(int entityId) implements CustomPacketPayload {
        private static final Type<Open> TYPE = new Type<>(MCYukkuri.id("wheel_open"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Open> CODEC = StreamCodec.of(
                (buf, payload) -> buf.writeVarInt(payload.entityId()), buf -> new Open(buf.readVarInt()));

        @Override public Type<Open> type() { return TYPE; }
    }

    public record Close(int entityId) implements CustomPacketPayload {
        private static final Type<Close> TYPE = new Type<>(MCYukkuri.id("wheel_close"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Close> CODEC = StreamCodec.of(
                (buf, payload) -> buf.writeVarInt(payload.entityId()), buf -> new Close(buf.readVarInt()));

        @Override public Type<Close> type() { return TYPE; }
    }

    public record Act(int entityId, String key) implements CustomPacketPayload {
        private static final Type<Act> TYPE = new Type<>(MCYukkuri.id("wheel_act"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Act> CODEC = StreamCodec.of(
                (buf, payload) -> { buf.writeVarInt(payload.entityId()); buf.writeUtf(payload.key(), KEY); },
                buf -> new Act(buf.readVarInt(), buf.readUtf(KEY)));

        @Override public Type<Act> type() { return TYPE; }
    }

    public record Sync(int entityId, WheelSnapshot snapshot) implements CustomPacketPayload {
        private static final Type<Sync> TYPE = new Type<>(MCYukkuri.id("wheel_sync"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Sync> CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeVarInt(payload.entityId());
                    buf.writeEnum(payload.snapshot().mode());
                    buf.writeVarInt(payload.snapshot().entries().size());
                    for (var entry : payload.snapshot().entries()) {
                        buf.writeUtf(entry.key(), KEY);
                        buf.writeUtf(entry.reason(), KEY);
                        buf.writeUtf(entry.label(), KEY);
                        buf.writeBoolean(entry.running());
                        buf.writeBoolean(entry.unlearned());
                    }
                    var about = payload.snapshot().about();
                    buf.writeUtf(about.whose(), WORD);
                    buf.writeVarInt(about.state().size());
                    for (var word : about.state()) buf.writeUtf(word, WORD);
                },
                buf -> {
                    int entity = buf.readVarInt();
                    var mode = buf.readEnum(CareWheel.Mode.class);
                    var entries = new ArrayList<WheelSnapshot.Entry>();
                    for (int count = buf.readVarInt(); count > 0; count--)
                        entries.add(new WheelSnapshot.Entry(buf.readUtf(KEY), buf.readUtf(KEY), buf.readUtf(KEY), buf.readBoolean(), buf.readBoolean()));
                    String whose = buf.readUtf(WORD);
                    var state = new ArrayList<String>();
                    for (int count = buf.readVarInt(); count > 0; count--) state.add(buf.readUtf(WORD));
                    return new Sync(entity, new WheelSnapshot(mode, entries, new WheelSnapshot.About(whose, state)));
                });
        private static Consumer<Sync> receiver;

        public static void installClientReceiver(Consumer<Sync> consumer) { receiver = consumer; }

        @Override public Type<Sync> type() { return TYPE; }
    }
}
