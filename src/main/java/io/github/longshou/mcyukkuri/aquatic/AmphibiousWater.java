package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.motor.WaterEntry;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.phys.Vec3;

/**
 * Calm shore-and-water intents for amphibious bodies (shell Marisa): entering calm shallow water to live, eat or sleep on the bed,
 * coming ashore to bask in mild daylight, and walking ashore to meet a perceived peer. Shares {@link WaterHome} and {@link AquaticLife}
 * with hat-boat aquatic bodies; no hat or swimming struggle is involved.
 */
final class AmphibiousWater {
    private static final int ENTER_DEADLINE = 1200, SHORE_DEADLINE = 1200, MAX_BED_DEPTH = 3;

    private AmphibiousWater() {}

    /** Walks down through calm water (up to {@value #MAX_BED_DEPTH} blocks) to find a sturdy floor cell this body can stand on. */
    static BlockPos bedCell(YukkuriEntity body, BlockPos surfaceWater) {
        var level = body.level();
        for (int dy = 0; dy < MAX_BED_DEPTH; dy++) {
            BlockPos probe = surfaceWater.below(dy);
            if (!level.hasChunkAt(probe) || !level.getFluidState(probe).is(FluidTags.WATER)) return null;
            if (body.life().foothold(probe)) return probe.immutable();
        }
        return null;
    }

    static Intent enter(YukkuriEntity body, BlockPos bed) {
        return new Enter(body, bed);
    }

    static Intent sun(YukkuriEntity body, Vec3 bankStand, int baskTicks) {
        return new Sun(body, bankStand, baskTicks);
    }

    static Intent meet(YukkuriEntity body, YukkuriEntity peer, Vec3 bankStand, Consumer<UUID> onMet) {
        return new Meet(body, peer, bankStand, onMet);
    }

    private static final class Enter implements Intent {
        private final YukkuriEntity body;
        private final BlockPos bed;
        private final long started;
        private boolean settled;

        Enter(YukkuriEntity body, BlockPos bed) {
            this.body = body;
            this.bed = bed;
            this.started = body.level().getGameTime();
        }

        @Override public String id() { return "return_water"; }
        @Override public long deadline() { return started + ENTER_DEADLINE; }
        @Override public boolean satisfied() {
            return settled || body.isInWaterOrBubble() && body.onGround()
                    && body.distanceToSqr(Vec3.atBottomCenterOf(bed)) <= 2.25;
        }
        @Override public boolean ownsBodyInWater() { return true; }
        @Override public List<Method> methods() { return List.of(Plan.of("walk_into_water", this::derive)); }

        private List<Supplier<Step>> derive() {
            var target = Vec3.atBottomCenterOf(bed);
            if (!body.isInWaterOrBubble() || body.distanceToSqr(target) > 2.25) {
                if (!body.isInWaterOrBubble() && !WaterEntry.check(body, target).ok()) return null;
                return List.of(() -> new Step.Do(new Walk(target)));
            }
            if (!body.onGround()) {
                return List.of(() -> new Step.Wait(() -> body.onGround() || !body.isInWaterOrBubble(), 60, "settle_bed"));
            }
            settled = true;
            return List.of();
        }

        @Override public void ended(IntentRunner.Result result) {
            if (result == IntentRunner.Result.DONE) {
                body.speak("shell_underwater");
                GameplayLog.event(body, "aquatic", "shell_water enter done at={}", GameplayLog.at(body.position()));
            } else {
                GameplayLog.event(body, "aquatic", "shell_water enter end result={} bed={}", result, bed.toShortString());
            }
        }
    }

    private static final class Sun implements Intent {
        private final YukkuriEntity body;
        private final Vec3 bankStand;
        private final int baskTicks;
        private final long started;
        private boolean done;

        Sun(YukkuriEntity body, Vec3 bankStand, int baskTicks) {
            this.body = body;
            this.bankStand = bankStand;
            this.baskTicks = baskTicks;
            this.started = body.level().getGameTime();
        }

        @Override public String id() { return "sun_ashore"; }
        @Override public Commitment commitment() { return Commitment.SOFT; }
        @Override public long deadline() { return started + SHORE_DEADLINE; }
        @Override public boolean satisfied() { return done; }
        @Override public boolean ownsBodyInWater() { return true; }
        @Override public List<Method> methods() { return List.of(Plan.of("bask_on_bank", this::derive)); }

        private List<Supplier<Step>> derive() {
            if (body.isInWaterOrBubble() || !SurfaceApproach.arrived(body, bankStand)) {
                return List.of(() -> new Step.Do(new Walk(bankStand)));
            }
            GameplayLog.event(body, "aquatic", "shell_water sun_ashore basking at={} ticks={}", GameplayLog.at(body.position()), baskTicks);
            long end = body.level().getGameTime() + baskTicks;
            return List.of(() -> new Step.Wait(() -> {
                if (body.level().getGameTime() >= end) {
                    done = true;
                    return true;
                }
                return false;
            }, baskTicks + 20, "bask"));
        }

        @Override public void ended(IntentRunner.Result result) {
            GameplayLog.event(body, "aquatic", "shell_water sun_ashore end result={} at={}", result, GameplayLog.at(body.position()));
        }
    }

    private static final class Meet implements Intent {
        private final YukkuriEntity body;
        private final YukkuriEntity peer;
        private final Vec3 bankStand;
        private final Consumer<UUID> onMet;
        private final long started;
        private boolean done;

        Meet(YukkuriEntity body, YukkuriEntity peer, Vec3 bankStand, Consumer<UUID> onMet) {
            this.body = body;
            this.peer = peer;
            this.bankStand = bankStand;
            this.onMet = onMet;
            this.started = body.level().getGameTime();
        }

        @Override public String id() { return "meet_ashore"; }
        @Override public Commitment commitment() { return Commitment.SOFT; }
        @Override public long deadline() { return started + SHORE_DEADLINE; }
        @Override public boolean valid() { return peer.isAlive() && !peer.isInWaterOrBubble(); }
        @Override public boolean satisfied() { return done; }
        @Override public boolean ownsBodyInWater() { return true; }
        @Override public List<Method> methods() { return List.of(Plan.of("meet_peer_ashore", this::derive)); }

        private List<Supplier<Step>> derive() {
            if (!peer.isAlive() || peer.isInWaterOrBubble()) return null;
            if (body.isInWaterOrBubble() || !SurfaceApproach.arrived(body, bankStand)) {
                return List.of(() -> new Step.Do(new Walk(bankStand)));
            }
            onMet.accept(peer.getUUID());
            GameplayLog.event(body, "aquatic", "shell_water meet_ashore arrived peer={} at={}", peer.getUUID(), GameplayLog.at(body.position()));
            return List.of(() -> new Step.Do(new Face(SurfaceApproach.yaw(body.position(), peer.position()))), () -> {
                long end = body.level().getGameTime() + 60;
                return new Step.Wait(() -> {
                    if (body.level().getGameTime() >= end) {
                        done = true;
                        return true;
                    }
                    return false;
                }, 80, "greet_wait");
            });
        }

        @Override public void ended(IntentRunner.Result result) {
            GameplayLog.event(body, "aquatic", "shell_water meet_ashore end result={} peer={}", result, peer.getUUID());
        }
    }
}
