package io.github.longshou.mcyukkuri.event;

import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.event.WildEventData.Kind;
import io.github.longshou.mcyukkuri.event.WildEventData.Phase;
import io.github.longshou.mcyukkuri.event.WildEventData.Scene;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.settlement.ShelterBlockEntity;
import io.github.longshou.mcyukkuri.social.Bonds;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.intent.GoTo;
import net.neoforged.neoforge.event.EventHooks;

/** Supplementary group scenes around shelters: nest monopoly and burrow collapse (bandit raids are a life drive, {@code DenRaid}). */
public final class GroupCards {
    public static final String MONOPOLY = "nest-monopoly", COLLAPSE = "burrow-collapse";
    private static final String BAR = "ShelterBarredUntil", REST = "NestMonopolyRestUntil";
    /** The owner is tired below this energy (the sleepy line of the other rest checks). */
    private static final int TIRED = 50;
    /** After a monopoly the same owner starts none for this long (the shared scene cooldown). */
    private static final int REPEAT_GUARD = 1200;
    /** The residents of a fallen burrow get this long to get out before the scene closes. */
    private static final int COLLAPSE_ESCAPE = 100;
    public static boolean discover(YukkuriEntity e, List<YukkuriEntity> peers) {
        if (!(e.level() instanceof ServerLevel level)) return false;
        return monopoly(e, peers, level);
    }
    private static ShelterBlockEntity shelterAt(ServerLevel level, Scene s) {
        if (s.destination == null || !level.hasChunkAt(s.destination.pos())) return null;
        if (level.getBlockEntity(s.destination.pos()) instanceof ShelterBlockEntity shelter) return shelter;
        return null;
    }
    /** True while an excluded relative of a live nest-monopoly scene may not use the shelter. Expires on its own. */
    public static boolean barred(YukkuriEntity e) {
        if (!(e.level() instanceof ServerLevel level) || e.getPersistentData().getLong(BAR) <= level.getGameTime()) return false;
        Scene s = WildEventData.get(level).forMember(e.getUUID(),scene -> scene.kind == Kind.CARD && scene.card.equals(MONOPOLY));
        return s != null && s.active() && s.kind == Kind.CARD && s.card.equals(MONOPOLY);
    }
    /** Wait near the goal: one walk through {@code travel}, ended by the fact that the body is within {@code distance} of it. */
    private static void go(YukkuriEntity e, GoTo.Travel travel, BlockPos goal, double distance, double speed) {
        var stand = Vec3.atBottomCenterOf(goal);
        if (e.distanceToSqr(stand) <= distance * distance) { travel.stop(); e.getNavigation().stop(); return; }
        // A walk that ran out of ways stays a fact: the owner waits where it is until the stand, its start or the occupants change.
        if (travel.admits(e, stand)) travel.tick("scene_wait", e, stand, speed, e.level().getGameTime() + 400, () -> e.distanceToSqr(stand) <= distance * distance);
        else travel.stop();
    }

