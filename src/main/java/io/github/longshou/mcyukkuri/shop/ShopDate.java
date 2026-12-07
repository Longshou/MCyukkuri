package io.github.longshou.mcyukkuri.shop;

import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.coordination.LeaseTable;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceTier;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.notebook.SurvivalProgress;
import io.github.longshou.mcyukkuri.pet.PetLife;
import io.github.longshou.mcyukkuri.pet.social.BadgeSocial;
import io.github.longshou.mcyukkuri.pet.stage.Staging;
import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.PairContact;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import java.util.*;
import java.util.function.IntPredicate;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * The matchmaking date as one staged scene (about 11 s): the keeper carries the pet over in a basket, the two meet shyly, walk up to each other and
 * nuzzle, the result sinks in, and the pet is carried home.
 *  Bold pets break the ice first, timid ones stay shy longer, a pet with the higher badge shows it off once. The animals are never removed: the basket is a teleport between two animations.
 *  Both animals and the keeper are re-checked every tick; if any is lost the fee is refunded (while unpaid-for) and the pet goes back to its owner. */
public final class ShopDate implements IntPredicate {
    static final String LOCK = "date";
    private static final LeaseTable<UUID, Object> HOLDING = new LeaseTable<>();
    /** Whether a date scene currently has the carrier in this keeper's hand (HumanNpc clears a stray carrier otherwise). */
    public static boolean holding(UUID keeper) { return !HOLDING.free(List.of(keeper), 0); }
    public static void reset() { HOLDING.clear(); }
    public static void forget(Set<UUID> ids) { HOLDING.removeKeys(ids::contains); }

    private final ServerLevel level;
    private final UUID keeperId, petId, studId, buyer;
    private final Vec3 origin, meet;
    private final Walk walk;
    private final int shy;
    private final String flourish;
    private final boolean fondBefore;
    private int phase, pt;
    private PairContact nuzzle;
    private boolean paid = true, away, held, ok, fond, done;
    private ItemStack kept = ItemStack.EMPTY;
    private Object handLease;

    /** Both animals must already be locked "date". */
    ShopDate(ServerLevel level, UUID keeperId, YukkuriEntity pet, YukkuriEntity stud, UUID buyer, Vec3 origin, Vec3 meet) {
        this.level = level; this.keeperId = keeperId; petId = pet.getUUID(); studId = stud.getUUID(); this.buyer = buyer; this.origin = origin; this.meet = meet;
        var t = pet.life().personality().temperament();
        boolean timid = t.is(Gate.TIMID), boldish = t.is(Gate.BOLDISH);
        shy = (boldish ? 24 : timid ? 60 : 36) + (stud.life().personality().temperament().is(Gate.TIMID) ? 10 : 0);
        flourish = !timid && pet.pet().visibleGrade().id() > stud.pet().visibleGrade().id() ? "proud" : boldish ? "greet" : null;
        var relations = YukkuriWorldData.get(level);
        fondBefore = relations.affinity(petId, studId) >= BondLevels.AFFINITY_CLOSE && relations.affinity(studId, petId) >= BondLevels.AFFINITY_CLOSE;
        walk = new Walk(studId); pet.pet().direct(walk);
    }

    private static final class Walk implements PetLife.Director {
        private final UUID goal;
        private boolean go;
        Walk(UUID goal) { this.goal = goal; }
        @Override public void tick(YukkuriEntity a) {
            if (go && a.level() instanceof ServerLevel l && l.getEntity(goal) instanceof YukkuriEntity o && a.distanceToSqr(o) > 2.0) {
                a.getLookControl().setLookAt(o, 30, 30);
                if (a.tickCount % 5 == 0) a.getNavigation().moveTo(o, .9);
            } else a.getNavigation().stop();
        }
    }

