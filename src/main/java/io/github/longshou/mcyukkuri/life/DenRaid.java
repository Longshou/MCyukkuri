package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.event.HomeTerritoryGoal;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import io.github.longshou.mcyukkuri.motor.action.Await;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.settlement.DenBarrier;
import io.github.longshou.mcyukkuri.settlement.EmptyNestBalance;
import io.github.longshou.mcyukkuri.settlement.ForagePileBlockEntity;
import io.github.longshou.mcyukkuri.settlement.LoadedGroupMembers;
import io.github.longshou.mcyukkuri.settlement.PileContact;
import io.github.longshou.mcyukkuri.settlement.PileTheft;
import io.github.longshou.mcyukkuri.settlement.SettlementData;
import io.github.longshou.mcyukkuri.settlement.SettlementTicker;
import io.github.longshou.mcyukkuri.settlement.ShelterBlockEntity;
import io.github.longshou.mcyukkuri.settlement.WildFood;
import io.github.longshou.mcyukkuri.shop.ShopProtection;
import io.github.longshou.mcyukkuri.social.Contest;
import io.github.longshou.mcyukkuri.social.ContestOdds;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;

/** The scout watches a visible or smelled target (den pile, player food bowl, or owned field). Companions answer the call
 *  by their own hunger and sight. A desperate thief bites at the target. One that can wait escapes with a single real mouthful. */
final class DenRaid implements MotorOwner {
    private static final float HUNGRY = BanditMath.SCOUT_HUNGRY, GANG_HUNGRY = BanditMath.GANG_HUNGRY, FULL = 65;
    private static final int SIGHT = 16, SMELL = 10, GANG = 8, SCAN_EVERY = 100, ROUTE_TICKS = 600, BITE_GAP = 60, MAX_BITES = 3, RALLY_HEARD = 60;
    // The existing snatch lunge reaches the heap at impact.
    private static final int SNATCH_TICKS = ClipMarkers.of(YukkuriAction.LUNGE_RAM.id()).ticks("impact");
    private static final Purpose LOOT = Purpose.STALL_FOOD;
    /** Outlasts any bout, so nobody takes the mouthful put down for a stand-off; the verdict frees it. The claim is not saved:
     *  after a reload the drop becomes ordinary ground food once this runs out. */
    private static final int PROTECTED_DELAY = 600;

    private record Target(BanditMath.TargetKind kind, BlockPos pos, double score) {}
    private record Rally(BanditMath.TargetKind kind, BlockPos pos) {}

    private final YukkuriEntity body;
    private final PileContact contact;
    private BlockPos den, camp, lastFailure, rally;
    private BanditMath.TargetKind targetKind = BanditMath.TargetKind.DEN_PILE;
    private Vec3 lastStand;
    private Target seenTarget;
    private long seenAt = Long.MIN_VALUE / 2;
    private long rallyUntil, routeUntil, watchUntil, rushAt, lastBite, carryUntil, rustleAt;
    private int bites, lossesSeen;
    private boolean leaderShock;
    private Action snatch;
    private boolean snatchDone, lootEaten, failed, crew, waiting;
    /** The real drop of the stolen mouthful put down for a puff stand-off: still this thief's claim until the verdict. */
    private ItemEntity setDown;
    private String signal, victory;
    /** The crew this scout really saw with it on this raid (目击原则): a body it never perceived is no reason to dare. */
    private final Set<UUID> crewSeen = new HashSet<>();

    DenRaid(YukkuriEntity body) { this.body = body; contact = new PileContact(body); }

    BlockPos den() { return den; }
    BanditMath.TargetKind targetKind() { return targetKind; }
    boolean waiting() { return waiting; }
    /** True while this raid actually perceives a stocked target it means to raid (目击原则). */
    boolean perceivesFood() {
        if (den == null || !level().hasChunkAt(den)) return false;
        return switch (targetKind) {
            case DEN_PILE -> level().getBlockEntity(den) instanceof ShelterBlockEntity shelter
                    && seesPile(shelter.pile()) && shelter.pile().food() > 0;
            case BOWL -> level().getBlockEntity(den) instanceof CareBlockEntity care
                    && care.kind() == CareBlock.Kind.BOWL && care.hasFood() && perceivesSite(den);
            case FIELD -> {
                var kind = WildFood.kind(level().getBlockState(den));
                yield kind != null && kind.field() && perceivesSite(den);
            }
        };
    }
    String watchMoment() { return watchUntil > 0 ? signal : ""; }
    @Override public boolean active() { return den != null; }
    String activity() { return lootEaten || waiting || watchUntil != 0 || rushAt != 0 ? Behaviors.IDLE : Behaviors.SEEK_FOOD; }

    /** Only a shown watch or signal, or the rush to a visible site, gives away the target. */
    boolean visibleTo(YukkuriEntity observer, BlockPos site) {
        return site.equals(den) && Senses.sees(observer, body) && Senses.sees(observer, site, null)
                && (signal != null && signal.equals(body.reactionMoment()) || watchUntil == 0 && rushAt == 0 && carryUntil == 0);
    }

    private boolean hungry(float threshold) {
        return body.habitat().roaming() && body.status().identity().free() && body.family().adult()
                && !body.profile().aquatic() && !body.profile().houseBody() && !body.profile().dangerToYukkuri()
                && body.life().nutrition() < threshold && body.life().canEat() && body.life().mealTicks() == 0
                && mouth().freeForExternalWork() && !body.forageTrip().provisioningFirst() && !droppedFood();
    }

    private boolean droppedFood() {
        ItemEntity food = nearestLooseFood();
        if (food == null) return false;
        if (den == null) return true;
        double foodDist = body.distanceTo(food);
        double targetDist = Math.sqrt(body.blockPosition().distSqr(den));
        boolean distracted = BanditMath.distractedByFood(body.life().personality().boldness(), body.life().nutrition(), foodDist, targetDist);
        if (distracted) {
            GameplayLog.event(body, "settlement", "den raid distract item={} count={} dist={} targetDist={} nutrition={} boldness={}",
                    food.getItem().getItem(), food.getItem().getCount(), Math.round(foodDist * 10) / 10.0,
                    Math.round(targetDist * 10) / 10.0, Math.round(body.life().nutrition()), body.life().personality().boldness());
        }
        return distracted;
    }

    @Nullable private ItemEntity nearestLooseFood() {
        double reach = body.life().foodNoticeRange();
        if (!EventHooks.canEntityGrief(level(), body)) return null;
        ItemEntity best = null;
        for (var item : level().getEntitiesOfClass(ItemEntity.class,
                body.getBoundingBox().inflate(reach), item -> item.isAlive() && !item.hasPickUpDelay() && body.distanceToSqr(item) <= reach * reach
                        && body.life().seeksFood(item.getItem()) && !body.life().foodRejected(item)
                        && Senses.sees(body, item, Cue.Need.FOOD))) {
            if (best == null || body.distanceToSqr(item) < body.distanceToSqr(best)) best = item;
        }
        return best;
    }

