package io.github.longshou.mcyukkuri.status;

import io.github.longshou.mcyukkuri.entity.component.SyncSlot;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.entity.SpeciesProfile.Ecology;
import io.github.longshou.mcyukkuri.house.HouseholdEcology;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.social.CharacterWords;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.server.level.ServerLevel;
import org.joml.Vector3f;

/**
 * The per-individual end of the status hub. It owns what no other component owned (lasting surface marks, the
 * perception/reaction arbiter), samples the register on a slow clock to announce changes, and keeps the synced
 * appearance data current. The numbers themselves stay in the components the register reads from.
 */
public final class StatusLife {
    public static final SyncSlot<String> IDENTITY = new SyncSlot<>(EntityDataSerializers.STRING, () -> "");
    public static final SyncSlot<String> OUTLOOK = new SyncSlot<>(EntityDataSerializers.STRING, () -> "");
    public static final SyncSlot<CompoundTag> MOOD = new SyncSlot<>(EntityDataSerializers.COMPOUND_TAG, CompoundTag::new);
    private static final Vector3f ORANGE = new Vector3f(1f, .55f, .1f);
    /** Ordinary jumps stay below this height. */
    private static final double AIRBORNE_HEIGHT = 1.75;
    private static final int AIRBORNE_TICKS = 4;
    private static final int AIRBORNE_COOLDOWN = 600;
    private final YukkuriEntity entity;
    private final Marks marks;
    private final Reactions reactions;
    private final Sneeze sneeze;
    private final Map<StatusKey, String> sampled = new EnumMap<>(StatusKey.class);
    private int glow;
    private double groundY, lastY;
    private int airborneTicks;
    private long nextAirborneSpeech;
    private boolean wasInert = true;
    private boolean rescanKin = true;
    private boolean airborneKnown, airborneRose, airborneSpoken;

    public StatusLife(YukkuriEntity entity) {
        this.entity = entity; marks = new Marks(entity); reactions = new Reactions(entity); sneeze = new Sneeze(entity);
    }

    public Marks marks() { return marks; }
    public Reactions reactions() { return reactions; }
    public void died() { reactions.died(); }
    public Sneeze sneeze() { return sneeze; }
    public Identity identity() { return YukkuriStatus.identity(entity); }

    /** Before vanilla goal selection. Passenger and free observers use the same cadence. */
    public void observeKin() {
        if (entity.inert() || !Senses.awake(entity)) {
            rescanKin = true;
            return;
        }
        if (PerceptionScan.due(entity.tickCount, entity.getId(), rescanKin)) {
            rescanKin = false;
            entity.component(YukkuriComponents.VIGILANCE).observeClip();
            entity.person().look();
            entity.family().headcount().look();
        }
    }

    /** Server side, once per entity tick (after the components have ticked). */
    public void tick() {
        if (entity.level().isClientSide || !entity.isAlive()) return;
        boolean firstIdentity = entity.identityTranslationKey().isEmpty();
        if (firstIdentity || entity.tickCount % 20 == 1) {
            var identity = identity();
            entity.syncComponentData(IDENTITY, identity.translationKey());
            entity.syncComponentData(OUTLOOK, SocialDisposition.outlook(entity).id());
            var mood = new CompoundTag();
            mood.putFloat("unease", entity.mind().unease());
            mood.putFloat("sweetness", entity.mind().sweetness());
            mood.put("skills", entity.skills().readout());
            var keeper = entity.pet().owner();
            if (keeper != null) mood.putUUID("keeper", keeper);
            if (identity != Identity.STOCK) {
                mood.putInt("needs", entity.life().needWarnings(0).mask());
                var words = CharacterWords.select(entity.life().personality().temperament());
                mood.putIntArray("character", words.stream().mapToInt(CharacterWords::ordinal).toArray());
            }
            var level = (ServerLevel) entity.level();
            var fear = new CompoundTag();
            var relations = YukkuriWorldData.get(level).relationsFrom(entity.getUUID());
            relations.forEach((actor, relation) -> {
                if (relation.fear() > 0) fear.putInt(actor.toString(), relation.fear());
            });
            mood.put("fear", fear);
            var strongest = new ListTag();
            relations.entrySet().stream().filter(edge -> edge.getValue().fear() > 0)
                    .sorted(Comparator.comparingInt(edge -> -edge.getValue().fear())).limit(2).forEach(edge -> {
                        var entry = new CompoundTag();
                        var actor = edge.getKey();
                        entry.putUUID("actor", actor);
                        var source = level.getEntity(actor);
                        if (source != null) entry.putInt("entity", source.getId());
                        strongest.add(entry);
                    });
            mood.put("strongest", strongest);
            entity.syncComponentData(MOOD, mood);
            if (firstIdentity && TraceRecorder.recorded(entity)) StatusEvents.note(entity, "identity observed kind=" + identity.id());
        }
        entity.mind().ensureGivenName();
        if (glow > 0) glowTick();
        if (entity.inert()) { wasInert = rescanKin = true; return; }
        int t = entity.tickCount;
        boolean justActive = wasInert;
        wasInert = false;
        if (PerceptionScan.due(t, entity.getId(), justActive)) reactions.threat().scan();
        if (t % 5 == 0) reactions.scanWeatherAndNeeds();
        if (t % 40 == 17 && entity.level() instanceof ServerLevel level) {
            double dust = HouseholdEcology.dustIntensity(level, entity.blockPosition());
            if (dust > 0) Sneeze.consider(entity, SneezeRules.Trigger.DUST, dust * 0.5);
        }
        airborneTick();
        if (t % 20 == 7) {
            if (marks.tick(identity())) entity.syncMarks(Marks.write(marks.visible()));
            // Light keeps the detailed register at ten-second resolution; the recorder observes
            // attachment, holders and hazards every tick independently of this diagnostic register.
            if (TraceRecorder.recorded(entity)) {
                if (StatusEvents.trace() || t % 200 == 7) watch();
            }
            else sampled.clear();
        }
    }