    private YukkuriEntity animal(UUID id) { return level.getEntity(id) instanceof YukkuriEntity y && y.isAlive() ? y : null; }
    private void next() { phase++; pt = 0; }
    private static void teleport(YukkuriEntity y, Vec3 to) { y.getNavigation().stop(); Motor.relocate(y, to, y.getYRot(), "date_teleport"); }
    private static void face(YukkuriEntity a, YukkuriEntity b) { a.getLookControl().setLookAt(b, 30, 30); b.getLookControl().setLookAt(a, 30, 30); }
    private void hold(HumanNpc k, boolean on) {
        if (on && !held && k != null) {
            if (ShopStaff.busy(k)) return; // a staff job (or a stray basket) owns the hand: only swing
            var lease = new Object();
            if (!HOLDING.acquireAll(List.of(keeperId), lease, LeaseTable.INDEFINITE, 0)) return;
            handLease = lease;
            kept = k.getMainHandItem().copy(); k.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.CARRIER.get()));
            held = true;
        } else if (!on && held) {
            boolean ours = HOLDING.owns(keeperId, handLease, 0);
            held = false; HOLDING.release(keeperId, handLease);
            if (ours && k != null) k.setItemInHand(InteractionHand.MAIN_HAND, kept);
            handLease = null; kept = ItemStack.EMPTY;
        }
    }
    private static void release(YukkuriEntity y) {
        y.pet().unlock(LOCK);
        if (y.isCommandPlaying()) y.playAction("idle");
    }
    private void carryHome(YukkuriEntity a) {
        KeeperMenu.poof(level, a);
        var owner = level.getPlayerByUUID(buyer); Vec3 home = origin;
        if (owner != null) { Vec3 near = KeeperMenu.spotBeside(level, a, owner.position()); if (near != null) home = near; }
        teleport(a, home); away = false; KeeperMenu.poof(level, a);
    }
    private void abort(YukkuriEntity a, YukkuriEntity b, HumanNpc k) {
        releaseNuzzle();
        if (paid) { KeeperMenu.refund(level, buyer, origin); paid = false; }
        hold(k, false);
        if (a != null) { if (away && a.isAlive()) carryHome(a); release(a); }
        if (b != null) release(b);
    }

    /** Museum cancellation releases the scene's locks and hand without replaying its return or refund. */
    public void cancelForReset() {
        releaseNuzzle();
        var keeper = level.getEntity(keeperId) instanceof HumanNpc npc ? npc : null;
        hold(keeper, false);
        var pet = animal(petId); if (pet != null) release(pet);
        var stud = animal(studId); if (stud != null) release(stud);
        done = true;
    }

    @Override public boolean test(int age) {
        var a = animal(petId); var b = animal(studId); var k = level.getEntity(keeperId) instanceof HumanNpc n && n.isAlive() ? n : null;
        if (a == null || b == null || k == null) { abort(a, b, k); return true; }
        pt++;
        switch (phase) {
            case 0 -> { // carried over
                if (pt == 1) { hold(k, true); k.swing(InteractionHand.MAIN_HAND); k.getLookControl().setLookAt(a, 30, 30); a.getNavigation().stop(); a.playAction("basket_in"); }
                if (pt == 15) {
                    KeeperMenu.poof(level, a); teleport(a, meet); away = true; KeeperMenu.poof(level, a);
                    a.playAction("basket_out"); face(a, b); k.swing(InteractionHand.MAIN_HAND);
                }
                if (pt >= 47) { hold(k, false); next(); }
            }
            case 1 -> { // shy hello
                if (pt == 1) { a.playAction("shy"); b.playAction("shy"); Performances.play(a, "joy.shop_date_date_meet", Facts.of("date_meet")); }
                if (pt == 14) Performances.play(b, "joy.shop_date_date_meet", Facts.of("date_meet"));
                if (pt % 10 == 0) face(a, b);
                if (flourish != null && pt == shy) {
                    if (flourish.equals("proud")) { a.playAction("proud"); Performances.play(a, "joy.shop_date_smug", Facts.of(BadgeSocial.reactionLine(a, "badge_proud", b))); }
                    else { a.playAction("greet"); Performances.play(a, "joy.shop_date_hello", Facts.of("hello")); }
                }
                if (pt >= shy + (flourish == null ? 0 : 26)) { a.playAction("idle"); b.playAction("idle"); walk.go = true; next(); }
            }
            case 2 -> { // step up to each other
                if (pt % 10 == 0) b.getLookControl().setLookAt(a, 30, 30);
                double d = a.distanceToSqr(b);
                if (pt >= 8 && d <= 2.4 || pt >= 50) {
                    if (d > 6.0) { Vec3 near = KeeperMenu.spotBeside(level, a, b.position()); if (near != null) { teleport(a, near); } }
                    walk.go = false; a.getNavigation().stop(); next();
                }
            }
            case 3 -> { // nuzzle
                if (pt == 1) nuzzle = new PairContact(a, b, PairContact.Pose.DATE, 36);
                if (nuzzle.finished()) { releaseNuzzle(); decide(a, b, k); next(); break; }
                nuzzle.publish(0);
                if (fondBefore && pt % 12 == 6) { var mid = a.position().add(b.position()).scale(.5); level.sendParticles(ParticleTypes.HEART, mid.x, mid.y + .7, mid.z, 2, .25, .15, .25, 0); }
                if (pt % 10 == 0) face(a, b);
            }
            case 4 -> { if (pt >= 32) { a.playAction("idle"); b.playAction("idle"); next(); } } // let the result sink in
            default -> { // carried home
                if (pt == 1) { hold(k, true); k.swing(InteractionHand.MAIN_HAND); k.getLookControl().setLookAt(a, 30, 30); a.getNavigation().stop(); a.playAction("basket_in"); }
                if (pt == 15) { carryHome(a); a.playAction("basket_out"); }
                if (pt >= 47) { hold(k, false); release(a); release(b); done = true; }
            }
        }
        return done;
    }

    private void releaseNuzzle() {
        if (nuzzle == null) return;
        nuzzle.release();
        nuzzle = null;
    }

    /** The result: relationship, the conception check, the fee and the animals' reactions. */
    private void decide(YukkuriEntity a, YukkuriEntity b, HumanNpc k) {
        var relations = YukkuriWorldData.get(level); relations.relate(petId, studId, 20); relations.relate(studId, petId, 20);
        // The date's emotes leave a command action running, which makes FamilyLife.ready() fail: end both before the checks.
        a.playAction("idle"); b.playAction("idle");
        String why = refusal(level, a, b);
        ok = why == null && arrangedConceive(level, a, b);
        if (!ok && why == null) why = "conceive_null";
        if (!ok) MCYukkuri.LOGGER.warn("[keeper] matchmaking refused for {} x {}: {}", petId, studId, why);
        fond = ok || fondBefore;
        var sp = level.getServer().getPlayerList().getPlayer(buyer);
        if (ok) {
            paid = false; long until = level.getGameTime() + 24000;
            a.pet().permitBreeding(studId, until); b.pet().permitBreeding(petId, until);
            if (sp != null) SurvivalProgress.award(sp, "shop_date");
            if (sp != null) sp.displayClientMessage(Component.translatable("shop.mcyukkuri.keeper.matched", a.getDisplayName()), true);
        } else {
            paid = false; KeeperMenu.refund(level, buyer, origin);
            if (sp != null) sp.displayClientMessage(Component.translatable("shop.mcyukkuri.keeper.failed_reason", KeeperMenu.failReason(why)), true);
        }
        if (ok) {
            a.playAction("joy_hop"); Performances.play(a, "joy.shop_date_expecting", Facts.of("expecting"));
            b.playAction("greet"); Performances.play(b, "joy.shop_date_date_fond", Facts.of("date_fond"));
            Staging.sparkle(level, a.position().add(0, a.getBbHeight() + .2, 0)); k.swing(InteractionHand.MAIN_HAND);
        } else if (fond) {
            a.playAction("greet"); Performances.play(a, "joy.shop_date_date_fond", Facts.of("date_fond"));
            b.playAction("greet"); Performances.play(b, "joy.shop_date_date_fond", Facts.of("date_fond"));
        } else {
            a.playAction("droop"); a.showReaction("teary", "", FaceTier.Tier.MEDIUM);
            b.showReaction("neutral", "", FaceTier.Tier.SHORT);
        }
        a.getLookControl().setLookAt(b, 30, 30); b.getLookControl().setLookAt(a, 30, 30);
    }

    /** Where an arranged birth happens: the mother's home, else her position. */
    private static GlobalPos anchorOf(ServerLevel level, YukkuriEntity mother) {
        var home = mother.life().homeStand();
        return GlobalPos.of(level.dimension(), home != null ? home : mother.blockPosition());
    }
    /** FamilyData.conceiveRefusal for an arranged pair (arranged only for the duration of the call), born at the mother's home. Null means it would succeed. */
    static String refusal(ServerLevel level, YukkuriEntity mother, YukkuriEntity father) {
        mother.family().arrange(father.getUUID()); father.family().arrange(mother.getUUID());
        try { return FamilyData.get(level).conceiveRefusal(mother, father, mother.family().naturalBirthKind(father), anchorOf(level, mother)); }
        finally { mother.family().arrange(null); father.family().arrange(null); }
    }
    /** Conception between two animals that are not courting in the wild: the pair is arranged only for the duration of the call. */
    static boolean arrangedConceive(ServerLevel level, YukkuriEntity mother, YukkuriEntity father) {
        mother.family().arrange(father.getUUID()); father.family().arrange(mother.getUUID());
        try { return FamilyData.get(level).conceive(mother, father, mother.family().naturalBirthKind(father), anchorOf(level, mother)) != null; }
        finally { mother.family().arrange(null); father.family().arrange(null); }
    }
}