    /** A hungry, bold enough member of a band that could scout a target, or that hears a scout's rally. Reads only. */
    boolean wants() { return wantedSite() != null; }
    BlockPos wantedSite() {
        var call = heardRally();
        if (call != null) return call.pos();
        if (!scoutWants() || seenTarget == null || now() - seenAt > SCAN_EVERY * 2L) return null;
        return seenTarget.pos();
    }

    private boolean scoutWants() {
        // A band's exceptional timid follower stays behind: it neither scouts nor rushes a target.
        return !body.life().personality().temperament().is(Gate.TIMID) && hungry(HUNGRY);
    }

    /** Read-only best raid score this hungry scout currently sees or smells, or negative when none. */
    double perceivedRaidScore() {
        if (den != null) return 1.0;
        if (!scoutWants()) return -1.0;
        if (seenTarget != null && now() - seenAt <= SCAN_EVERY * 2L) return seenTarget.score();
        var target = scoutTarget();
        return target == null ? -1.0 : target.score();
    }

    /** The passive clock's look (YukkuriLife.tick): remember a target it sees or smells and no companion is already watching. */
    void look() {
        if (den != null || !scoutWants()) return;
        long now = now();
        if (now - seenAt < SCAN_EVERY) return;
        seenAt = now;
        seenTarget = scoutTarget();
    }

    private boolean sameGroup(YukkuriEntity other) {
        var group = body.settlement().groupId();
        return group != null && group.equals(other.settlement().groupId());
    }

