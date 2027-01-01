package io.github.longshou.mcyukkuri.entity;

import io.github.longshou.mcyukkuri.family.RemainsStem;
import io.github.longshou.mcyukkuri.body.BodyFood;
import io.github.longshou.mcyukkuri.body.BodyHit;
import io.github.longshou.mcyukkuri.body.BodyWound;
import io.github.longshou.mcyukkuri.body.HurtResult;
import io.github.longshou.mcyukkuri.body.InjuryModel;
import io.github.longshou.mcyukkuri.entity.component.Interrupt;
import io.github.longshou.mcyukkuri.entity.component.InterruptContext;
import io.github.longshou.mcyukkuri.entity.component.InterruptPhase;
import io.github.longshou.mcyukkuri.event.HomeClaim;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.headwear.ShellHitGeometry;
import io.github.longshou.mcyukkuri.headwear.ShellLife;
import io.github.longshou.mcyukkuri.life.HotFloorEscape;
import io.github.longshou.mcyukkuri.life.YukkuriLife;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.social.GroupInteractionGoal;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.damagesource.DamageContainer;

/** One synchronous hurt/death transaction owner; public entity overrides delegate once. */
final class YukkuriDamage {
    private final YukkuriEntity owner;
    YukkuriDamage(YukkuriEntity owner) { this.owner = owner; }
    private boolean deathRecorded;
    private boolean discardCleanupStarted;
    private boolean sukkiriExhaustion, noRemains;
    private int exhaustionDamageDepth;
    private Transaction current;

    private static final class Transaction {
        final BodyHit hit;
        HurtResult result;
        Transaction(BodyHit hit) { this.hit = hit; }
    }

    void markSukkiriExhaustion() { sukkiriExhaustion = true; }
    HurtResult hurtInBoutResult(DamageSource source,float amount) { return apply(source,amount,BodyHit.Kind.BOUT); }
    boolean hurtInBout(DamageSource source,float amount) { return hurtInBoutResult(source,amount).accepted(); }
    boolean hurtInternal(DamageSource source,float amount) { return apply(source,amount,BodyHit.Kind.INTERNAL).accepted(); }
    boolean hurtTerminal(DamageSource source,float amount) { return apply(source,amount,BodyHit.Kind.TERMINAL).accepted(); }
    BodyFood.Bite hurtBite(DamageSource source,float amount) { return apply(source,amount,BodyHit.Kind.BITE).food(); }
    HurtResult hurtBiteWoundResult(DamageSource source,float amount) { return apply(source,amount,BodyHit.Kind.BITE_WOUND); }
    boolean hurtBiteWound(DamageSource source,float amount) { return hurtBiteWoundResult(source,amount).accepted(); }
    boolean hurtBlow(DamageSource source,float amount) { return apply(source,amount,BodyHit.Kind.BLOW).accepted(); }
    boolean hurt(DamageSource source,float amount) {
        var res=apply(source,amount,BodyHit.Kind.ATTACK);
        return ShellLife.hurtReturnForVanilla(res.accepted(),res.shell(),source.getDirectEntity() instanceof AbstractArrow);
    }
    BodyWound hurtForAttachment(DamageSource source,float amount) { return apply(source,amount,BodyHit.Kind.ATTACHMENT).wound(); }

    private HurtResult settle(Transaction transaction,boolean accepted) {
        if(transaction.result==null) {
            float loss=Math.max(0,transaction.hit.healthBefore()-owner.getHealth());
            transaction.result=owner.body().onHurt(transaction.hit,accepted,loss);
        }
        return transaction.result;
    }

