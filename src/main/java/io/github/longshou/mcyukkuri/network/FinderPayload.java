package io.github.longshou.mcyukkuri.network;

import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.item.YukkuriCompassItem;
import io.github.longshou.mcyukkuri.world.FinderLogic;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Yukkuri compass screen networking.
 * The client only receives find summaries (kind, direction, distance, count, species), never raw world coordinates.
 */
public final class FinderPayload {
    private FinderPayload() {}

    public record Row(
            String key,
            FinderLogic.LivingForm form,
            boolean hasLeader,
            boolean generated,
            boolean aquatic,
            int count,
            List<String> species,
            String directionKey,
            int roundedDistance,
            boolean near
    ) {}

    public record Open(
            boolean offhand,
            String species,
            String subspecies,
            FinderLogic.LivingForm living,
            String selectedKey,
            List<Row> rows
    ) implements CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(MCYukkuri.id("finder_open"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Open> CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeBoolean(p.offhand());
                    buf.writeUtf(p.species(), 64);
                    buf.writeUtf(p.subspecies(), 64);
                    buf.writeEnum(p.living());
                    buf.writeUtf(p.selectedKey(), 96);
                    buf.writeVarInt(p.rows().size());
                    for (var row : p.rows()) {
                        buf.writeUtf(row.key(), 96);
                        buf.writeEnum(row.form());
                        buf.writeBoolean(row.hasLeader());
                        buf.writeBoolean(row.generated());
                        buf.writeBoolean(row.aquatic());
                        buf.writeVarInt(row.count());
                        buf.writeVarInt(row.species().size());
                        for (String s : row.species()) buf.writeUtf(s, 64);
                        buf.writeUtf(row.directionKey(), 16);
                        buf.writeVarInt(row.roundedDistance());
                        buf.writeBoolean(row.near());
                    }
                },
                buf -> {
                    boolean offhand = buf.readBoolean();
                    String species = buf.readUtf(64);
                    String subspecies = buf.readUtf(64);
                    var living = buf.readEnum(FinderLogic.LivingForm.class);
                    String selectedKey = buf.readUtf(96);
                    int size = Math.min(256, buf.readVarInt());
                    var rows = new ArrayList<Row>(size);
                    for (int i = 0; i < size; i++) {
                        String key = buf.readUtf(96);
                        var form = buf.readEnum(FinderLogic.LivingForm.class);
                        boolean hasLeader = buf.readBoolean();
                        boolean generated = buf.readBoolean();
                        boolean aquatic = buf.readBoolean();
                        int count = buf.readVarInt();
                        int spCount = Math.min(16, buf.readVarInt());
                        var speciesList = new ArrayList<String>(spCount);
                        for (int j = 0; j < spCount; j++) speciesList.add(buf.readUtf(64));
                        String dir = buf.readUtf(16);
                        int dist = buf.readVarInt();
                        boolean near = buf.readBoolean();
                        rows.add(new Row(key, form, hasLeader, generated, aquatic, count, List.copyOf(speciesList), dir, dist, near));
                    }
                    return new Open(offhand, species, subspecies, living, selectedKey, List.copyOf(rows));
                });

        private static Consumer<Open> clientReceiver;

        public static void installClientReceiver(Consumer<Open> receiver) {
            clientReceiver = receiver;
        }

        @Override public Type<Open> type() { return TYPE; }
    }

    public record Select(
            boolean offhand,
            String species,
            String subspecies,
            FinderLogic.LivingForm living,
            String targetKey,
            boolean close
    ) implements CustomPacketPayload {
        public static final Type<Select> TYPE = new Type<>(MCYukkuri.id("finder_select"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Select> CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeBoolean(p.offhand());
                    buf.writeUtf(p.species(), 64);
                    buf.writeUtf(p.subspecies(), 64);
                    buf.writeEnum(p.living());
                    buf.writeUtf(p.targetKey(), 96);
                    buf.writeBoolean(p.close());
                },
                buf -> new Select(
                        buf.readBoolean(),
                        buf.readUtf(64),
                        buf.readUtf(64),
                        buf.readEnum(FinderLogic.LivingForm.class),
                        buf.readUtf(96),
                        buf.readBoolean()));

        @Override public Type<Select> type() { return TYPE; }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToClient(Open.TYPE, Open.CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (Open.clientReceiver != null) Open.clientReceiver.accept(payload);
                }));
        registrar.playToServer(Select.TYPE, Select.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                YukkuriCompassItem.applySelection(
                        player,
                        payload.offhand() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND,
                        payload.species(), payload.subspecies(), payload.living(),
                        payload.targetKey(), payload.close());
            }
        }));
    }
}
