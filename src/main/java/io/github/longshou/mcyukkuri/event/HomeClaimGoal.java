package io.github.longshou.mcyukkuri.event;

import javax.annotation.Nullable;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.NeedDesire;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.action.Bash;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.PaneOpening;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.motor.geom.Effort;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.settlement.Grazing;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.Tags;

/** Keeps a claimant near its claimed site (or retreating), eats claimed crops when hungry, and offers visible home upgrades. */
public final class HomeClaimGoal extends DriveGoal implements MotorOwner {
    private final YukkuriEntity entity;
    private BlockPos crop, pendingCrop, pendingOccupation;
    private PaneOpening opening, pendingPane;
    private boolean homing;
    private int elapsed, cropLook;
    private long lookAt, paneAt, cropAt;
    private UUID consideredClaim;
    // Keep the choice through interruptions; only a real refusal or failed route declines the pane.
    private final Map<BlockPos,Boolean> paneChoices = new HashMap<>();
    private Action action;
    private boolean active;
    @Override public String ownerId() { return Behaviors.HOME_CLAIM_RETURN; }
    @Override public boolean active() { return active; }
    private final GoTo.Travel travel = new GoTo.Travel();
    public HomeClaimGoal(YukkuriEntity entity) { super(entity); this.entity=entity; setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK)); }
    /** Read the already selected crop/return route; a long-lived claim alone never owns a pose. */
    @Nullable public String activity() {
        if (entity.life().mealTicks() > 0) return entity.life().activity();
        if (opening != null) return Behaviors.HOME_CLAIM_RETURN;
        if (crop != null) return Behaviors.HOME_CLAIM_FORAGE;
        if (!homing) return null;
        var claim = HomeClaim.of(entity);
        if (claim == null || !HomeClaim.away(entity, claim, true)) return null;
        if (claim.stage != HomeClaimData.Stage.RETREAT) return Behaviors.HOME_CLAIM_RETURN;
        return entity.status().reactions().threat().flight().cornered(null) ? Behaviors.THREAT_HIDE : Behaviors.HOME_CLAIM_RETREAT;
    }

    /** Passive clock look: records visible home-upgrade, pane and crop candidates; offers only read them. */
    public void look() {
        if (entity.level().isClientSide || !entity.isAlive()) return;
        long now = entity.level().getGameTime();
        var claim = HomeClaim.of(entity);
        if (claim == null) {
            pendingPane = null; pendingCrop = null;
            if (!HomeClaim.eligible(entity)) return;
            if (now >= lookAt) { lookAt = now + 40; pendingOccupation = HomeClaim.occupationCandidate(entity); }
            return;
        }
        pendingOccupation = null;
        if (!claim.id.equals(consideredClaim)) { consideredClaim = claim.id; paneChoices.clear(); pendingPane = null; pendingCrop = null; }
        if (!HomeClaim.mayAct(entity)) return;
        if (!claim.occupation && opening == null && now >= paneAt && !entity.motor().heldByOther(ownerId())
                && Bash.permission(entity, Bash.Scope.CLAIM).ok()) {
            paneAt = now + 40;
            boolean entering = claim.stage == HomeClaimData.Stage.GATHER && !entity.life().reachable(claim.site.pos(), false);
            boolean exiting = claim.stage == HomeClaimData.Stage.ENCLOSED || claim.stage == HomeClaimData.Stage.COLLAPSING;
            pendingPane = null;
            if (entering || exiting) {
                for (var candidate : PaneOpening.find(entity, claim.site.pos(), exiting, entering)) {
                    if (Boolean.FALSE.equals(paneChoices.get(candidate.pane()))) continue;
                    pendingPane = candidate;
                    break;
                }
            }
        }
        if (crop == null && now >= cropAt) { cropAt = now + 40; pendingCrop = HomeClaim.findCrop(entity, claim); }
    }

    @Override protected boolean eligible() {
        if (entity.level().isClientSide || entity.pet().care().walk().towed()) return false;
        return HomeClaim.of(entity) != null ? HomeClaim.mayAct(entity) : HomeClaim.eligible(entity);
    }

    @Override protected List<Desire> wants() {
        var claim = HomeClaim.of(entity);
        if (claim == null) {
            var occ = pendingOccupation;
            if (occ == null) return List.of();
            double want = NeedDesire.homeOccupy(entity.life().nutrition(), entity.life().energy(),
                    entity.level().isNight() || entity.level().isRaining(),
                    entity.life().home() != null || entity.habitat().shelter() != null);
            return List.of(Desire.offer("home_claim", "occupy", occ, want, 0, Tier.ORDINARY,
                    () -> List.of(occ, entity.blockPosition()), () -> "occupy@" + occ));
        }
        var claimId = claim.id;
        var stage = claim.stage;
        if (active) {
            if (!stillValid()) return List.of();
            String intent = opening != null ? "pane" : crop != null ? "crop" : "return";
            Object key = opening != null ? opening.pane() : crop != null ? crop : claim.site.pos();
            return List.of(Desire.offer("home_claim", intent, key, opening != null ? 70 : crop != null ? 56 : 66, 0,
                    stage == HomeClaimData.Stage.RETREAT && homing ? Tier.URGENT : Tier.ORDINARY,
                    () -> List.of(claimId, stage, key, entity.blockPosition()), () -> intent + "@" + key));
        }
        var out = new java.util.ArrayList<Desire>(3);
        var paneCandidate = pendingPane;
        if (paneCandidate != null && !Boolean.FALSE.equals(paneChoices.get(paneCandidate.pane()))) {
            var pane = paneCandidate.pane();
            out.add(Desire.offer("home_claim", "pane", pane, 70, 0, Tier.ORDINARY,
                    () -> List.of(claimId, pane, entity.blockPosition()), () -> "pane@" + pane));
        }
        if (HomeClaim.away(entity, claim, false) && HomeClaim.walkable(entity, claim, travel)) {
            var site = claim.site.pos();
            out.add(Desire.offer("home_claim", "return", site, 66, 0,
                    stage == HomeClaimData.Stage.RETREAT ? Tier.URGENT : Tier.ORDINARY,
                    () -> List.of(claimId, stage, site, entity.blockPosition()), () -> "return@" + site));
        }
        var cropCandidate = pendingCrop;
        if (cropCandidate != null && Grazing.cropAt(entity, cropCandidate))
            out.add(Desire.offer("home_claim", "crop", cropCandidate, 56, 0, Tier.ORDINARY,
                    () -> List.of(claimId, cropCandidate, entity.blockPosition()), () -> "crop@" + cropCandidate));
        return out;
    }

    @Override public boolean refusesWhenDeclined() { return true; }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        String intent = offer.desire().intentId();
        if ("occupy".equals(intent)) {
            var site = pendingOccupation;
            pendingOccupation = null;
            if (site == null || !HomeClaim.beginOccupation(entity, site)) return false;
            active = true; homing = true; crop = null; opening = null; action = null; elapsed = 0; cropLook = 0;
            return true;
        }
        var claim = HomeClaim.of(entity);
        if (claim == null || !HomeClaim.mayAct(entity)) return false;
        switch (intent) {
            case "pane" -> {
                var candidate = pendingPane;
                pendingPane = null;
                if (candidate == null) return false;
                Boolean previous = paneChoices.get(candidate.pane());
                if (Boolean.FALSE.equals(previous)) return false;
                var permission = Bash.allowed(entity, candidate.pane(), Bash.Scope.CLAIM);
                double chance = Effort.bashChance(entity.life().personality().boldness(), BodyAbility.bashPower(entity),
                        entity.level().getBlockState(candidate.pane()).getDestroySpeed(entity.level(), candidate.pane()));
                boolean chosen = permission.ok() && (Boolean.TRUE.equals(previous) || entity.getRandom().nextDouble() < chance);
                paneChoices.put(candidate.pane(), chosen);
                GameplayLog.event(entity, "home", "pane choice block={} chosen={} chance={} reason={} resumed={}",
                        candidate.pane(), chosen, chance, permission.detail(), Boolean.TRUE.equals(previous));
                if (!chosen) return false;
                opening = candidate; crop = null; homing = false; action = null; active = true;
                return true;
            }
            case "return" -> {
                if (!HomeClaim.away(entity, claim, false) || !HomeClaim.walkable(entity, claim, travel)) return false;
                homing = true; crop = null; opening = null; action = null; active = true;
                return true;
            }
            case "crop" -> {
                var chosen = pendingCrop;
                pendingCrop = null;
                if (chosen == null || !Grazing.cropAt(entity, chosen)) return false;
                crop = chosen; homing = false; opening = null; action = null; elapsed = 0; cropLook = 0; active = true;
                return true;
            }
            default -> { return false; }
        }
    }

    @Override public boolean stillValid() {
        var claim = HomeClaim.of(entity);
        if (!active || claim == null || !HomeClaim.mayAct(entity)) return false;
        if (opening != null) return claim.stage != HomeClaimData.Stage.RETREAT;
        if (crop != null) return claim.stage != HomeClaimData.Stage.RETREAT && elapsed < 300 && Grazing.cropAt(entity, crop);
        return HomeClaim.away(entity, claim, homing) && HomeClaim.walkable(entity, claim, travel);
    }

    @Override public Commitment commitment() { return opening != null ? Commitment.HARD : active ? Commitment.SOFT : Commitment.NONE; }

    @Override public ExecutorGate.Step advance() {
        step();
        return stillValid() ? ExecutorGate.Step.RUNNING : ExecutorGate.Step.DONE;
    }

    private void step() {
        var claim=HomeClaim.of(entity);
        if (claim==null) return;
        if (opening!=null) { paneTick(); return; }
        if (crop==null) { if (!HomeClaim.step(entity,claim,travel)) active=false; return; }
        elapsed++;
        if (Grazing.reachesCrop(entity,crop)) {
            travel.stop();
            entity.getNavigation().stop();
            entity.getLookControl().setLookAt(crop.getX()+.5, crop.getY()+.25, crop.getZ()+.5);
            if (++cropLook >= 20) { Grazing.biteCrop(entity,crop); crop=null; cropAt=entity.level().getGameTime()+20; }
        } else {
            cropLook = 0;
            BlockPos goal = crop;
            var result = travel.tick("claim_crop", entity, Vec3.atBottomCenterOf(goal), 1,
                    entity.level().getGameTime() + 200, () -> Grazing.reachesCrop(entity, goal));
            if (result == IntentRunner.Result.EXHAUSTED || result == IntentRunner.Result.LOST) { crop=null; travel.stop(); cropAt=entity.level().getGameTime()+60; }
        }
    }
    private void paneTick() {
        if (action!=null && entity.motor().current()==action) return;
        Action next;
        if (action==null) next=Walk.stand(opening.stand(),1);
        else if (!(entity.motor().last() instanceof Outcome.Done)) { endPane(entity.motor().last()); return; }
        else if (action instanceof Walk) {
            if (!entity.level().getBlockState(opening.pane()).is(Tags.Blocks.GLASS_PANES)) {
                opening=null; return;
            }
            next=new Face(Bash.squareYaw(entity,opening.pane()));
        } else if (action instanceof Face) next=new Bash(opening.pane(),
                HomeClaim.of(entity).panes.computeIfAbsent(opening.pane(),ignored -> new Bash.Damage(0,0)),
                HomeClaim.of(entity).paneDisplayId(opening.pane()),Bash.Scope.CLAIM);
        else {
            next=new Walk(Vec3.atBottomCenterOf(opening.beyond()));
        }
        action=next;
        if (!entity.motor().run(this,next)) endPane(entity.motor().refusal());
    }
    @Override public void finished(Action completed, Outcome outcome) {
        if (completed instanceof Bash bash && outcome instanceof Outcome.Done
                && !entity.level().getBlockState(bash.pane()).is(Tags.Blocks.GLASS_PANES))
            GameplayLog.event(entity,"home","pane opened block={} hits={} actor={}",bash.pane(),bash.hits(),entity.getUUID());
    }
    private void endPane(Outcome outcome) {
        if (outcome!=null && !(outcome instanceof Outcome.Interrupted) && !(outcome instanceof Outcome.Done)) {
            paneChoices.put(opening.pane(),false);
            GameplayLog.event(entity,"home","pane declined block={} outcome={}",opening.pane(),outcome);
        }
        opening=null;
    }
    @Override public void end(String reason) {
        entity.motor().cancel(this,"home_claim_stopped");
        if (opening!=null && action!=null) endPane(entity.motor().last());
        travel.stop();
        entity.status().reactions().threat().flight().forgetRoute();
        active=false; opening=null; action=null; crop=null; cropLook=0; homing=false; entity.getNavigation().stop();
    }
}