    private HurtResult apply(DamageSource source,float amount,BodyHit.Kind kind) {
        if(!Float.isFinite(amount)||amount<=0)return HurtResult.REJECTED;
        // A melee swing at a stiff body is chiselling (InteractionDispatch#chisel); only a sweep of another target reaches here, and the shell takes nothing from it.
        if(owner.coldStiff()&&source.is(DamageTypes.PLAYER_ATTACK)&&source.getDirectEntity() instanceof Player)return HurtResult.REJECTED;
        // A body kept still for the scene start cannot step off a hot block, so the floor does not burn it until the hold ends.
        if(InjuryModel.underfoot(source)&&owner.getTags().contains(SceneHold.TAG))return HurtResult.REJECTED;
        exhaustionDamageDepth++;
        Transaction previous=current;
        try {
            if(owner.level().isClientSide||owner.body()==null)
                return new HurtResult(owner.hurtBase(source,amount),0,null,BodyFood.Bite.EMPTY);
            boolean onShell=false;
            if(ShellLife.shellTakesBlow(owner.shellRetraction().hasShell(),owner.headwear().waterborne(),
                    owner.operations().settlingBodyStrike(),owner.shellRetraction().isDirectionalBlow(source,kind))) {
                var shellHit=owner.shellRetraction().hitTest(source);
                if(shellHit.target()==ShellHitGeometry.Target.SHELL) {
                    if(owner.isInvulnerableTo(source)||owner.isDeadOrDying())return HurtResult.REJECTED;
                    var incoming=new DamageContainer(source,amount);
                    if(CommonHooks.onEntityIncomingDamage(owner,incoming))return HurtResult.REJECTED;
                    amount=incoming.getNewDamage();
                    if(!Float.isFinite(amount)||amount<=0)return HurtResult.REJECTED;
                    var attacker=source.getEntity() instanceof LivingEntity other&&other!=owner?other:null;
                    if(!owner.headwear().damageShell(amount,attacker,shellHit.point(),shellHit.normal(),source))return HurtResult.REJECTED;
                    if(attacker!=null&&!source.is(DamageTypeTags.NO_ANGER))owner.setLastHurtByMob(attacker);
                    if(attacker!=null&&!owner.operations().pinned()) {
                        owner.knockback(Math.min(.35,.16+amount*.04),attacker.getX()-owner.getX(),attacker.getZ()-owner.getZ());
                        owner.hurtMarked=true;
                    }
                    if(owner.life().hasAccessory())owner.shellRetraction().shakeAndRetract(amount,owner.headwear().damage());
                    onShell=true;
                }
            }
            Transaction transaction;
            boolean accepted;
            if(onShell) {
                transaction=new Transaction(new BodyHit(kind,source,owner.getHealth(),amount,null,false,false,owner.body().dying()));
                transaction.result=HurtResult.SHELL;
                accepted=true;
            } else {
                transaction=new Transaction(owner.body().prepareHurt(source,amount,kind));
                if(kind==BodyHit.Kind.ATTACHMENT&&(transaction.hit.strike()==null||!transaction.hit.strike().aimed()||!owner.body().canAnchorTool()))
                    return HurtResult.REJECTED;
                current=transaction;
                accepted=owner.hurtBase(source,amount);
            }
            if(!onShell && accepted && HotFloorEscape.triggeredBy(source) && !owner.coldStiff() && !owner.inert())
                owner.life().hotFloor().burned();
            boolean physicalHit=accepted&&transaction.hit.physical()&&!YukkuriLife.isWaterDamage(source);
            boolean notify=physicalHit&&owner.isAlive();
            // One activation spike for the impact, including a knock that leaves no wound.
            if (notify) owner.mind().startle();
            // A bout blow belongs to the bout: it still hurts and shows, but it must not tear down the fighters' running goals,
            // which is the contest that delivers it (the contest itself decides when the loser has had enough).
            boolean breaks=notify&&kind!=BodyHit.Kind.BOUT;
            var interruption=InterruptContext.hurt(source);
            if(breaks) {
                var attacker = source.getEntity() instanceof LivingEntity other && other != owner ? other : null;
                owner.life().wakeForStrike(attacker, amount, owner.getMaxHealth());
                owner.interrupt(interruption,InterruptPhase.BEFORE_INJURY);
            }
            var result=settle(transaction,accepted);
            if(result.loss()>0&&YukkuriLife.isWaterDamage(source))
                GameplayLog.event(owner,"water","damage cause={} health={} -> {} loss={}",
                        source.type().msgId(),transaction.hit.healthBefore(),owner.getHealth(),result.loss());
            // A body pressed into a block (suffocation) leaves no wound; its health loss is still a real injury.
            if(result.loss()>0&&source.is(DamageTypes.IN_WALL))
                GameplayLog.limited(owner,"body","in_wall",200,"in wall damage health={} -> {} loss={}",
                        transaction.hit.healthBefore(),owner.getHealth(),result.loss());
            if(result.loss()>0&&!YukkuriLife.isWaterDamage(source)&&!source.is(DamageTypes.IN_WALL))
                GameplayLog.limited(owner,"body","accepted_damage."+source.type().msgId(),200,
                        "accepted damage cause={} health={} -> {} loss={}{}", () -> new Object[]{
                            source.type().msgId(),transaction.hit.healthBefore(),owner.getHealth(),result.loss(),
                            source.is(DamageTypes.STARVE)&&owner.body().stemDepleting()?" stem_depletion=true":""});
            if(notify&&owner.isAlive()) {
                if(result.loss()>0)owner.headwear().struck(source,result.loss(),result.part());
                if(breaks) owner.interrupt(interruption,InterruptPhase.AFTER_STATUS_HURT);
                // One draw per accepted hit on a carrying parent: it may shake one young loose (ParentCarry#struck).
                owner.family().carry().struck(result.loss());
                owner.operations().damaged(source);
                owner.settlement().attackedBy(source,false);
                if(breaks) owner.interrupt(interruption,InterruptPhase.AFTER_ATTACK_NOTIFICATIONS);
            }
            // Every hit by something (an attacker, a projectile, a falling thing) or a blow, bite or bout shows its face at once (E12); burns and the like do not; a fall that hurts does.
            if(notify&&owner.isAlive()&&!owner.body().dying()&&!owner.life().dazedFromStrike()&&kind!=BodyHit.Kind.ATTACHMENT&&(source.getDirectEntity()!=null||kind==BodyHit.Kind.BLOW
                    ||kind==BodyHit.Kind.BITE||kind==BodyHit.Kind.BITE_WOUND||kind==BodyHit.Kind.BOUT||source.is(DamageTypeTags.IS_FALL)&&result.loss()>0))
            {
                int span=owner.struckBeat(ShellLife.marksWound(onShell,result.loss(),owner.operations().settlingFlick()));
                GameplayLog.limited(owner,"body","struck_beat",10,"struck beat cause={} kind={} loss={} span={}",source.type().msgId(),kind,result.loss(),span);
            }
            if(physicalHit && kind!=BodyHit.Kind.BOUT && kind!=BodyHit.Kind.ATTACHMENT)
                owner.status().reactions().threat().struck(source, result.loss(), kind, "hurt");
            // After KinWitness.struck runs inside threat().struck so a kin responder is skipped here.
            if(notify&&owner.isAlive()&&kind!=BodyHit.Kind.BOUT&&source.getEntity() instanceof YukkuriEntity attacker)
                GroupInteractionGoal.witnessedAttack(owner,attacker,result.loss());
            if(notify&&result.loss()>0&&source.getEntity() instanceof LivingEntity attackerLiving)
                YukkuriLife.memberStruck(owner,attackerLiving,result.loss(),!owner.isAlive());
            // After the stance exists: the claim follows the reaction chosen for this blow.
            if(notify&&owner.isAlive()&&source.getEntity() instanceof Player attackerPlayer)HomeClaim.attacked(owner,attackerPlayer);
            return result;
        } finally {
            current=previous;
            if(--exhaustionDamageDepth==0)sukkiriExhaustion=false;
        }
    }
    /** The death of a body that leaves no corpse (BodyLife#died): everything it carried falls to the ground and the rest of the death is the ordinary one. */
    void dieWithoutRemains(DamageSource source) {
        noRemains = true;
        try { die(source); } finally { noRemains = false; }
    }
    void die(DamageSource source) {
        if (!owner.level().isClientSide) {
            var interruption = InterruptContext.death(source, false, false);
            owner.interrupt(interruption, InterruptPhase.DEATH_PREPARE);
            if(!deathRecorded&&current!=null)settle(current,true);
            if(!deathRecorded)owner.settlement().attackedBy(source,true);
            owner.interrupt(interruption, InterruptPhase.DEATH_CLEANUP);
            if(!deathRecorded) {
                boolean stemDepletion=source.is(DamageTypes.STARVE)&&owner.body().stemDepleting();
                boolean sukkiriExhaustion=this.sukkiriExhaustion;
                deathRecorded = true;
                owner.family().releaseSurvivingStalks(source);
                owner.interrupt(InterruptContext.death(source, stemDepletion, sukkiriExhaustion, RemainsStem.captureAll(owner), noRemains), InterruptPhase.DEATH_ONCE);
            }
            owner.interrupt(interruption, InterruptPhase.DEATH_FINISH);
        }
        owner.dieBase(source);
    }
    void remove(Entity.RemovalReason reason) {
        if (!owner.level().isClientSide && !owner.isRemoved()) owner.pet().abandonBroodExchange();
        if (!owner.level().isClientSide && !owner.isRemoved() && (reason == Entity.RemovalReason.UNLOADED_TO_CHUNK
                || reason == Entity.RemovalReason.UNLOADED_WITH_PLAYER || reason == Entity.RemovalReason.CHANGED_DIMENSION)) {
            owner.family().interruptCourtship();
            owner.agitation().interruptContact();
        }
        // Capture registers custody before discard. Unload, dimension transfer and KILLED are not this path.
        if (reason == Entity.RemovalReason.DISCARDED && !owner.isRemoved() && !discardCleanupStarted
                && owner.level() instanceof ServerLevel server && !YukkuriWorldData.get(server).isCaptured(owner.getUUID())) {
            discardCleanupStarted = true;
            owner.interrupt(Interrupt.REMOVED);
        }
        owner.removeBase(reason);
    }
    void cancelRemovedBrood() {
        // Same ledger cancellation as playground clearing; detached broods are excluded by family.broods().
        // Cancel marks only unborn children LOST. It does not record a death or create/drop remains.
        var data = FamilyData.get((ServerLevel) owner.level());
        for (var brood : owner.family().broods()) data.cancel(brood, owner, "body_died");
    }
    boolean repeatHitIgnored(DamageSource source,float amount){return owner.invulnerableTime>10&&!source.is(DamageTypeTags.BYPASSES_COOLDOWN)&&amount<=owner.lastHurtValue();}
    void saveDeathRecorded(CompoundTag tag) { tag.putBoolean("FamilyDeathRecorded", deathRecorded); }
    void loadDeathRecorded(CompoundTag tag) { deathRecorded = tag.getBoolean("FamilyDeathRecorded"); }
    void resetLoadedExhaustion() { sukkiriExhaustion = false; }
}