    /**
     * A clearly airborne non-flying species may use the L36 "it feels like flying in the sky" phrase. This only observes resolved
     * movement: it never starts a goal, alters velocity, or treats the family's controlled trajectories as flight.
     */
    private void airborneTick() {
        double y = entity.getY();
        var family = entity.family();
        if (entity.profile().ecology() == Ecology.PREDATOR || entity.isPassenger() || entity.isInWaterOrBubble() || entity.waterDistress().active()
                || family.laboring() || family.birthDuty() || family.awaitingLanding()) {
            // A carried or rescued body starts a new observation after release; do not inherit the lift's height.
            airborneKnown = airborneRose = airborneSpoken = false;
            airborneTicks = 0;
            return;
        }
        if (entity.onGround()) {
            airborneKnown = true; groundY = lastY = y;
            airborneTicks = 0; airborneRose = airborneSpoken = false;
            return;
        }
        if (!airborneKnown) { groundY = lastY = y; airborneKnown = true; return; }
        airborneTicks++;
        if (y > lastY + .025 || entity.getDeltaMovement().y > .10) airborneRose = true;
        lastY = y;
        if (airborneSpoken || airborneTicks < AIRBORNE_TICKS || !airborneRose || y - groundY < AIRBORNE_HEIGHT
                || airborneSpeechBlocked()) return;
        long now = entity.level().getGameTime();
        if (now < nextAirborneSpeech) { airborneSpoken = true; return; }
        // Only in the air: it is asked again each tick while the gap or a neighbour's turn is on, never left waiting past the landing.
        if (entity.nextSpeech(2) <= now && entity.speak("airborne")) {
            airborneSpoken = true;
            nextAirborneSpeech = now + AIRBORNE_COOLDOWN;
            GameplayLog.event(entity, "status", "airborne speech height={} airborne_ticks={} dialogue={}",
                    y - groundY, airborneTicks, entity.getDialogueKey());
        }
    }

    /** A short hurt window may still yield the line later in the same free-flight episode. */
    private boolean airborneSpeechBlocked() {
        return entity.isOnFire() || entity.hurtTicks() > 0
                || reactions.threat().stage() != ThreatReaction.Stage.NONE;
    }

    private void watch() {
        for (var key : StatusKey.values()) {
            String now;
            if (!key.readable()) continue;
            try { now = key.watched(entity); } catch (RuntimeException ex) { continue; }
            String before = sampled.put(key, now);
            if (before != null && !before.equals(now)) StatusEvents.changed(entity, key.id(), before, now);
        }
    }


    /** Orange juice restored the body: a short rising orange shimmer, sent to every nearby client. */
    public void orangeRestored() {
        glow = 50;
        if (StatusEvents.trace()) StatusEvents.note(entity, "orange juice glow started");
        if (entity.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, entity.getX(), entity.getY() + entity.getBbHeight() * .5, entity.getZ(),
                    10, entity.getBbWidth() * .4, entity.getBbHeight() * .3, entity.getBbWidth() * .4, 0);
        }
    }

    private void glowTick() {
        glow--;
        if (!(entity.level() instanceof ServerLevel level) || glow % 2 != 0) return;
        int age = 50 - glow;
        double radius = entity.getBbWidth() * .65, height = entity.getBbHeight();
        for (int arm = 0; arm < 2; arm++) {
            double angle = age * .42 + arm * Math.PI;
            double rise = Math.min(1, age / 44.0);
            level.sendParticles(new DustParticleOptions(ORANGE, 1.2f), entity.getX() + Math.cos(angle) * radius,
                    entity.getY() + height * (.05 + .95 * rise), entity.getZ() + Math.sin(angle) * radius, 1, 0, 0, 0, 0);
        }
        if (age % 6 == 0)
            level.sendParticles(ParticleTypes.END_ROD, entity.getX(), entity.getY() + height + .1, entity.getZ(), 2, radius * .5, .05, radius * .5, .01);
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.put("Marks", marks.save());
        return tag;
    }
    public void load(CompoundTag tag) {
        marks.load(tag.getCompound("Marks"));
        sampled.clear(); glow = 0; reactions.stop(); sneeze.reset();
        airborneKnown = airborneRose = airborneSpoken = false; airborneTicks = 0; nextAirborneSpeech = 0;
    }
}