    private Target scoutTarget() {
        var candidate = visibleTarget();
        if (candidate == null) return null;
        // A visible companion already watching this site gets to give the signal.
        for (var peer : level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(GANG),
                y -> y != body && y.isAlive() && sameGroup(y)))
            if (body.life().seesRaid(peer, candidate.pos())) return null;
        return candidate;
    }

    /** The target of a band mate's rally this body hears now and is hungry enough to answer: its own decision from what it heard. Reads only. */
    @Nullable private Rally heardRally() {
        if (body.life().personality().temperament().is(Gate.TIMID) || !hungry(GANG_HUNGRY)) return null;
        for (var peer : Senses.withinReach(level(), body.getEyePosition(), Cue.COMPANION_CALL, body)) {
            if (!peer.isAlive() || !sameGroup(peer)) continue;
            var site = peer.life().rallyCall();
            if (site != null && !body.life().avoidsField(site) && Senses.hears(body, peer.getEyePosition(), null, Cue.COMPANION_CALL))
                return new Rally(peer.life().rallyTargetKind(), site);
        }
        return null;
    }

    /** The den this scout has just called its band to, while the call can still be heard. */
    BlockPos rallyCall() { return den != null && now() < rallyUntil ? den : null; }

    boolean plan() {
        var call = heardRally();
        if (call != null) { join(call); return true; }
        if (!wants() || seenTarget == null) return false;
        var picked = seenTarget;
        seenTarget = null;
        begin(picked.pos(), picked.kind());
        watchUntil = -1;
        return true;
    }

    private void join(Rally call) {
        // Hearing the scout gives a direction to look, not knowledge of the target's occupants or stock.
        begin(call.pos(), call.kind());
        crew = true;
        rushAt = now() + FaceRules.Tier.SHORT.lo + Performances.notice(body);
    }

    private void begin(BlockPos site, BanditMath.TargetKind kind) {
        den = site;
        targetKind = kind;
        camp = body.settlement().group().center;
        routeUntil = now() + ROUTE_TICKS;
        bites = 0;
        lossesSeen = 0;
        leaderShock = false;
        failed = false;
        crew = waiting = false;
        rustleAt = 0;
        crewSeen.clear();
    }

    /** What the scout sees of its own crew while it travels and watches: the only mates it can count on (its own memory). */
    private void rememberCrew() {
        for (var mate : level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(GANG),
                y -> y != body && y.isAlive() && y.family().adult() && sameGroup(y)
                        && Senses.sees(body, y)))
            crewSeen.add(mate.getUUID());
    }

    private int visibleAllies(BlockPos site) {
        int allies = 1;
        for (var mate : level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(GANG),
                y -> y != body && y.isAlive() && y.family().adult() && sameGroup(y)
                        && (crewSeen.contains(y.getUUID()) || site.equals(y.life().raidDen()) || Senses.sees(body, y)))) allies++;
        return allies;
    }

    private record GuardRead(int defenders, boolean humanNear, double humanWariness) {}

    private GuardRead readGuards(BlockPos site, @Nullable ShelterBlockEntity shelter) {
        int guards = 0;
        boolean humanNear = false;
        double maxWariness = 0.0;
        for (var other : level().getEntitiesOfClass(LivingEntity.class, body.getBoundingBox().inflate(SIGHT),
                e -> e != body && e.isAlive() && !e.isSpectator() && Senses.sees(body, e))) {
            if (other instanceof YukkuriEntity peer) {
                if (peer.profile().dangerToYukkuri()) return new GuardRead(Integer.MAX_VALUE / 4, true, 1.0);
                if (!peer.family().adult() || sameGroup(peer)) continue;
                boolean defends = shelter != null
                        ? shelter.interior().inflate(2).contains(peer.position())
                        : peer.blockPosition().distSqr(site) <= 36;
                if (defends) guards++;
            } else if (other instanceof HumanNpc || other instanceof Player) {
                humanNear = true;
                maxWariness = Math.max(maxWariness, SocialDisposition.contact(body, other).wariness());
            }
        }
        return new GuardRead(guards, humanNear, maxWariness);
    }

    private boolean perceivesSite(BlockPos pos) {
        return Senses.sees(body, pos, Cue.Need.FOOD) || body.blockPosition().distSqr(pos) <= SMELL * SMELL;
    }

    private boolean blockedByFence(BlockPos pos) {
        if (body.blockPosition().distSqr(pos) <= 4) return false;
        var path = body.getNavigation().createPath(pos, 1);
        return path == null || !path.canReach();
    }

    private Target visibleTarget() {
        Target best = null;
        var origin = body.blockPosition();
        var seenFields = new HashMap<BlockPos, Boolean>();
        int allies = visibleAllies(origin);
        int cap = body.skills().cap();
        int bold = body.life().personality().boldness();
        float nutrition = body.life().nutrition();
        int bowlChecks = 0, fieldChecks = 0;
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-SIGHT, -3, -SIGHT), origin.offset(SIGHT, 3, SIGHT))) {
            double distSq = pos.distSqr(origin);
            if (distSq > SIGHT * SIGHT || !level().hasChunkAt(pos)) continue;
            var be = level().getBlockEntity(pos);
            if (be instanceof ShelterBlockEntity shelter && shelter != body.habitat().shelter()
                    && !body.life().avoidsField(pos) && sees(shelter) && !visiblyEmpty(shelter)) {
                var guards = readGuards(pos, shelter);
                int stock = seesPile(shelter.pile()) ? shelter.pile().food() : 2;
                double score = BanditMath.raidScore(new BanditMath.TargetInputs(
                        BanditMath.TargetKind.DEN_PILE, true, false,
                        Senses.sees(body, shelter.entrance(), null) && DenBarrier.sealed(shelter),
                        stock > 0, stock, Math.sqrt(distSq), nutrition, bold, allies, guards.defenders(), cap,
                        guards.humanNear(), guards.humanWariness()));
                if (score > 0 && (best == null || score > best.score())) best = new Target(BanditMath.TargetKind.DEN_PILE, pos.immutable(), score);
            } else if (be instanceof CareBlockEntity care && care.kind() == CareBlock.Kind.BOWL && care.hasFood()
                    && !body.life().avoidsField(pos) && !ShopProtection.guarded(level(), pos) && bowlChecks < 4) {
                boolean seen = Senses.sees(body, pos, Cue.Need.FOOD);
                boolean smelled = !seen && distSq <= SMELL * SMELL;
                if (!seen && !smelled) continue;
                bowlChecks++;
                var guards = readGuards(pos, null);
                double score = BanditMath.raidScore(new BanditMath.TargetInputs(
                        BanditMath.TargetKind.BOWL, seen, smelled, blockedByFence(pos),
                        true, care.foodCount(), Math.sqrt(distSq), nutrition, bold, allies, guards.defenders(), cap,
                        guards.humanNear(), guards.humanWariness()));
                if (score > 0 && (best == null || score > best.score())) best = new Target(BanditMath.TargetKind.BOWL, pos.immutable(), score);
            } else if (fieldChecks < 4) {
                var state = level().getBlockState(pos);
                var kind = WildFood.kind(state);
                if (kind == null || !kind.field() || body.life().avoidsField(pos) || !WildFood.owned(level(), pos, kind, seenFields)) continue;
                boolean seen = Senses.sees(body, pos, Cue.Need.FOOD);
                boolean smelled = !seen && distSq <= SMELL * SMELL;
                if (!seen && !smelled) continue;
                fieldChecks++;
                var guards = readGuards(pos, null);
                double score = BanditMath.raidScore(new BanditMath.TargetInputs(
                        BanditMath.TargetKind.FIELD, seen, smelled, blockedByFence(pos),
                        true, 1, Math.sqrt(distSq), nutrition, bold, allies, guards.defenders(), cap,
                        guards.humanNear(), guards.humanWariness()));
                if (score > 0 && (best == null || score > best.score())) best = new Target(BanditMath.TargetKind.FIELD, pos.immutable(), score);
            }
        }
        return best;
    }

    private boolean seesPile(ForagePileBlockEntity pile) {
        return pile != null && Senses.sees(body, pile.getBlockPos(), Cue.Need.FOOD);
    }

    private boolean visiblyEmpty(ShelterBlockEntity shelter) {
        var pile = shelter.pile();
        return seesPile(pile) && pile.food() == 0;
    }

    private boolean sees(ShelterBlockEntity shelter) {
        return Senses.sees(body, Vec3.atCenterOf(shelter.entrance()), p -> p.equals(shelter.entrance()) || p.equals(shelter.getBlockPos()), null)
                || seesPile(shelter.pile());
    }

    private void notifyGangSign(String kind) {
        if (den == null) return;
        if ("rustle".equals(kind)) {
            level().playSound(null, body.blockPosition(), SoundEvents.GRASS_BREAK, SoundSource.NEUTRAL, 0.35f, 0.85f);
        }
        var witnesses = Senses.witnesses(level(), body.getEyePosition(), den, Cue.BANDIT_SIGN, body);
        for (var w : witnesses) {
            if (!sameGroup(w.body())) HomeTerritoryGoal.heardBanditSign(w.body(), body, body.blockPosition(), kind);
        }
        GameplayLog.event(body, "settlement", "bandit sign kind={} target={} targetKind={} listeners={}",
                kind, den.toShortString(), targetKind, witnesses.size());
    }

    private boolean scoutTarget(@Nullable ShelterBlockEntity shelter) {
        var aim = shelter != null ? Vec3.atBottomCenterOf(shelter.entrance()) : Vec3.atBottomCenterOf(den);
        var traits = body.life().personality().temperament();
        double edge = 6 + 6 * traits.timid();
        if (watchUntil < 0 && body.distanceToSqr(aim) > edge * edge) {
            // A dish or a crop fills its own cell: the walk towards it ends on a stand beside it.
            if (shelter == null && (aim = SurfaceApproach.lookStand(body, aim)) == null) return end("blocked");
            if (SurfaceApproach.walkResult(body, aim, null, 1) == SurfaceApproach.Result.BLOCKED) return end("blocked");
            return true;
        }
        if (body.getNavigation() instanceof YukkuriGroundNavigation nav && nav.yielding()) {
            if (watchUntil > 0) watchUntil = Math.max(watchUntil, now() + 10);
            return true;
        }
        SurfaceApproach.halt(body);
        face(shelter != null ? Vec3.atCenterOf(shelter.entrance()) : Vec3.atCenterOf(den));
        if (watchUntil < 0) {
            int wait = 35 + (int) Math.round(35 * traits.patient() * SocialDisposition.ramp(body.life().nutrition(), 15, HUNGRY));
            boolean shown = Performances.play(body, "anger.bandit_scout", Facts.of(body.mind().pick("bandit_scout", "steal")).band(bandRole(body)));
            if (shown || body.tickCount % 20 == 0) GameplayLog.event(body, "settlement", "den raid scout den={} wait={} shown={}", den, wait, shown);
            if (!shown) return true;
            signal = body.reactionMoment();
            watchUntil = now() + wait;
            rustleAt = now() + wait / 2;
            notifyGangSign("boss".equals(bandRole(body)) ? "boast" : "peep");
        }
        if (rustleAt > 0 && now() >= rustleAt) {
            rustleAt = 0;
            notifyGangSign("rustle");
        }
        if (now() < watchUntil) return true;
        if (shelter != null) {
            if (!sees(shelter)) return end("out_of_sight");
            if (tooRisky(shelter)) return end("risk");
            if (visiblyEmpty(shelter)) return end("den_empty");
        } else {
            if (!perceivesSite(den)) return end("out_of_sight");
            if (blockedByFence(den)) return end("sealed");
            if (!targetHasFood()) return end("den_empty");
            if (tooRiskySite(den)) return end("risk");
        }
        boolean shown = Performances.play(body, "anger.bandit_rally", band(body.mind().pick("bandit_scout", "mine")));
        if (shown || body.tickCount % 20 == 0) GameplayLog.event(body, "settlement", "den raid rally den={} shown={}", den, shown);
        if (!shown) return true;
        signal = body.reactionMoment();
        watchUntil = 0;
        rushAt = now() + FaceRules.Tier.SHORT.lo;
        rallyUntil = now() + RALLY_HEARD;
        notifyGangSign("call");
        return true;
    }

    private boolean targetHasFood() {
        return switch (targetKind) {
            case DEN_PILE -> level().getBlockEntity(den) instanceof ShelterBlockEntity s && s.pile().food() > 0;
            case BOWL -> level().getBlockEntity(den) instanceof CareBlockEntity c && c.kind() == CareBlock.Kind.BOWL && c.hasFood();
            case FIELD -> {
                var kind = WildFood.kind(level().getBlockState(den));
                yield kind != null && kind.field();
            }
        };
    }

    private boolean tooRiskySite(BlockPos site) {
        var guards = readGuards(site, null);
        int allies = visibleAllies(site);
        double nerve = EmptyNestBalance.raidNerve(body.life().personality().temperament().timid(), body.life().nutrition(), HUNGRY);
        if (guards.humanNear() && guards.humanWariness() > nerve) return true;
        return EmptyNestBalance.raidTooRisky(allies, guards.defenders(), body.skills().cap(), nerve);
    }

    private boolean tooRisky(ShelterBlockEntity shelter) {
        if (Senses.sees(body, shelter.entrance(), null) && DenBarrier.sealed(shelter)) return true;
        int allies = visibleAllies(den), cap = body.skills().cap();
        var guards = readGuards(den, shelter);
        double nerve = EmptyNestBalance.raidNerve(body.life().personality().temperament().timid(), body.life().nutrition(), HUNGRY);
        if (guards.humanNear() && guards.humanWariness() > nerve) return true;
        return EmptyNestBalance.raidTooRisky(allies, guards.defenders(), cap, nerve);
    }

    boolean tick() {
        if (lootEaten) return celebrate();
        if (carryUntil != 0) return escape();
        if (!body.habitat().roaming() || body.life().nutrition() >= FULL) return end("full");
        long now = now();
        if (body.life().avoidsField(den)) return end("driven_off");
        if (!level().hasChunkAt(den)) return end("den_gone");
        if (targetKind != BanditMath.TargetKind.DEN_PILE) return tickOutdoor();
        if (!(level().getBlockEntity(den) instanceof ShelterBlockEntity shelter))
            return end("den_gone");
        if (waiting) {
            if (RaidCrew.watchOver(otherRaidLive(), now, routeUntil)) return end("crew_done");
            waitByDen(shelter);
            return true;
        }
        if (now >= routeUntil) return end("route_timeout");
        if (body.tickCount % 10 == 0) {
            rememberCrew();
            if (droppedFood()) return end("loose_food");
        }
        if (watchUntil != 0) return scoutTarget(shelter);
        if (rushAt != 0) {
            if (body.getNavigation() instanceof YukkuriGroundNavigation nav && nav.yielding()) {
                rushAt = Math.max(rushAt, now() + 10);
                return true;
            }
            SurfaceApproach.halt(body);
            face(Vec3.atCenterOf(shelter.entrance()));
            if (now < rushAt) return true;
            if (!sees(shelter)) return end("out_of_sight");
            if (Senses.sees(body, shelter.entrance(), null) && DenBarrier.sealed(shelter)) return end("sealed");
            rushAt = 0;
            GameplayLog.event(body, "settlement", "den raid approach den={} nutrition={}", den.toShortString(), body.life().nutrition());
        }
        if (bites >= MAX_BITES) return end("raided");
        var pile = shelter.pile();
        if (!seesPile(pile)) {
            if (snatch != null) return end("blocked");
            // A hidden store may have changed. Investigate the last sighting or the opening.
            var target = lastStand != null ? lastStand : Vec3.atBottomCenterOf(shelter.entrance());
            var route = SurfaceApproach.walkResult(body, target, null, 1.2);
            if (route == SurfaceApproach.Result.MOVING || route == SurfaceApproach.Result.WAITING) return true;
            return end("blocked");
        }
        if (pile.food() == 0) {
            if (!crew) return end("den_empty");
            // The scout already took the last portion: the crew stands by the den for its stand-off instead of calling it a defeat.
            waiting = true;
            GameplayLog.event(body, "settlement", "den raid crew wait den={} deadline={}", den.toShortString(), routeUntil);
            if (RaidCrew.watchOver(otherRaidLive(), now, routeUntil)) return end("crew_done");
            waitByDen(shelter);
            return true;
        }
        lastStand = pile.standPoint(body);
        var route = contact.approach(pile, 1.2);
        if (route == SurfaceApproach.Result.BLOCKED) return end("blocked");
        if (snatch != null) {
            if (body.motor().current() == snatch) return true;
            snatch = null;
            if (!snatchDone) return end("interrupted");
            if (route != SurfaceApproach.Result.ARRIVED) return end("blocked");
            snatchDone = false;
        } else {
            if (bites > 0 && now - lastBite < BITE_GAP) return true;
            if (route != SurfaceApproach.Result.ARRIVED) return true;
            long until = now + SNATCH_TICKS;
            var lunge = new Await(() -> {
                if (now() >= until) { snatchDone = true; return true; }
                return false;
            }, SNATCH_TICKS + 2, YukkuriAction.LUNGE_RAM.id());
            if (!body.motor().run(this, lunge)) return end("interrupted");
            snatch = lunge;
            return true;
        }
        if (!mouth().freeForExternalWork() || !body.life().canEat()) return end("serving_refused");
        int before = pile.food();
        var loot = pile.raid();
        if (loot.isEmpty()) return end("den_empty");
        if (body.life().nutrition() < HungerDrive.URGENT) {
            if (!body.life().beginMeal(loot, null, false)) {
                pile.returnFood(loot);
                return end("serving_refused");
            }
            bites++;
            lastBite = now;
            GameplayLog.event(body, "settlement", "den raid bite den={} item={} count={} bites={} stock={} -> {}",
                    den.toShortString(), loot.getItem(), loot.getCount(), bites, before, pile.food());
        } else {
            mouth().set(LOOT, loot);
            rally = rallySpot(shelter);
            carryUntil = now + 300;
            GameplayLog.event(body, "settlement", "den raid grab den={} stores taken item={} count={} holder={} stock={} -> {} rally={}",
                    den.toShortString(), loot.getItem(), loot.getCount(), LOOT, before, pile.food(), rally);
        }
        body.species().narrateTheft(SpeciesLife.witnessedTheft(body, pile.getBlockPos()));
        if (pile.food() == 0) failure("den_empty");
        PileTheft.report(level(), pile, body, before);
        return true;
    }

    private boolean tickOutdoor() {
        long now = now();
        if (now >= routeUntil) return end("route_timeout");
        if (body.tickCount % 10 == 0) {
            rememberCrew();
            if (droppedFood()) return end("loose_food");
        }
        if (watchUntil != 0) return scoutTarget(null);
        if (rushAt != 0) {
            if (body.getNavigation() instanceof YukkuriGroundNavigation nav && nav.yielding()) {
                rushAt = Math.max(rushAt, now() + 10);
                return true;
            }
            SurfaceApproach.halt(body);
            face(Vec3.atCenterOf(den));
            if (now < rushAt) return true;
            if (!perceivesSite(den)) return end("out_of_sight");
            if (blockedByFence(den)) return end("sealed");
            rushAt = 0;
            GameplayLog.event(body, "settlement", "den raid approach den={} kind={} nutrition={}",
                    den.toShortString(), targetKind, body.life().nutrition());
        }
        if (bites >= MAX_BITES) return end("raided");
        if (!targetHasFood()) return end("den_empty");
        var stand = targetKind == BanditMath.TargetKind.BOWL ? ItemContact.bowlStand(body, den) : null;
        Vec3 approachAt = stand != null ? stand.feet() : Vec3.atBottomCenterOf(den);
        var route = SurfaceApproach.walkResult(body, approachAt, null, 1.2);
        if (route == SurfaceApproach.Result.BLOCKED) return end("sealed");
        if (snatch != null) {
            if (body.motor().current() == snatch) return true;
            snatch = null;
            if (!snatchDone) return end("interrupted");
            if (route != SurfaceApproach.Result.ARRIVED) return end("blocked");
            snatchDone = false;
        } else {
            if (bites > 0 && now - lastBite < BITE_GAP) return true;
            if (route != SurfaceApproach.Result.ARRIVED) return true;
            long until = now + SNATCH_TICKS;
            var lunge = new Await(() -> {
                if (now() >= until) { snatchDone = true; return true; }
                return false;
            }, SNATCH_TICKS + 2, YukkuriAction.LUNGE_RAM.id());
            if (!body.motor().run(this, lunge)) return end("interrupted");
            snatch = lunge;
            return true;
        }
        if (!mouth().freeForExternalWork() || !body.life().canEat()) return end("serving_refused");
        ItemStack loot = takeOutdoorLoot();
        if (loot.isEmpty()) return end("den_empty");
        if (body.life().nutrition() < HungerDrive.URGENT) {
            if (!body.life().beginMeal(loot, null, false)) {
                returnOutdoorLoot(loot);
                return end("serving_refused");
            }
            bites++;
            lastBite = now;
            GameplayLog.event(body, "settlement", "den raid bite den={} kind={} item={} count={} bites={}",
                    den.toShortString(), targetKind, loot.getItem(), loot.getCount(), bites);
        } else {
            mouth().set(LOOT, loot);
            rally = rallySpotAway(den);
            carryUntil = now + 300;
            GameplayLog.event(body, "settlement", "den raid grab den={} kind={} item={} count={} holder={} rally={}",
                    den.toShortString(), targetKind, loot.getItem(), loot.getCount(), LOOT, rally);
        }
        notifyOutdoorTheft();
        return true;
    }

    private ItemStack takeOutdoorLoot() {
        if (targetKind == BanditMath.TargetKind.BOWL) {
            if (level().getBlockEntity(den) instanceof CareBlockEntity care && care.kind() == CareBlock.Kind.BOWL) {
                var taken = care.takeFood(body.life()::seeksFood);
                return taken.isEmpty() ? care.takeFood() : taken;
            }
            return ItemStack.EMPTY;
        }
        var kind = WildFood.kind(level().getBlockState(den));
        if (kind == null || !kind.field()) return ItemStack.EMPTY;
        return WildFood.take(level(), den, 1, body);
    }

    private void returnOutdoorLoot(ItemStack loot) {
        if (loot.isEmpty()) return;
        if (targetKind == BanditMath.TargetKind.BOWL && level().getBlockEntity(den) instanceof CareBlockEntity care) {
            for (int i = 0; i < care.getContainerSize(); i++) {
                if (care.getItem(i).isEmpty()) { care.setItem(i, loot); return; }
            }
        }
        body.spawnAtLocation(loot);
    }

    private void notifyOutdoorTheft() {
        var cue = targetKind == BanditMath.TargetKind.BOWL ? Cue.DEN_RAID : Cue.CROP_BITE;
        for (var w : Senses.witnesses(level(), Vec3.atCenterOf(den), den, cue, body)) {
            if (targetKind == BanditMath.TargetKind.BOWL) w.body().homeTerritory().noticeStand();
        }
        if (targetKind == BanditMath.TargetKind.FIELD) {
            HumanNpc.witnessedCropTheft(body, den);
        }
        body.species().narrateTheft(SpeciesLife.witnessedTheft(body, den));
    }

    private BlockPos rallySpotAway(BlockPos from) {
        int distance = 10 + (int) Math.round(6 * body.life().personality().temperament().timid());
        var away = body.position().subtract(Vec3.atCenterOf(from)).multiply(1, 0, 1);
        var dir = away.lengthSqr() > 0.01 ? away.normalize() : new Vec3(0, 0, 1);
        var out = BlockPos.containing(Vec3.atBottomCenterOf(from).add(dir.scale(distance)));
        for (int dy = 2; dy >= -2; dy--) {
            var spot = out.above(dy);
            if (body.life().dryStand(spot)) return spot;
        }
        return null;
    }

    /** Called by YukkuriDamage when any band member is struck or killed by an outsider. */
    static void memberStruck(YukkuriEntity victim, @Nullable LivingEntity attacker, float loss, boolean dead) {
        if (victim.level().isClientSide || loss <= 0f) return;
        var group = victim.settlement().group();
        if (group == null || group.kind != SettlementData.Kind.BANDITS) return;
        // Friendly scuffles/tussles inside the same band are not outside attacks.
        if (attacker instanceof YukkuriEntity peer && group.id.equals(peer.settlement().groupId())) return;
        if (!dead && loss < 0.5f) return;
        boolean isLeader = victim.getUUID().equals(group.leader);
        double threat = Math.clamp(0.32 + loss * 0.08 + (dead ? 0.35 : 0.0), 0.25, 1.0);
        if (victim.level() instanceof ServerLevel level) {
            SettlementData.get(level).reportThreat(group, victim.blockPosition(), level.getGameTime(), dead ? 4 : 2);
            if (!dead && victim.isAlive()) {
                victim.life().raid().applyBreakup(attacker, victim.blockPosition(), threat, false, true, "self_hit");
            }
            breakupBand(level, group, victim, attacker, victim.blockPosition(), threat, isLeader, true, dead ? "leader_or_member_killed" : "member_hit");
        }
    }

    /** Called by OperationLife when a player picks up / carries off a band member (especially the leader). */
    static void memberLifted(YukkuriEntity victim, Player player) {
        if (victim.level().isClientSide) return;
        var group = victim.settlement().group();
        if (group == null || group.kind != SettlementData.Kind.BANDITS) return;
        boolean isLeader = victim.getUUID().equals(group.leader);
        if (victim.level() instanceof ServerLevel level) {
            SettlementData.get(level).reportThreat(group, victim.blockPosition(), level.getGameTime(), isLeader ? 4 : 2);
            breakupBand(level, group, victim, player, victim.blockPosition(), isLeader ? 0.50 : 0.28, isLeader, true, isLeader ? "leader_lifted" : "member_lifted");
        }
    }

    /** Called when a player rings a bell, plays a note block, or scolds/shouts near a band. */
    static void heardThreat(ServerLevel level, Vec3 pos, @Nullable LivingEntity actor, double threatStrength, String cause) {
        var box = new AABB(pos, pos).inflate(22);
        var heard = level.getEntitiesOfClass(YukkuriEntity.class, box, y -> {
            if (!y.isAlive() || y.inert() || y.life().isSleeping()) return false;
            var group = y.settlement().group();
            return group != null && group.kind == SettlementData.Kind.BANDITS
                    && (Senses.hears(y, pos, null, Cue.THREAT_ALARM) || y.position().distanceToSqr(pos) <= 22 * 22);
        });
        for (var member : heard) {
            member.life().raid().applyBreakup(actor, BlockPos.containing(pos), threatStrength, false, false, cause);
        }
    }

    private static void breakupBand(ServerLevel level, SettlementData.Group group, YukkuriEntity subject,
                                    @Nullable LivingEntity actor, BlockPos site, double threatStrength,
                                    boolean isLeader, boolean countLoss, String cause) {
        var box = new AABB(site).inflate(24);
        for (var member : LoadedGroupMembers.query(level, group.id, box, y -> y.isAlive() && !y.inert())) {
            if (member == subject) continue;
            boolean perceives = Senses.sees(member, subject)
                    || Senses.hears(member, subject.getEyePosition(), null, Cue.THREAT_ALARM)
                    || Senses.hears(member, subject.getEyePosition(), null, Cue.BLOW);
            if (!perceives) continue;
            member.life().raid().applyBreakup(actor, site, threatStrength, isLeader, countLoss, cause);
        }
    }

    private void applyBreakup(@Nullable LivingEntity actor, BlockPos threatSite, double threatStrength,
                              boolean shockLeader, boolean countLoss, String cause) {
        if (countLoss) lossesSeen++;
        if (shockLeader) leaderShock = true;
        int allies = Math.max(0, visibleAllies(den != null ? den : body.blockPosition()) - 1);
        var choice = BanditMath.breakupDecision(new BanditMath.BreakupInputs(
                body.life().personality().boldness(),
                body.life().nutrition(),
                body.body().healthRatio(),
                allies,
                lossesSeen,
                leaderShock,
                threatStrength));
        var avoidPos = den != null ? den : threatSite;
        GameplayLog.event(body, "settlement",
                "bandit breakup cause={} choice={} leaderShock={} losses={} threat={} bold={} nutrition={} health={} site={}",
                cause, choice, leaderShock, lossesSeen, Math.round(threatStrength * 100) / 100.0,
                body.life().personality().boldness(), Math.round(body.life().nutrition()),
                Math.round(body.body().healthRatio() * 100) / 100.0, avoidPos.toShortString());
        if (choice == BanditMath.MemberChoice.HOLD) return;
        int avoidTicks = choice == BanditMath.MemberChoice.FLEE ? 1800 : 1200;
        body.life().interruptRaidForBreakup(cause, avoidPos, avoidTicks);
        var group = body.settlement().group();
        if (group != null && choice == BanditMath.MemberChoice.RETREAT) {
            SettlementTicker.moveCamp(body, group, avoidPos);
        }
        if (choice == BanditMath.MemberChoice.FLEE) {
            Performances.play(body, "fear.territory_yield", Facts.of("territory_yield_fear"));
            if (actor != null && actor.isAlive()) body.fleeFrom(actor);
        }
    }

    void breakupEnded(String reason) {
        if (den == null) return;
        GameplayLog.event(body, "settlement", "den raid ended den={} reason={} bites={} nutrition={}",
                den.toShortString(), reason, bites, body.life().nutrition());
    }

    private void face(Vec3 look) {
        SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), look));
        body.getLookControl().setLookAt(look.x, look.y, look.z);
    }

    /** Run straight out of the door, farther when more wary. An obstructed route ends with a meal here. */
    private BlockPos rallySpot(ShelterBlockEntity shelter) {
        int distance = 10 + (int) Math.round(6 * body.life().personality().temperament().timid());
        var out = shelter.entrance().relative(shelter.facing(), distance);
        for (int dy = 2; dy >= -2; dy--) {
            var spot = out.above(dy);
            if (body.life().dryStand(spot)) return spot;
        }
        return null;
    }

    private boolean escape() {
        if (mouth().purpose() != LOOT) return end("lost");
        String reason = now() >= carryUntil ? "timeout" : "blocked";
        if (now() < carryUntil && rally != null) {
            var result = SurfaceApproach.walkResult(body, Vec3.atBottomCenterOf(rally), null, 1.2);
            if (result == SurfaceApproach.Result.MOVING || result == SurfaceApproach.Result.WAITING) return true;
            if (result == SurfaceApproach.Result.ARRIVED) reason = "rally";
        }
        SurfaceApproach.halt(body);
        if (!body.life().avoidsField(den)) {
            if (reason.equals("rally")) {
                lastFailure = null;
                body.life().avoidField(den);
            }
            else failure(reason);
        }
        boolean eating = body.life().beginCarriedMeal(LOOT);
        GameplayLog.event(body, "settlement", "den raid escape reason={} den={} eating={} distance={}",
                reason, den, eating, Math.sqrt(body.blockPosition().distSqr(den)));
        if (eating) return true;
        mouth().releaseItems(LOOT, 20);
        return end("cannot_eat");
    }

    /** Out-puffed at the heap: the mouthful is put down where the thief stands (a real drop its keeper can pick up) and the thief
     *  runs, this den avoided and the camp moving on. A mouthful already put down for the stand-off is handed over in place; a
     *  world that refuses the drop leaves the thief holding it, and the defeat and the retreat still stand. */
    void repelled(YukkuriEntity keeper) {
        // Fleeing ends the raid by itself (Life.interrupt -> stop clears the den), so the site and the watching crew it sends
        // home are taken while the raid still knows them.
        var site = den;
        var watchers = crewSeeing();
        var dropped = setDown;
        setDown = null;
        if (dropped != null && dropped.isAlive()) dropped.setPickUpDelay(20);
        else dropped = mouth().releaseFirst(LOOT, 20);
        GameplayLog.event(body, "settlement", "den raid repelled den={} keeper={} dropped={}", site, keeper.getUUID(), dropped != null);
        if (dropped != null) keeper.habitat().lootReleased(dropped);
        carryUntil = 0;
        rally = null;
        failure("repelled");
        body.fleeFrom(keeper);
        // The crew that watched its own run for it; one that did not see the stand-off knows nothing of it.
        for (var mate : watchers) {
            mate.life().avoidField(site);
            mate.fleeFrom(keeper);
        }
    }

    /** The stand-off is won: the mouthful put down beside it is taken back into the free mouth, the escape clock starts over,
     *  the stand-off having used up the carry time, and the crew that watched gloats. If the put-down portion cannot be
     *  reclaimed (it is gone or the mouth is busy), the win still pays the raid: another real portion is taken from the den. */
    void held() {
        boolean holding = reclaimStandOff();
        if (!holding) holding = retakeFromDen();
        if (!holding) GameplayLog.event(body, "settlement", "den raid standoff empty den={} mouth={}", den, mouth().purpose());
        carryUntil = now() + 300;
        for (var mate : crewSeeing()) Performances.play(mate, "joy.bandit_raid_win", band(mate, mate.mind().pick("bandit_gloat", "mine")));
    }

    /** The stand-off opens: the stolen mouthful held between the lips is put down on supported ground beside the thief, still
     *  its own and untouchable until the verdict; the mouth is then free to puff. A world that refuses the drop leaves it in the mouth. */
    void standOff() {
        if (setDown != null || mouth().purpose() != LOOT) return;
        var drop = mouth().releaseFirst(LOOT, PROTECTED_DELAY);
        if (drop == null) {
            GameplayLog.event(body, "settlement", "den raid standoff setdown refused item={}", mouth().stack(LOOT).getItem());
            return;
        }
        setDown = drop;
        GameplayLog.event(body, "settlement", "den raid standoff setdown item={} count={} drop={} delay={} claimed={}",
                drop.getItem().getItem(), drop.getItem().getCount(), drop.getUUID(), PROTECTED_DELAY, body.getUUID());
    }

    /** The stand-off ended without a verdict: the mouthful put down is taken back into the free mouth, if it still lies there. */
    void standOffEnded() { reclaimStandOff(); }

    /** Reclaims the real drop put down for a stand-off in the same tick the mouth takes it; a drop already gone stays gone,
     *  and a drop refused while the mouth is busy becomes an ordinary free drop instead of staying locked. */
    private boolean reclaimStandOff() {
        if (setDown == null) return false;
        var drop = setDown;
        setDown = null;
        if (!drop.isAlive()) {
            GameplayLog.event(body, "settlement", "den raid standoff reclaim missed drop={} reason=gone", drop.getUUID());
            return false;
        }
        if (mouth().purpose() != null || !mouth().freeForExternalWork()) {
            drop.setPickUpDelay(20);
            GameplayLog.event(body, "settlement", "den raid standoff reclaim refused drop={} mouth={}", drop.getUUID(), mouth().purpose());
            return false;
        }
        var stack = drop.getItem().copy();
        drop.discard();
        mouth().set(LOOT, stack);
        GameplayLog.event(body, "settlement", "den raid standoff reclaim item={} count={} drop={}", stack.getItem(), stack.getCount(), drop.getUUID());
        return true;
    }

    /** A won stand-off whose put-down portion could not be reclaimed still takes food: the next real portion from the den pile. */
    private boolean retakeFromDen() {
        if (!mouth().freeForExternalWork() || !(level().getBlockEntity(den) instanceof ShelterBlockEntity shelter)) return false;
        var pile = shelter.pile();
        int before = pile.food();
        var loot = pile.raid();
        if (loot.isEmpty()) return false;
        mouth().set(LOOT, loot);
        GameplayLog.event(body, "settlement", "den raid standoff retake den={} item={} count={} stock={} -> {}",
                den.toShortString(), loot.getItem(), loot.getCount(), before, pile.food());
        return true;
    }

    private List<YukkuriEntity> crewSeeing() {
        return level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(2 * GANG),
                y -> y != body && y.isAlive() && sameGroup(y) && Senses.sees(y, body));
    }

    void mealFinished() { lootEaten = carryUntil != 0; }

    private boolean celebrate() {
        if (victory != null) return victory.equals(body.reactionMoment());
        // Sprint recovery owns the resting body until it catches its breath.
        if (body.species().catchingBreath()) return true;
        boolean shown = Performances.play(body, "joy.bandit_raid_win", band(body.mind().pick("bandit_gloat", "mine")));
        GameplayLog.event(body, "settlement", "den raid eaten den={} shown={}", den, shown);
        if (shown) victory = body.reactionMoment();
        return shown;
    }

    private Facts band(String event) { return band(body, event); }

    private static Facts band(YukkuriEntity member, String event) { return Facts.of(event).band(bandRole(member)); }

    /** The presentation band of a bandit: the settlement's own leader, any other bold member, or the rest. */
    private static String bandRole(YukkuriEntity member) {
        var group = member.settlement().group();
        if (group != null && member.getUUID().equals(group.leader)) return "boss";
        return member.life().personality().temperament().is(Gate.BOLDISH) ? "bold" : "";
    }

    private void cancelSnatch(String why) {
        snatchDone = false;
        if (snatch == null) return;
        body.motor().cancel(this, why);
        snatch = null;
    }

    /** The crew waits at the two stands flanking the den mouth, facing the entrance and the stand-off inside. */
    private void waitByDen(ShelterBlockEntity shelter) {
        var entrance = shelter.entrance();
        var facing = shelter.facing();
        var side = facing.getClockWise();
        boolean left = (body.getUUID().getLeastSignificantBits() & 1L) == 0;
        var stand = entrance.relative(facing, 1).relative(left ? side : side.getOpposite(), 1);
        var route = SurfaceApproach.walkResult(body, Vec3.atBottomCenterOf(stand), null, 1.2);
        if (route == SurfaceApproach.Result.MOVING || route == SurfaceApproach.Result.WAITING) return;
        SurfaceApproach.halt(body);
        face(Vec3.atCenterOf(entrance));
    }

    /** Another member of the band is still on this raid (the scout in its stand-off, escape or meal). */
    private boolean otherRaidLive() {
        var group = body.settlement().group();
        if (group == null) return false;
        return !level().getEntitiesOfClass(YukkuriEntity.class, new AABB(den).inflate(SIGHT),
                y -> y != body && y.isAlive() && group.id.equals(y.settlement().groupId())
                        && den.equals(y.life().raidDen()) && !y.life().waitingOnRaid()).isEmpty();
    }

    /** A keeper's warning only drives a raider off when it is really outmatched: the keeper's puff is clearly bigger than the
     *  thief's own (crew included), or the visible defenders outnumber the thief and the crew it sees backing it. A bandit that
     *  is not outmatched ignores the warning and keeps raiding. Returns true when the caller must not start the threat flight. */
    boolean drivenOff(YukkuriEntity guard) {
        var prize = ContestPrizes.denFood(den);
        int crew = Math.min(prize.backing(body, guard), ContestOdds.CREW_CAP);
        int defenders = visibleDefenders();
        int guardCap = guard == null ? 0 : Contest.puffCap(guard, body, prize);
        int thiefCap = guard == null ? 0 : Contest.puffCap(body, guard, prize);
        boolean outmatched = guard == null || RaidCrew.outmatched(guardCap > thiefCap, defenders, crew, body.skills().cap());
        GameplayLog.event(body, "settlement", "den raid warning den={} guard={} outmatched={} puff={}/{} defenders={} crew={} cap={}",
                den.toShortString(), guard == null ? "none" : guard.getUUID(), outmatched, guardCap, thiefCap, defenders, crew, body.skills().cap());
        if (!outmatched) return true;
        if (!body.life().avoidsField(den)) failure("driven_off");
        return carryUntil != 0;
    }

    /** Living adult yukkuri of the den seen by the thief now that stand as its defenders: owners, or bodies inside it. */
    private int visibleDefenders() {
        if (!(level().getBlockEntity(den) instanceof ShelterBlockEntity shelter)) return 0;
        var group = body.settlement().groupId();
        return level().getEntitiesOfClass(YukkuriEntity.class, new AABB(den).inflate(SIGHT, 4, SIGHT),
                y -> y != body && y.isAlive() && y.family().adult()
                        && (group == null || !group.equals(y.settlement().groupId()))
                        && (shelter.owns(y.getUUID()) || shelter.holds(y))
                        && Senses.sees(body, y)).size();
    }

    private void failure(String reason) {
        // A second defeat here costs three scold spells. Several thieves can lose the same camp only once.
        // One visit counts one defeat: the same raid that empties the heap and is then repelled does not extend its own spell.
        int avoid = !failed && den.equals(lastFailure) ? 3600 : 1200;
        failed = true;
        lastFailure = den;
        body.life().avoidField(den, avoid);
        GameplayLog.event(body, "settlement", "den raid failure den={} reason={} avoid={}", den, reason, avoid);
        var group = body.settlement().group();
        if (group != null && group.center.equals(camp)) SettlementTicker.moveCamp(body, group, den);
    }

    private boolean end(String reason) {
        GameplayLog.event(body, "settlement", "den raid ended den={} reason={} bites={} nutrition={}",
                den.toShortString(), reason, bites, body.life().nutrition());
        if (!body.life().avoidsField(den)) {
            if (reason.equals("blocked") || reason.equals("sealed") || reason.equals("den_empty") || reason.equals("route_timeout") || reason.equals("risk"))
                failure(reason);
            else {
                if (bites > 0) lastFailure = null;
                if (!reason.equals("loose_food") && !reason.equals("full")) body.life().avoidField(den);
            }
        }
        return false;
    }

    void stop() {
        if (den == null) return;
        if (setDown != null) {
            if (setDown.isAlive()) setDown.setPickUpDelay(20);
            setDown = null;
        }
        cancelSnatch("den_raid_stopped");
        lootEaten = false;
        lastStand = null;
        rally = null;
        targetKind = BanditMath.TargetKind.DEN_PILE;
        crew = waiting = false;
        crewSeen.clear();
        signal = victory = null;
        watchUntil = rushAt = carryUntil = rallyUntil = rustleAt = 0;
        lossesSeen = 0;
        leaderShock = false;
        SurfaceApproach.stopWalking(body);
        den = null;
    }

    void save(CompoundTag tag) {
        if (lastFailure != null) tag.putLong("LastFailedDen", lastFailure.asLong());
        if (carryUntil == 0 || mouth().purpose() != LOOT) return;
        var escape = new CompoundTag();
        escape.putLong("Den", den.asLong());
        escape.putLong("Camp", camp.asLong());
        if (targetKind != BanditMath.TargetKind.DEN_PILE) escape.putString("TargetKind", targetKind.name());
        if (rally != null) escape.putLong("Rally", rally.asLong());
        escape.putLong("Remaining", carryUntil - now());
        tag.put("RaidEscape", escape);
    }

    boolean load(CompoundTag tag) {
        lastFailure = tag.contains("LastFailedDen") ? BlockPos.of(tag.getLong("LastFailedDen")) : null;
        if (!tag.contains("RaidEscape")) return false;
        var escape = tag.getCompound("RaidEscape");
        den = BlockPos.of(escape.getLong("Den"));
        camp = BlockPos.of(escape.getLong("Camp"));
        targetKind = escape.contains("TargetKind") ? BanditMath.TargetKind.valueOf(escape.getString("TargetKind")) : BanditMath.TargetKind.DEN_PILE;
        rally = escape.contains("Rally") ? BlockPos.of(escape.getLong("Rally")) : null;
        carryUntil = now() + escape.getLong("Remaining");
        return true;
    }

    private MouthOccupancy mouth() { return body.component(YukkuriComponents.MOUTH); }
    @Override public String ownerId() { return "den_raid"; }

    private ServerLevel level() { return (ServerLevel) body.level(); }
    private long now() { return level().getGameTime(); }
}