    // ---- 1. Nest monopoly -------------------------------------------------------------------------------------
    // A selfish adult that needs the nest (tired, or the nest is uninsulated) and finds it crowded keeps its kin out of it. The owner is
    // not a member of the scene: it takes its bed like anyone, and the scene (a bar on the kin only) ends when it wakes or the timer runs.
    private static boolean sameMother(FamilyData family, YukkuriEntity a, YukkuriEntity b) {
        var first = family.person(a.getUUID()); var second = family.person(b.getUUID());
        return first != null && second != null && first.mother != null && first.mother.equals(second.mother);
    }
    private static boolean monopoly(YukkuriEntity e, List<YukkuriEntity> peers, ServerLevel level) {
        var shelter = e.habitat().shelter();
        long now = level.getGameTime();
        if (shelter == null || !e.family().adult() || !e.life().personality().temperament().is(Gate.SELFISH)
                || e.getPersistentData().getLong(REST) > now
                || e.blockPosition().distSqr(shelter.getBlockPos()) > 36 || !shelter.usable(e)
                || !(e.life().energy() < TIRED || !shelter.insulated()) || !shelter.crowded()) return false;
        var family = FamilyData.get(level);
        List<YukkuriEntity> kin = new ArrayList<>();
        for (var p : peers)
            if (p.habitat().shelter() == shelter && p.family().adult() && Bonds.careKin(e, p)
                    && p.blockPosition().distSqr(shelter.getBlockPos()) <= 36 && shelter.usable(p)) kin.add(p);
        if (kin.isEmpty()) return false;
        kin.sort(Comparator.comparingInt(p -> sameMother(family, e, p) ? 0 : 1)); // sisters first
        List<YukkuriEntity> roster = kin.stream().limit(3).toList();
        var scene = WildEventData.get(level).start(Kind.CARD, MONOPOLY, GlobalPos.of(level.dimension(), e.blockPosition()),
                roster.stream().map(YukkuriEntity::getUUID).toList(), e.getUUID(), now); // scene.player = the owner
        if (scene == null) return false;
        scene.destination = GlobalPos.of(level.dimension(), shelter.getBlockPos().immutable());
        // 600 ticks for the friendliest owner to 900 for the least friendly (the 30-45 s of the original).
        scene.sourceCount = 600 + 3 * (100 - e.life().personality().friendliness());
        for (var member : roster) {
            member.getPersistentData().putLong(BAR, now + scene.sourceCount + 200);
            member.social().stop(); member.setPersistenceRequired();
        }
        e.getPersistentData().putLong(REST, now + scene.sourceCount + REPEAT_GUARD);
        return true;
    }
    private static void release(List<YukkuriEntity> all) { for (var e : all) e.getPersistentData().remove(BAR); }
    private static void monopolyAdvance(ServerLevel level, Scene s, List<YukkuriEntity> all) {
        var shelter = shelterAt(level, s);
        var owner = level.getEntity(s.player) instanceof YukkuriEntity y && y.isAlive() ? y : null;
        if (shelter == null || !shelter.sound() || owner == null || owner.habitat().shelter() != shelter) {
            release(all); WildEvents.finish(level, s, Phase.INTERRUPTED, "nest_lost"); return;
        }
        var relations = YukkuriWorldData.get(level);
        boolean sleeping = owner.life().isSleeping();
        if (sleeping) s.responses = 1; // the owner has taken its bed; waking ends the bar
        if (!sleeping && (s.phaseTicks == 1 || s.phaseTicks % 200 == 100)) {
            Performances.play(owner, "anger.nest_mine", Facts.of("mine"));
            owner.mind().feeling().begin(EmotionCourse.Kind.RAGE, .3f, all.getFirst().getUUID(), owner.blockPosition());
            Performances.play(all.getFirst(), "sad.quarrel_wait", Facts.of("wait_turn"));
            for (int i = 1; i < all.size(); i++) Performances.play(all.get(i), "neutral.quarrel_bystander", Facts.of("shy"));
        }
        if (s.phaseTicks % 100 == 50) for (var kin : all) relations.relate(kin.getUUID(), owner.getUUID(), -2);
        if (s.phaseTicks < s.sourceCount && (sleeping || s.responses == 0)) return;
        int regard = 0;
        for (var kin : all) regard += relations.affinity(kin.getUUID(), owner.getUUID());
        release(all);
        if (regard < 0) {
            owner.mind().felt(EmotionEvent.COMFORTED); Performances.play(owner, "sad.apology_tears", Facts.of("")); // a tearful apology: no line fits, and "so happy" is not it
            for (var kin : all) relations.relate(kin.getUUID(), owner.getUUID(), 4);
            Performances.play(all.getFirst(), "joy.cards_share", Facts.of("share"));
            WildEvents.finish(level, s, Phase.COMPLETE, "apologized_and_shared");
        } else WildEvents.finish(level, s, Phase.COMPLETE, "kept_the_nest");
    }
    private static void monopolyMove(YukkuriEntity e, Scene s, ShelterBlockEntity shelter, GoTo.Travel travel) {
        if (s.members.indexOf(e.getUUID()) == 0) go(e, travel, shelter.entrance().relative(shelter.facing(), 2), 1.5, .7);
        else { travel.stop(); e.getNavigation().stop(); }
    }

    // ---- 3. Burrow collapse -------------------------------------------------------------------------------------
    /** Called by a soaked, crowded natural burrow. Returns true when the shelter has been taken down. */
    public static boolean collapse(ServerLevel level, ShelterBlockEntity shelter) {
        List<YukkuriEntity> residents = new ArrayList<>();
        for (UUID id : shelter.residentIds())
            if (level.getEntity(id) instanceof YukkuriEntity y && y.isAlive()) residents.add(y);
        if (residents.size() < 3 || !EventHooks.canEntityGrief(level, residents.getFirst())) return false;
        BlockPos at = shelter.getBlockPos();
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.DIRT.defaultBlockState()),
                at.getX() + .5, at.getY() + .5, at.getZ() + .5, 40, .8, .5, .8, .1);
        level.playSound(null, at, SoundEvents.GRAVEL_BREAK, SoundSource.BLOCKS, 1f, .7f);
        for (var resident : residents) {
            if (resident.getHealth() > 3) resident.hurt(level.damageSources().generic(), 1 + resident.getRandom().nextInt(2));
            resident.mind().felt(EmotionEvent.FRIGHTENED); Performances.play(resident, "fear.collapse", Facts.of("afraid"));
        }
        var ids = residents.stream().limit(6).map(YukkuriEntity::getUUID).toList();
        // The scene stays open while the residents get out: each member's own event part carries it out of the fallen burrow.
        var scene = WildEventData.get(level).start(Kind.CARD, COLLAPSE, GlobalPos.of(level.dimension(), at), ids, null, level.getGameTime());
        if (scene != null) scene.destination = GlobalPos.of(level.dimension(), shelter.entrance().immutable());
        shelter.dismantle();
        return true;
    }

    // ---- dispatch ---------------------------------------------------------------------------------------------------
    public static void advance(ServerLevel level, Scene s, List<YukkuriEntity> all) {
        if (s.card.equals(MONOPOLY)) monopolyAdvance(level, s, all);
        else if (s.phaseTicks >= COLLAPSE_ESCAPE) WildEvents.finish(level, s, Phase.COMPLETE, "collapsed_in_long_rain");
    }
    public static void move(YukkuriEntity e, Scene s, GoTo.Travel travel) {
        if (s.card.equals(COLLAPSE)) { go(e, travel, s.destination.pos(), 1.5, 1.4); return; }
        var shelter = shelterAt((ServerLevel) e.level(), s);
        if (shelter == null) return;
        if (s.card.equals(MONOPOLY)) monopolyMove(e, s, shelter, travel);
    }
    private GroupCards() {}
}
