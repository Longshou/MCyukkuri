package io.github.longshou.mcyukkuri.network;

import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.headwear.ShellItems;
import io.github.longshou.mcyukkuri.interaction.HandHold;
import io.github.longshou.mcyukkuri.interaction.InteractionDispatch;
import io.github.longshou.mcyukkuri.pose.HandTouch;
import io.github.longshou.mcyukkuri.social.GreetingReflex;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** The player's own hand on a body: what a mouse button asks of the held one, and what goes on until the player ends it. */
public final class HandPayload {
    private HandPayload() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(Act.TYPE, Act.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) HandHold.act(player, payload.entityId(), payload.act());
        }));
        registrar.playToServer(Shout.TYPE, Shout.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) GreetingReflex.answerTargetedShout(player, payload.entityId());
        }));
        registrar.playToServer(StrikeShell.TYPE, StrikeShell.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) ShellItems.strike(player, payload.entityId());
        }));
        registrar.playToServer(TakeStew.TYPE, TakeStew.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player
                    && player.level().getEntity(payload.entityId()) instanceof io.github.longshou.mcyukkuri.entity.YukkuriEntity target)
                InteractionDispatch.takeStew(player, target, payload.hand(), true);
        }));
        registrar.playToClient(Lasting.TYPE, Lasting.CODEC, (payload, context) -> context.enqueueWork(() -> Lasting.receiver.accept(payload)));
        registrar.playToClient(Read.TYPE, Read.CODEC, (payload, context) -> context.enqueueWork(() -> Read.receiver.accept(payload)));
        registrar.playToClient(Pointing.TYPE, Pointing.CODEC, (payload, context) -> context.enqueueWork(() -> Pointing.receiver.accept(payload)));
        registrar.playToClient(Touching.TYPE, Touching.CODEC, (payload, context) -> context.enqueueWork(() -> Touching.receiver.accept(payload)));
    }

    /** A right-click aimed at a kotatsu Marisa's stew pot (empty main hand or bowl). */
    public record TakeStew(int entityId, InteractionHand hand) implements CustomPacketPayload {
        private static final Type<TakeStew> TYPE = new Type<>(MCYukkuri.id("take_stew"));
        private static final StreamCodec<RegistryFriendlyByteBuf, TakeStew> CODEC = StreamCodec.of(
                (buf, payload) -> { buf.writeVarInt(payload.entityId()); buf.writeEnum(payload.hand()); },
                buf -> new TakeStew(buf.readVarInt(), buf.readEnum(InteractionHand.class)));

        @Override public Type<TakeStew> type() { return TYPE; }
    }

    /** A left-click blow aimed at a dropped {@code marisa_shell} item, routed off vanilla's invalid-entity attack path. */
    public record StrikeShell(int entityId) implements CustomPacketPayload {
        private static final Type<StrikeShell> TYPE = new Type<>(MCYukkuri.id("strike_shell"));
        private static final StreamCodec<RegistryFriendlyByteBuf, StrikeShell> CODEC = StreamCodec.of(
                (buf, payload) -> buf.writeVarInt(payload.entityId()),
                buf -> new StrikeShell(buf.readVarInt()));

        @Override public Type<StrikeShell> type() { return TYPE; }
    }

    /** A greeting shouted aloud with both hands empty at a body in sight out of arm's reach, up to voice range. */
    public record Shout(int entityId) implements CustomPacketPayload {
        private static final Type<Shout> TYPE = new Type<>(MCYukkuri.id("hand_shout"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Shout> CODEC = StreamCodec.of(
                (buf, payload) -> buf.writeVarInt(payload.entityId()),
                buf -> new Shout(buf.readVarInt()));

        @Override public Type<Shout> type() { return TYPE; }
    }

    public record Act(int entityId, HandHold.Act act) implements CustomPacketPayload {
        private static final Type<Act> TYPE = new Type<>(MCYukkuri.id("hand_act"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Act> CODEC = StreamCodec.of(
                (buf, payload) -> { buf.writeVarInt(payload.entityId()); buf.writeEnum(payload.act()); },
                buf -> new Act(buf.readVarInt(), buf.readEnum(HandHold.Act.class)));

        @Override public Type<Act> type() { return TYPE; }
    }

    /** What this player has going on with this body from now on; {@link HandHold.Lasting#NONE} when it is over. */
    public record Lasting(int entityId, HandHold.Lasting state) implements CustomPacketPayload {
        private static final Type<Lasting> TYPE = new Type<>(MCYukkuri.id("hand_lasting"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Lasting> CODEC = StreamCodec.of(
                (buf, payload) -> { buf.writeVarInt(payload.entityId()); buf.writeEnum(payload.state()); },
                buf -> new Lasting(buf.readVarInt(), buf.readEnum(HandHold.Lasting.class)));
        private static Consumer<Lasting> receiver;

        public static void installClientReceiver(Consumer<Lasting> consumer) { receiver = consumer; }

        @Override public Type<Lasting> type() { return TYPE; }
    }

    /** The place this pet has read from its owner's finger and goes or keeps to, empty when there is none. */
    public record Read(int petId, Optional<Vec3> place) implements CustomPacketPayload {
        private static final Type<Read> TYPE = new Type<>(MCYukkuri.id("hand_read"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Read> CODEC = StreamCodec.of(
                (buf, payload) -> { buf.writeVarInt(payload.petId()); buf.writeOptional(payload.place(), (out, at) -> out.writeVec3(at)); },
                buf -> new Read(buf.readVarInt(), buf.readOptional(in -> in.readVec3())));
        private static Consumer<Read> receiver;

        public static void installClientReceiver(Consumer<Read> consumer) { receiver = consumer; }

        @Override public Type<Read> type() { return TYPE; }
    }

    /** This player's hand goes to this body now ({@code held}: with what), and how the body takes it (-1 shrinks from it .. 1 pushes into it). */
    public record Touching(int playerId, int bodyId, HandTouch.Kind kind, float welcome, ItemStack held) implements CustomPacketPayload {
        private static final Type<Touching> TYPE = new Type<>(MCYukkuri.id("hand_touching"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Touching> CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeVarInt(payload.playerId());
                    buf.writeVarInt(payload.bodyId());
                    buf.writeEnum(payload.kind());
                    buf.writeFloat(payload.welcome());
                    ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, payload.held());
                },
                buf -> new Touching(buf.readVarInt(), buf.readVarInt(), buf.readEnum(HandTouch.Kind.class), buf.readFloat(), ItemStack.OPTIONAL_STREAM_CODEC.decode(buf)));
        private static Consumer<Touching> receiver;

        public static void installClientReceiver(Consumer<Touching> consumer) { receiver = consumer; }

        @Override public Type<Touching> type() { return TYPE; }
    }

    /** What this player's free arm does from now on for this pet (sent to trackers and self for arm posing). */
    public record Pointing(int playerId, int petId, HandHold.Gesture gesture) implements CustomPacketPayload {
        private static final Type<Pointing> TYPE = new Type<>(MCYukkuri.id("hand_pointing"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Pointing> CODEC = StreamCodec.of(
                (buf, payload) -> { buf.writeVarInt(payload.playerId()); buf.writeVarInt(payload.petId()); buf.writeEnum(payload.gesture()); },
                buf -> new Pointing(buf.readVarInt(), buf.readVarInt(), buf.readEnum(HandHold.Gesture.class)));
        private static Consumer<Pointing> receiver;

        public static void installClientReceiver(Consumer<Pointing> consumer) { receiver = consumer; }

        @Override public Type<Pointing> type() { return TYPE; }
    }
}
