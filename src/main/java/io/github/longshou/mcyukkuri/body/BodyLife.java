package io.github.longshou.mcyukkuri.body;

import io.github.longshou.mcyukkuri.dialogue.ReactionSpeech;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.family.RemainsStem;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import net.minecraft.world.damagesource.DamageTypes;
import io.github.longshou.mcyukkuri.random.ModRandom;

import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.cognition.SkillMath;
import io.github.longshou.mcyukkuri.entity.RemainsEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.JunkHeadwear;
import io.github.longshou.mcyukkuri.life.Consumables;
import io.github.longshou.mcyukkuri.life.Facilities;
import io.github.longshou.mcyukkuri.life.GlassSight;
import io.github.longshou.mcyukkuri.life.PlacedDollEntity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.pose.SqueezeDeform;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.interaction.OperationLife;
import io.github.longshou.mcyukkuri.motor.action.Pin;
import io.github.longshou.mcyukkuri.status.PunishmentReaction;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import io.github.longshou.mcyukkuri.settlement.ShelterBlockEntity;
import io.github.longshou.mcyukkuri.social.GroupInteractionGoal;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Marks;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.phys.Vec3;

/** Vanilla health is the sole live-body resource; wounds and the one-time death snapshot belong here. */
public final class BodyLife {
    private static final int MAX_WOUNDS=8;
    private final YukkuriEntity entity;
    private int wound,ticks;
    private int mold,moldExposure,moldContact,noticedMoldTier;
    private int burns,hairLoss;
    private final ArrayList<BodyWound> wounds=new ArrayList<>();
    private List<SqueezeMarks.Mark> squeezeMarks=List.of(),sentSqueezeMarks=List.of();
    private float keptGrip,keptClamp,sentKeptGrip,sentKeptClamp,squeezeCheekFill,sentCheekFill,squeezeStruggle,sentStruggle,squeezeMouthSmear,sentMouthSmear;
    private int squeezeStruggleFlags,sentStruggleFlags;
    private int releaseCursor;
    private boolean settled;
    private float deathFood = -1;
    /** Filling the body still held when non-attrition damage took it to the weak line; -1 while it is above it. */
    private float entryFood = -1;
    private long lastWitness = Long.MIN_VALUE;
    private long lastBurnAt = -1;
    private Boolean observedWeak;
    /** Core damage is irreversible; an intact core no longer supplies a second life bar. */
    private boolean coreHurt;
    /** Sole damage persists until orange-juice treatment; footScorch accumulates sole burns. */
    private boolean footBurned;
    private int footScorch,toxin,moldSpread;
    /** Ticks left of the short dying state after the core is hurt (0 = not dying); see startDying. */
    private int dying;
    private String dyingCause="";
    /** Internal cause of the death in progress (old age, mould damage ...): read once by the remains snapshot, never saved. */
    private static final String LEAK="leak";
    private static final int FLASH_COOLDOWN_TICKS=30;
    public static final net.minecraft.resources.ResourceKey<net.minecraft.world.damagesource.DamageType> INTERNAL_LOSS=
            net.minecraft.resources.ResourceKey.create(Registries.DAMAGE_TYPE,MCYukkuri.id("internal_loss"));
    /** Continuous internal losses (leak, squeeze vomit, mold, burn, throttled squeeze) take health without hurt flash or sound. */
    public static boolean isSilentLoss(DamageSource source){return source.typeHolder().is(INTERNAL_LOSS);}
    private long lastHurtFlashTick=Long.MIN_VALUE/4;
    private String terminalCause="",internalDamageCause="";
    private DamageSource dyingSource;
    private String lastCoreImpact = "none";
    public String lastCoreImpact(){return lastCoreImpact;}
    /** Length of the dying state: long enough for a last look and line, short enough not to be a second life. */
    public static final int DYING_TICKS=80;
    /** Called once when a body starts dying (cause: poison, mold, non_yukkuri, core_front, ...). The last-words package hooks in here. */
    public interface DyingListener{void dying(YukkuriEntity entity,String cause,int ticks);}
    public static final List<DyingListener> DYING_LISTENERS=new CopyOnWriteArrayList<>();
    public static final float WEAK_HEALTH_RATIO = .3f;
    /** Poison load (bitter, spicy, toxic food): 1-4 is bearable, 5+ makes it sick, 9+ reaches the core. */
    public static final int SICK_TOXIN=5,LETHAL_TOXIN=9;
    /** Mould stages: 1-2 early, 3-5 middle (the remover still cures both), 6-7 late (one dose sets it back to early), 8 terminal. */
    public static final int MOLD_TERMINAL=8,MOLD_CURABLE=5,MOLD_LATE_RESET=2;
    private static final ResourceLocation MOBILITY=MCYukkuri.id("body_mobility");
    public BodyLife(YukkuriEntity entity){this.entity=entity;}
    public float healthRatio(){return Math.clamp(entity.getHealth()/Math.max(1,entity.getMaxHealth()),0,1);}
    /**
     * House bodies use their life stage for maximum health.  Keep the live-health fraction when a save is read or a
     * body grows, so the one health resource continues to drive weakness, food and remains consistently.
     */
    public void syncStageHealth(){
        if(entity.level().isClientSide||!entity.profile().houseBody()||!entity.isAlive())return;
        var health=entity.getAttribute(Attributes.MAX_HEALTH);if(health==null)return;
        float maximum=switch(entity.family().stage()){
            case BABY -> BodyConstants.HOUSE_BABY_HEALTH;
            case JUVENILE -> BodyConstants.HOUSE_JUVENILE_HEALTH;
            case ADULT -> BodyConstants.HOUSE_ADULT_HEALTH;
        };
        if(Math.abs(health.getBaseValue()-maximum)<.0001)return;
        float ratio=healthRatio();
        health.setBaseValue(maximum);
        // A live entity must remain live through a stage/save migration; vanilla will perform the next real death transaction.
        entity.setHealth(Math.max(.01f,Math.min(entity.getMaxHealth(),ratio*entity.getMaxHealth())));
        // Health and its MAX_HEALTH attribute have vanilla synchronization.  Body slots did not change here.
        updateMobility();
    }
    /** Legacy readout scale, derived from health; never stored or separately replenished. */
    public int filling(){return Math.round(healthRatio()*BodyConstants.MAX_FILLING);}
    public float remainsFood(){return Math.max(0,deathFood);}
    /**
     * A non-attrition hit that kills without the dying state (a blow, a bite, or internal leak/toxin/mould/burn/spice damage) leaves
     * the body as it was when it crossed the weak line, like {@link #startDying} freezing the balance at the threshold: the crossing
     * hit counts at most the weak-line filling (a swallowed bite counts what it left). Later swallowed bites and leaks come off it, the
     * killing hit's own loss included ({@link TraumaFood}); healing past the line resets it.
     */
    private void trackTraumaFood(BodyHit hit,float loss){
        float max=Math.max(1,entity.getMaxHealth());
        float before=hit.healthBefore()/max,after=Math.max(0,entity.getHealth())/max;
        boolean bite=hit.kind()==BodyHit.Kind.BITE;
        float taken=bite||LEAK.equals(internalDamageCause)?BodyFood.live(entity,loss).portions():0;
        entryFood=TraumaFood.next(entryFood,BodyFood.capacity(entity),before,after,bite,taken,WEAK_HEALTH_RATIO);
        if(entity.getHealth()<=0&&entryFood>=0)deathFood=entryFood;
    }
    private void freezeFood(){if(deathFood<0)deathFood=TraumaFood.freeze(entryFood,BodyFood.capacity(entity),healthRatio());}
    public BodyCondition condition() {
        return new BodyCondition(wound, burns, mold, filling(), weak(), dying(), sick(), footBurned);
    }
    public int wound(){return wound;}
    public int painSeverity() { return BodyCondition.painSeverity(wound, burns); }
    public int mold(){return mold;}
    public int burns(){return burns;}
    public boolean remembersBurn(){
        return burns>0||lastBurnAt>=0&&entity.level().getGameTime()-lastBurnAt<2*YukkuriWorldData.GAME_DAY;
    }
    /** Derived readout, never a second thermal state. House bodies select grade-three art independently of health loss. */
    public String thermalState(){
        int sole=wounds.stream().filter(w->w.kind()==WoundKind.SCORCH&&w.shape()==WoundShape.SOLE_BURN).mapToInt(BodyWound::severity).max().orElse(0);
        int whole=wounds.stream().filter(w->w.kind()==WoundKind.SCORCH&&w.shape()==WoundShape.WHOLE_BURN).mapToInt(BodyWound::severity).max().orElse(0);
        return "sole="+sole+" whole="+whole+" visibleSole="+(sole>0&&entity.profile().houseBody()?3:sole)
                +" visibleWhole="+(whole>0&&entity.profile().houseBody()?3:whole)+" footScorch="+footScorch+" footBurned="+footBurned;
    }
    public int hairLoss(){return hairLoss;}
    public boolean coreIntact(){return !coreHurt;}
    public boolean dying(){return dying>0;}
    public int dyingTicks(){return dying;}
    public String dyingCause(){return dyingCause;}
    /** The visible core opening derives from the same health and skin state as rendering. */
    public boolean coreExposed(){return !wounds.isEmpty()&&BodySigns.coreWound(WoundSurface.get(entity.subspecies().assetId()),wounds,!coreIntact(),healthRatio())!=null;}
    public String coreSite(){
        if(wounds.isEmpty())return "none";
        var mesh=WoundSurface.get(entity.subspecies().assetId());
        var core=BodySigns.coreWound(mesh,wounds,!coreIntact(),healthRatio());
        if(core==null)return "none";
        var opening=BodyCavity.opening(mesh,core);
        return "wound="+core.id()+" shape="+core.shape().id()+" triangle="+core.triangle()+" u="+core.u()+" v="+core.v()
                +" openingWorld="+WoundPlacement.outlet(entity,core)+" openingHalfAxesModel="+opening.radiusU+","+opening.radiusV
                +" coreWorld="+BodyCavity.coreWorld(entity,opening)+" coreHalfAxesModel="
                +BodyCavity.profile().coreRadius()[0]*opening.span.x+","+BodyCavity.profile().coreRadius()[1]*opening.span.y+","+BodyCavity.profile().coreRadius()[2]*opening.span.z;
    }
    /** Regions that have a deep wound; precise core hits use the unobstructed source ray and central mesh. */
    public List<BodyPart> deepParts(){if(wounds.isEmpty())return List.of();var mesh=WoundSurface.get(entity.subspecies().assetId());return wounds.stream().filter(w->mesh.valid(w)&&
            BodySigns.deep(w)).map(w->BodyPart.of(mesh,w)).distinct().toList();}
    /** Lasting states drawn on the skin (synced): mould stage, baked sole, broken core, dying. */
    public int signs(){return BodySigns.pack(mold,footBurned,coreHurt,dying>0) | (faceMarks ? BodySigns.FACE_MARKS : 0);}
    private boolean faceMarks;
    public boolean faceMarks(){return faceMarks;}
    public void faceMarks(boolean value){faceMarks=value;entity.syncBody();entity.syncMarks(Marks.write(entity.status().marks().visible()));}
    public boolean footBurned(){return footBurned;}
    public int toxin(){return toxin;}
    /** Physiological thresholds derive from the one live health value. */
    public boolean sick(){return toxin>=SICK_TOXIN;}
    public boolean weak(){return entity.isAlive()&&healthRatio()<=WEAK_HEALTH_RATIO;}
    public int openWoundSeverity() {
        int severity = 0;
        for (var wound : wounds) if (BodySigns.open(wound)) severity = Math.max(severity, wound.severity());
        return severity;
    }
    /** After a gush the filling left at the mouth runs over the chin for the last {@code STAIN_RUN_TICKS} of {@code STAIN_TICKS}, then dries away. */
    private static final int STAIN_TICKS=34,STAIN_RUN_TICKS=22,STAIN_DRY_TICKS=1200,STAIN_WASH_TICKS=60,STAIN_RAIN_TICKS=500;
    private int stainRun;
    public List<BodyWound> wounds(){return List.copyOf(wounds);}
    public List<SqueezeMarks.Mark> squeezeMarks(){return squeezeMarks;}
    public float keptGrip(){return keptGrip;}
    public float keptClamp(){return keptClamp;}
    public float squeezeCheekFill(){return squeezeCheekFill;}
    public float squeezeStruggle(){return squeezeStruggle;}
    public int squeezeStruggleFlags(){return squeezeStruggleFlags;}
    public float squeezeMouthSmear(){return squeezeMouthSmear;}
    public void setSqueezeCheekFill(float fill){
        float next=Float.isFinite(fill)?Math.clamp(fill,0f,1f):0f;
        if(SqueezeMarks.cheekFillBucket(next)!=SqueezeMarks.cheekFillBucket(squeezeCheekFill)){
            squeezeCheekFill=next;
            syncSqueezeMarksNow();
        }else squeezeCheekFill=next;
    }
    public void setSqueezeStruggle(float intensity,int flags){
        float next=Float.isFinite(intensity)?Math.clamp(intensity,0f,1f):0f;
        int nextFlags=next>0.02f?flags:0;
        if(io.github.longshou.mcyukkuri.pose.SqueezeStruggle.intensityBucket(next)!=io.github.longshou.mcyukkuri.pose.SqueezeStruggle.intensityBucket(squeezeStruggle)
                ||nextFlags!=squeezeStruggleFlags){
            squeezeStruggle=next;squeezeStruggleFlags=nextFlags;
            syncSqueezeMarksNow();
        }else{squeezeStruggle=next;squeezeStruggleFlags=nextFlags;}
    }
    public float keptDeformTotal(){return Math.min(SqueezeMarks.MAX_KEPT,keptGrip+keptClamp);}
    /** Adds kept squeeze deformation along {@code mode}, strictly bounded by active {@code DENT/BLUNT} wounds. */
    public void addKeptSqueeze(SqueezeDeform.Mode mode,float delta){
        if(entity.level().isClientSide||!entity.isAlive()||settled||delta<=0f)return;
        if(mode==SqueezeDeform.Mode.GRIP)keptGrip=Math.min(SqueezeMarks.MAX_KEPT,keptGrip+delta);
        else keptClamp=Math.min(SqueezeMarks.MAX_KEPT,keptClamp+delta);
        enforceKeptWoundBound();
        updateMobility();
    }
    private void enforceKeptWoundBound(){
        if(dying>0&&"squeeze".equals(dyingCause))return;
        float cap=SqueezeMarks.maxKeptForWounds(wounds);
        if(cap<=0f){keptGrip=0f;keptClamp=0f;return;}
        float total=keptGrip+keptClamp;
        if(total>cap){float scale=cap/total;keptGrip*=scale;keptClamp*=scale;}
    }
    public void syncSqueezeMarksNow(){
        if(entity.level().isClientSide)return;
        boolean marksChanged=SqueezeMarks.visualChanged(squeezeMarks,sentSqueezeMarks);
        boolean keptChanged=SqueezeMarks.keptVisualChanged(keptGrip,keptClamp,sentKeptGrip,sentKeptClamp);
        boolean cheekChanged=SqueezeMarks.cheekFillBucket(squeezeCheekFill)!=SqueezeMarks.cheekFillBucket(sentCheekFill);
        boolean struggleChanged=io.github.longshou.mcyukkuri.pose.SqueezeStruggle.intensityBucket(squeezeStruggle)
                !=io.github.longshou.mcyukkuri.pose.SqueezeStruggle.intensityBucket(sentStruggle)||squeezeStruggleFlags!=sentStruggleFlags;
        boolean smearChanged=Math.round(squeezeMouthSmear*10f)!=Math.round(sentMouthSmear*10f);
        if(!marksChanged&&!keptChanged&&!cheekChanged&&!struggleChanged&&!smearChanged)return;
        entity.syncSqueezeMarks(SqueezeMarksTags.write(squeezeMarks,keptGrip,keptClamp,squeezeCheekFill,squeezeStruggle,squeezeStruggleFlags,squeezeMouthSmear));
        sentSqueezeMarks=List.copyOf(squeezeMarks);
        sentKeptGrip=keptGrip;sentKeptClamp=keptClamp;sentCheekFill=squeezeCheekFill;
        sentStruggle=squeezeStruggle;sentStruggleFlags=squeezeStruggleFlags;sentMouthSmear=squeezeMouthSmear;
        if(keptChanged)entity.refreshDimensions();
    }
    /** Applies one tick of hand pressure at {@code site}; returns whether cumulative strain triggered a {@code DENT/BLUNT} bruise. */
    public SqueezeMarks.StepResult pressSqueezeSite(BodyWound.Site site,float force,float softness){
        if(entity.level().isClientSide||!entity.isAlive()||settled)return new SqueezeMarks.StepResult(squeezeMarks,false,site,force);
        var mesh=WoundSurface.get(entity.subspecies().assetId());
        boolean covered=false;
        if(mesh.valid(site))for(var w:wounds){
            if(w.kind()!=WoundKind.DENT||w.shape()!=WoundShape.BLUNT||!mesh.valid(w))continue;
            float r=Math.max(SqueezeMarks.WOUND_COVER_RADIUS_SQ,(1.6f*w.size())*(1.6f*w.size()));
            if(mesh.anchor(w).distanceSquared(mesh.anchor(site.triangle(),site.u(),site.v()))<=r){covered=true;break;}
        }
        var result=SqueezeMarks.press(mesh,squeezeMarks,site,force,softness,ModRandom.identity(entity.getRandom()),covered);
        squeezeMarks=result.marks();
        return result;
    }
    /**
     * Opens a new grade-1 deformation-derived skin {@code TEAR/CUT} crack at {@code site} (or deepens the nearest squeeze crack
     * one grade up to 3; it keeps the direction it split in), deals real {@code loss} damage attributed to {@code source}, and emits species-colour filling when open.
     */
    public BodyWound openOrDeepenSqueezeTear(BodyWound.Site site,float crackAngle,float loss,DamageSource source){
        if(entity.level().isClientSide||!entity.isAlive()||settled||site==null)return null;
        var mesh=WoundSurface.get(entity.subspecies().assetId());
        if(!mesh.valid(site))return null;
        var pos=mesh.anchor(site.triangle(),site.u(),site.v());
        float matchSq=(2.0f*(SqueezeMarks.frameFor(mesh).halfWidth()/SqueezeDeform.REF_W));
        matchSq*=matchSq;
        int match=-1;float best=matchSq;
        for(int i=0;i<wounds.size();i++){
            var old=wounds.get(i);
            if(!old.squeezeCrack()||!mesh.valid(old))continue;
            float d=mesh.anchor(old).distanceSquared(pos);
            if(d<best){best=d;match=i;}
        }
        BodyWound placed;
        if(match>=0){
            var old=wounds.get(match);
            int nextSev=Math.min(3,old.severity()+1);
            placed=old.withSeverity(nextSev);
            wounds.set(match,placed);
            refreshWounds();
        }else{
            placed=new BodyWound(ModRandom.identity(entity.getRandom()),WoundKind.TEAR,site.triangle(),site.u(),site.v(),
                    1,entity.profile().portionScale(),0,0,1,WoundShape.CUT,BodyWound.minPoints(1),crackAngle);
            insertWound(placed);
            for(var w:wounds)if(w.id().equals(placed.id())){placed=w;break;}
        }
        if(loss>0)damage(source!=null?source:entity.damageSources().generic(),loss,"squeeze");
        if(BodySigns.open(placed))emitWound("hit",Math.max(0.5f,loss),placed);
        else if(!entity.profile().houseBody())BodyEffects.emit(entity,"crumb",.08f,WoundPlacement.outlet(entity,placed),WoundPlacement.outward(entity,placed));
        entity.syncBody();
        return placed;
    }
    /** Squeezes filling directly out of any open squeeze {@code TEAR} cracks while hand pressure holds. */
    public float emitSqueezeLeak(float force,DamageSource source){
        if(entity.level().isClientSide||!entity.isAlive()||settled||force<=0f)return 0f;
        var open=wounds.stream().filter(w->w.squeezeCrack()&&BodySigns.open(w)).toList();
        if(open.isEmpty())return 0f;
        float total=0f;for(var w:open)total+=w.leakLoss();
        if(total<=0f)return 0f;
        float before=entity.getHealth();
        damage(source!=null?source:entity.damageSources().generic(),Math.min(0.45f,total*0.45f*Math.max(0.35f,force)),LEAK);
        float loss=Math.max(0f,before-entity.getHealth());
        if(loss>0f){
            for(var cut:open)emitWound("leak",loss*cut.leakLoss()/total,cut);
            GameplayLog.limited(entity,"body","squeeze_leak",60,"squeeze crack leak outlets={} health={} -> {} loss={}",
                    open.size(),before,entity.getHealth(),loss);
        }
        return loss;
    }
    private void clearCoveredSqueezeMarks(WoundSurface mesh){
        if(squeezeMarks.isEmpty())return;
        var filtered=SqueezeMarks.visibleWithoutWounds(mesh,squeezeMarks,wounds);
        if(filtered!=squeezeMarks){squeezeMarks=filtered;syncSqueezeMarksNow();}
    }
    public boolean hasWound(UUID id){return wounds.stream().anyMatch(wound->wound.id().equals(id));}
    public boolean canAnchorTool(){return !dying()&&wounds.size()<MAX_WOUNDS;}
    private void refreshWounds(){wound=Math.min(8,wounds.stream().filter(w->injury(w)&&w.kind()!=WoundKind.SCORCH).mapToInt(BodyWound::severity).sum());burns=
            Math.min(8,wounds.stream().filter(w->w.kind()==WoundKind.SCORCH).mapToInt(BodyWound::severity).sum());
        enforceKeptWoundBound();syncSqueezeMarksNow();entity.syncBody();}
    public boolean cutHair(int parts,Player player){
        int cut=(parts&7)&~hairLoss;
        if(!shaveBy(parts,"player"))return false;
        ItemContact.shearFeedback(entity,player,WoundPlacement.shearContact(entity,cut));
        entity.life().personality().confiscated(player.getUUID());return true;
    }
    /** The player-free commit of a cut: the hair comes off, the body is frightened and shows it. {@code by} names the cutter in the log. */
    public boolean shaveBy(int parts,String by){
        parts&=7;int cut=parts&~hairLoss;if(cut==0||entity.level().isClientSide||!entity.isAlive())return false;
        hairLoss|=cut;entity.syncBody();entity.mind().felt(EmotionEvent.FRIGHTENED);
        Performances.play(entity, "fear.hair_cut", Facts.of("hair_cut_fear"));
        GameplayLog.event(entity,"body","hair_cut by={} mask={}",by,cut);return true;
    }
    /** Older wound lists may contain surface marks; those are not injuries. */
    private static boolean injury(BodyWound w){return w.kind().injury();}
    public static boolean savedInjury(CompoundTag tag) {
        return tag.getBoolean("CoreHurt") || tag.getBoolean("FootBurned") || tag.getInt("FootScorch") > 0
                || tag.getInt("Wound") > 0 || tag.getInt("Burns") > 0 || WoundTags.read(tag).stream().anyMatch(BodyLife::injury);
    }
    private static boolean severe(BodyWound w){return injury(w)&&w.severity()>=3;}
    public boolean needsPhysicalRestoration() {
        return footBurned || footScorch > 0 || entity.getHealth() < entity.getMaxHealth()
                || wounds.stream().anyMatch(BodyLife::injury);
    }

    /** Orange juice treats every skin injury, deep ones included; sole damage is mended too and scars heed only flour paste. */
    public static boolean juiceTreats(BodyWound w){return injury(w);}
    /** A body carrying a wound orange juice treats; a healthy one carries none. */
    public boolean hasJuiceTreatableWound(){return wounds.stream().anyMatch(BodyLife::juiceTreats);}
    /** Orange juice heals every injury grade and sole damage; existing scars are repaired with flour paste. */
    public boolean restorePhysical() { return restorePhysical(null); }
    public boolean restorePhysical(Entity healer) {
        if(!treatmentAllowed() || !needsPhysicalRestoration())return false;
        if(!entity.operations().releasePinForTreatment())return false;
        int cleared=wounds.size();boolean mended=footBurned||footScorch>0;
        float before=entity.getHealth();
        for(var healed:List.copyOf(wounds))if(juiceTreats(healed))entity.status().marks().healed(healed);
        wounds.removeIf(BodyLife::juiceTreats);
        cleared-=wounds.size();
        squeezeMarks=List.of();keptGrip=0f;keptClamp=0f;squeezeCheekFill=0f;squeezeStruggle=0f;squeezeStruggleFlags=0;squeezeMouthSmear=0f;stainRun=0;syncSqueezeMarksNow();
        entity.setHealth(entity.getMaxHealth());mendFoot();refreshWounds();
        int scars=entity.status().marks().scarCount()+(int)wounds.stream().filter(w->w.kind()==WoundKind.SCAR).count();
        GameplayLog.event(entity,"body","orange juice cleared {} wound(s){}; health {}/{} (before {}); scars remaining {}",
                cleared,mended?" and mended the sole":"",entity.getHealth(),entity.getMaxHealth(),before,scars);
        entity.mind().felt(EmotionEvent.TREATED);Performances.play(entity, "joy.healed_light", Facts.of("treated_wound").to(healer));return true;
    }
    /** Remove healed scars without changing open wounds, health or dirt, including scars in old wound lists. */
    public boolean repairScars(){ return repairScars(null); }
    public boolean repairScars(Entity healer){
        if(!treatmentAllowed())return false;
        var marks=entity.status().marks();
        if(marks.scarCount()==0&&wounds.stream().noneMatch(w->w.kind()==WoundKind.SCAR))return false;
        int legacy=(int)wounds.stream().filter(w->w.kind()==WoundKind.SCAR).count();
        int cleared=marks.scarCount()+legacy;marks.clearScars();wounds.removeIf(w->w.kind()==WoundKind.SCAR);
        GameplayLog.event(entity,"body","flour paste cleared {} scar(s) (legacy {}); wounds remaining {}; health {}/{}",
                cleared,legacy,wounds.size(),entity.getHealth(),entity.getMaxHealth());
        refreshWounds();entity.mind().felt(EmotionEvent.TREATED); Performances.play(entity, "joy.healed_light", Facts.of("treated_scar").to(healer));return true;
    }
    /**
     * Mould is a death sentence once it has gone deep (komicolle 11518802). The remover cures the early and middle stages in one
     * dose; a late stage is set back to early (a second dose then cures it); the terminal stage cannot be treated.
     */
    public boolean removeMold() { return removeMold(null); }
    public boolean removeMold(Entity healer) {
        if(!treatmentAllowed()||mold==0||mold>=MOLD_TERMINAL)return false;
        int before=mold;
        moldContact=0;
        if(mold<=MOLD_CURABLE){
            mold=moldExposure=moldSpread=noticedMoldTier=0;
            entity.moldExile().kept();
            entity.skills().practise(Ability.MOLD_LORE, SkillMath.pointsForGrade(1, Ability.MOLD_LORE.graded), "cured");
            entity.mind().felt(EmotionEvent.TREATED); Performances.play(entity, "joy.healed_light", Facts.of("treated_mold").to(healer));
        }
        else{mold=MOLD_LATE_RESET;moldSpread=0;Performances.play(entity, "sad.mold_partial_relief", Facts.of("mold_partial_relief").to(healer));} // partial relief: thanks, not a blow's pain
        entity.syncBody();GameplayLog.event(entity,"body","mold remover changed stage {} -> {}",before,mold);return true;
    }
    public void setMold(int level){mold=Math.clamp(level,0,MOLD_TERMINAL);moldSpread=0;entity.syncBody();}
    /** A hurt core cannot be treated: the dying state runs its course. */
    private boolean treatmentAllowed(){return treatmentBlockReason().equals("none");}
    /** Read-only explanation shared by treatment and explicit player-operation logs. */
    public String treatmentBlockReason(){
        if(entity.level().isClientSide)return "client";
        if(!entity.isAlive())return "dead";
        if(dying!=0)return "dying";
        if(coreHurt)return "core_hurt";
        if(entity.isPanicking())return "panicking";
        if(entity.isInWaterOrBubble())return "in_water";
        if(entity.isOnFire())return "on_fire";
        return "none";
    }
    /** Spice hurts only when the poison load is already high; a bearable dose just stings (komicolle 11518847). */
    public void irritated(){
        if(toxin<SICK_TOXIN)return;
        vomit();
        entity.hurtInternal(new DamageSource(entity.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(Consumables.SPICE_DAMAGE)),1);
    }
    /** Bitter, spicy or poisonous food: a little is endured, a lot makes the body sick, a great deal reaches the core. */
    public void poisoned(int dose){
        if(entity.level().isClientSide||!entity.isAlive()||settled||dose<=0)return;
        int before=toxin;toxin=Math.min(12,toxin+dose);
        GameplayLog.event(entity,"body","poison dose {}; toxin {} -> {}; sick {}",dose,before,toxin,sick());
        if(toxin>=LETHAL_TOXIN){damageCore("poison");return;}
        if(toxin>=SICK_TOXIN){vomit();damage(1,"toxin");entity.mind().felt(EmotionEvent.BITTER_TASTE); Performances.play(entity, "sad.poisoned", Facts.of("bitter_poison"));}
        else { entity.mind().felt(EmotionEvent.BITTER_TASTE); Performances.play(entity, "fear.bitter_startle", Facts.of("bitter")); }
    }
    public void setToxin(int value){toxin=Math.clamp(value,0,12);}
    /** Deprecated scenario scale: write health, never an independent filling field. */
    public void setFilling(int value){
        if(settled||!entity.isAlive()||dying())return;
        entity.setHealth(Math.max(1,Math.clamp(value,0,BodyConstants.MAX_FILLING)*entity.getMaxHealth()/BodyConstants.MAX_FILLING));
        updateMobility();entity.syncBody();
    }
    /** Vomiting is a short visible event and a capped energy cost, not another health debit. */
    public boolean vomit(){
        if(entity.level().isClientSide||!entity.isAlive()||settled)return false;
        float energyBefore=entity.life().energy();
        entity.life().spendEnergy(Math.min(2,entity.life().energy()));
        BodyEffects.emit(entity,"vomit",1,MouthPlacement.position(entity));
        witnessInjury(false,null,0f);
        GameplayLog.limited(entity,"body","vomit",200,"vomited energy={} -> {} toxin={}",energyBefore,entity.life().energy(),toxin);
        return true;
    }
    /**
     * Forces filling out of the mouth under pressure: spends energy, deducts real health/filling units, and emits the matching
     * conserved mouth filling gush (species palette + ground trace) along the entity's look direction.
     */
    public float vomit(float fillingLoss,DamageSource source,String reason){
        if(entity.level().isClientSide||!entity.isAlive()||settled||fillingLoss<=0f)return 0f;
        float energyBefore=entity.life().energy();
        entity.life().spendEnergy(Math.min(2,entity.life().energy()));
        float before=entity.getHealth();
        damage(source!=null?source:entity.damageSources().generic(),fillingLoss,reason==null?"vomit":reason);
        float lost=Math.max(0f,before-entity.getHealth());
        if(lost>0f){
            String effectReason="squeeze_vomit".equals(reason)?"squeeze_vomit":"vomit";
            if("squeeze_vomit".equals(reason))stainRun=STAIN_TICKS;
            BodyEffects.emit(entity,effectReason,lost,MouthPlacement.position(entity),entity.getLookAngle());
            witnessInjury(false,source==null?null:source.getEntity(),lost);
            syncSqueezeMarksNow();
            GameplayLog.event(entity,"body","squeeze_vomit loss={} health={} -> {} energy={} -> {} reason={}",
                    lost,before,entity.getHealth(),energyBefore,entity.life().energy(),reason);
        }
        return lost;
    }
    /**
     * The centre filling is hurt: fatal after a short dying state ({@link #DYING_TICKS}). Poison, terminal mould, the non-yukkuri
     * syndrome and a blow that reaches the middle all end here. Repeated calls while dying do nothing.
     */
    public void damageCore(String cause){
        if(entity.level().isClientSide||!entity.isAlive()||settled||dying>0)return;
        startDying(null,cause==null?"core":cause);
    }
    private void startDying(DamageSource source,String cause){
        if(dying>0||settled||!entity.isAlive())return;
        freezeFood();
        coreHurt=true;dying=DYING_TICKS;dyingCause=cause;dyingSource=source;
        entity.life().interrupt();entity.getNavigation().stop();
        entity.mind().senseStimulus(1.0f, 0.95f, false, "dying", "dying", 2400L);
        updateMobility();entity.syncBody();
        GameplayLog.event(entity,"body","core hurt ({}), dying for {} ticks; health {}/{}",cause,DYING_TICKS,entity.getHealth(),entity.getMaxHealth());
        // Last words to kin (or an offering) replace the plain "want to stay a little longer" line instead of cutting it short.
        for(var listener:DYING_LISTENERS){try{listener.dying(entity,cause,DYING_TICKS);}catch(RuntimeException ex){MCYukkuri.LOGGER.warn("Dying listener failed",ex);}}
        if(!entity.reactingTo("dying_kin")&&!entity.reactingTo("offer_give"))Performances.play(entity, "sad.dying", Facts.of("dying"));
    }
    /**
     * Lethal squeeze burst: freezes the killing shape, splits free-end skin cracks open, expels one final conserved gush of
     * filling from the mouth, enters {@link #startDying} for last words/kin grief, and leaves the body limp in hand until put down.
     */
    public void startSqueezeDeath(DamageSource source,SqueezeDeform.Mode mode,float force){
        if(entity.level().isClientSide||!entity.isAlive()||settled||dying>0)return;
        float targetKept=Math.min(SqueezeMarks.MAX_KEPT,Math.max(0.28f,Math.max(0f,force)*SqueezeMarks.MAX_KEPT));
        if(mode==SqueezeDeform.Mode.GRIP)keptGrip=Math.max(keptGrip,targetKept);
        else keptClamp=Math.max(keptClamp,targetKept);
        var mesh=WoundSurface.get(entity.subspecies().assetId());
        var frame=SqueezeMarks.frameFor(mesh);
        var liveState=new SqueezeDeform.State(mode,Math.max(0.75f,force),keptGrip,keptClamp);
        var freeSites=SqueezeMarks.pickTearSites(mesh,liveState,frame,true,2);
        float matchSq=2.0f*(frame.halfWidth()/SqueezeDeform.REF_W);
        matchSq*=matchSq;
        // Burst ALL existing squeeze clefts straight to grade 3 (widest) and split 2 visible cheek/chin edges open too.
        for(int i=0;i<wounds.size();i++){
            var old=wounds.get(i);
            if(!old.squeezeCrack())continue;
            var wide=old.withSeverity(3);
            wounds.set(i,wide);
            if(!entity.profile().houseBody())BodyEffects.emit(entity,"leak",0.45f,WoundPlacement.outlet(entity,wide),WoundPlacement.outward(entity,wide));
        }
        for(var ts:freeSites){
            if(!mesh.valid(ts.site()))continue;
            var pos=mesh.anchor(ts.site().triangle(),ts.site().u(),ts.site().v());
            int match=-1;float best=matchSq;
            for(int i=0;i<wounds.size();i++){
                var old=wounds.get(i);
                if(!old.squeezeCrack()||!mesh.valid(old))continue;
                float d=mesh.anchor(old).distanceSquared(pos);
                if(d<best){best=d;match=i;}
            }
            BodyWound placed;
            if(match>=0){
                var old=wounds.get(match);
                placed=old.withSeverity(3);
                wounds.set(match,placed);
            }else{
                placed=new BodyWound(ModRandom.identity(entity.getRandom()),WoundKind.TEAR,ts.site().triangle(),ts.site().u(),ts.site().v(),
                        3,entity.profile().portionScale(),0,0,3,WoundShape.CUT,BodyWound.minPoints(3),ts.crackAngle());
                if(wounds.size()<MAX_WOUNDS)wounds.add(placed);
                else wounds.set(wounds.size()-1,placed);
            }
            if(!entity.profile().houseBody())BodyEffects.emit(entity,"leak",0.5f,WoundPlacement.outlet(entity,placed),WoundPlacement.outward(entity,placed));
        }
        float avail=Math.max(0f,entity.getHealth()-0.02f);
        float gush=Math.min(avail,Math.max(0.25f,entity.getMaxHealth()*0.08f));
        if(gush>0f){
            entity.setHealth(Math.max(0.02f,entity.getHealth()-gush));
        }
        stainRun=STAIN_TICKS;
        if(!entity.profile().houseBody())BodyEffects.emit(entity,"squeeze_death_vomit",Math.max(0.35f,gush),MouthPlacement.position(entity),entity.getLookAngle());
        squeezeCheekFill=0f;squeezeStruggle=0f;squeezeStruggleFlags=0;
        float frozenGrip=keptGrip,frozenClamp=keptClamp;
        refreshWounds();
        keptGrip=frozenGrip;keptClamp=frozenClamp;
        startDying(source!=null?source:entity.damageSources().generic(),"squeeze");
        keptGrip=frozenGrip;keptClamp=frozenClamp;
        syncSqueezeMarksNow();
        entity.refreshDimensions();
        entity.operations().onSqueezeDeathBurst();
        GameplayLog.event(entity,"body","squeeze death burst; mode={} freeCracks={} gush={} kept=({},{}) health={}/{}",
                mode,freeSites.size(),gush,keptGrip,keptClamp,entity.getHealth(),entity.getMaxHealth());
    }
    /** Completes a deferred squeeze death once the player puts the limp body down (or the hold ends). */
    public void finishSqueezeDeath(){
        if(entity.level().isClientSide||!entity.isAlive()||settled||dying<=0||!"squeeze".equals(dyingCause))return;
        finishDying();
    }
    private void finishDying(){
        terminalKill(dyingSource!=null?dyingSource:entity.damageSources().generic(),true,false,dyingCause);
        if(entity.isAlive())dying=1;
    }
    /** Explicit terminal causes retain the pre-terminal food snapshot, never the final execution damage. */
    public void terminalKill(DamageSource source,boolean destroyCore,boolean destroyFood){terminalKill(source,destroyCore,destroyFood,"");}
    /** {@code cause} names an internal cause (old_age, poison ...) that a generic carrier source would otherwise lose. */
    public void terminalKill(DamageSource source,boolean destroyCore,boolean destroyFood,String cause){
        if(entity.level().isClientSide||!entity.isAlive()||settled)return;
        entity.family().carry().onTerminalDeath();
        terminalCause=cause==null?"":cause;
        float previousFood=deathFood;boolean previousCore=coreHurt;
        freezeFood();
        if(destroyFood)deathFood=0;
        if(destroyCore)coreHurt=true;
        entity.hurtTerminal(source,1000);
        if(entity.isAlive())entity.hurtTerminal(entity.damageSources().genericKill(),Float.MAX_VALUE);
        // A vetoed terminal transition must not leave a living animal with a frozen corpse balance.
        if(entity.isAlive()){deathFood=previousFood;coreHurt=previousCore;
            GameplayLog.limited(entity,"body","terminal_veto",200,"terminal death rejected; cause={} health={}",source.getMsgId(),entity.getHealth());}
        terminalCause="";
    }
    public BodyHit prepareHurt(DamageSource source,float incoming,BodyHit.Kind kind){
        boolean physical=kind!=BodyHit.Kind.INTERNAL&&kind!=BodyHit.Kind.TERMINAL
                &&!InjuryModel.attrition(source)&&!source.is(DamageTypeTags.IS_DROWNING);
        var impact=physical&&!dying()?InjuryModel.analyse(entity,source,incoming,wounds,kind):null;
        var mesh=WoundSurface.get(entity.subspecies().assetId());
        var core=BodySigns.coreWound(mesh,wounds,!coreIntact(),healthRatio());
        boolean exposedAtHit=impact!=null&&impact.aimed()&&core!=null&&BodyCavity.hitsCore(entity,core,impact.hit(),source);
        return new BodyHit(kind,source,entity.getHealth(),incoming,impact,exposedAtHit,core!=null,dying());
    }
    /** Called once after vanilla accepts a hit, including inside the fatal callback before remains are made. */
    public HurtResult onHurt(BodyHit hit,boolean accepted,float lost){
        float loss=accepted&&Float.isFinite(lost)?Math.clamp(lost,0,Math.max(0,hit.healthBefore())):0;
        if(loss<=0)return new HurtResult(accepted,0,hit.part(),BodyFood.Bite.EMPTY);
        if(hit.source().is(DamageTypeTags.IS_FIRE)||InjuryModel.underfoot(hit.source())){
            if(!remembersBurn())GameplayLog.event(entity,"body","burn remembered cause={}",hit.source().getMsgId());
            lastBurnAt=entity.level().getGameTime();
        }
        if(hit.kind()==BodyHit.Kind.TERMINAL)return new HurtResult(true,loss,null,BodyFood.Bite.EMPTY);
        if(InjuryModel.destroysBody(hit.source(),loss,hit.healthBefore(),hit.incoming())){deathFood=0;coreHurt=true;}
        if(!hit.dyingBefore()&&deathFood<0&&TraumaFood.tracks(hit.strike()!=null,hit.kind()==BodyHit.Kind.INTERNAL,InjuryModel.attrition(hit.source())))trackTraumaFood(hit,loss);
        if(hit.dyingBefore())return new HurtResult(true,loss,hit.part(),BodyFood.Bite.EMPTY);
        var food=hit.kind()==BodyHit.Kind.BITE?BodyFood.live(entity,loss):BodyFood.Bite.EMPTY;
        var outcome=InjuryModel.decide(entity,hit,loss);
        var strike=hit.strike();
        BodyWound committed=null;
        if(hit.coreVisibleAtHit()&&strike!=null){
            lastCoreImpact="aimed="+strike.aimed()+" contact="+hit.coreExposedAtHit()+" triangle="+strike.hit().triangle()
                    +" u="+strike.hit().u()+" v="+strike.hit().v()+" loss="+loss+" outcome="+outcome;
            GameplayLog.event(entity,"body","core impact {} source={}",lastCoreImpact,hit.source().getMsgId());
        }
        if(strike!=null&&!settled){
            var beforeWounds=List.copyOf(wounds);
            var mesh=WoundSurface.get(entity.subspecies().assetId());
            int severity=InjuryModel.severity(entity,hit.source(),loss);
            int closest=-1;float distance=Float.MAX_VALUE;
            var point=mesh.anchor(strike.hit());
            for(int i=0;hit.kind()!=BodyHit.Kind.ATTACHMENT&&i<wounds.size();i++){
                var old=wounds.get(i);
                if(old.kind()!=strike.kind()||old.shape()!=strike.shape()||!mesh.valid(old))continue;
                if(!strike.shape().thermal()&&BodyPart.of(mesh,old)!=strike.part())continue;
                float d=mesh.anchor(old).distanceSquared(point);
                if(strike.kind()==WoundKind.DENT&&strike.shape()==WoundShape.BLUNT&&d>SqueezeMarks.WOUND_COVER_RADIUS_SQ*2f)continue;
                if(d<distance){distance=d;closest=i;}
            }
            BodyWound placed;
            if(closest>=0){
                var old=wounds.get(closest);
                placed=old.struck(loss,severity,loss>=2);wounds.set(closest,placed);
                checkSole(placed,mesh);refreshWounds();
            }else{
                placed=new BodyWound(ModRandom.identity(entity.getRandom()),strike.kind(),strike.hit().triangle(),strike.hit().u(),strike.hit().v(),
                        severity,entity.profile().portionScale(),0,0,severity,strike.shape(),loss);
                insertWound(placed);
                for(var wound:wounds)if(wound.id().equals(placed.id())){placed=wound;break;}
            }
            if(wounds.contains(placed))committed=placed;
            if(strike.kind()==WoundKind.DENT&&strike.shape()==WoundShape.BLUNT)clearCoveredSqueezeMarks(mesh);
            BodyWound actual=placed;String change="retained";float pointsBefore=0;
            for(var current:wounds){
                var previous=beforeWounds.stream().filter(w->w.id().equals(current.id())).findFirst().orElse(null);
                if(previous==null){actual=current;change="placed";break;}
                if(previous.severity()!=current.severity()){actual=current;change="deepened";pointsBefore=previous.points();break;}
                if(current.id().equals(placed.id()))pointsBefore=previous.points();
            }
            if(change.equals("retained"))
                GameplayLog.event(entity,"body","wound unchanged after hit {}/{} on {} (points {}->{}, hit loss {}, health {}/{}); wounds={} source={}",
                        strike.kind().id(),strike.shape().id(),strike.part().id(),pointsBefore,placed.points(),loss,entity.getHealth(),entity.getMaxHealth(),wounds.size(),hit.source().getMsgId());
            else GameplayLog.event(entity,"body","wound {} {}/{}:{} on {} (points {}->{}, hit loss {}, health {}/{}); wound={} source={} attacker={}",
                    change,actual.kind().id(),actual.shape().id(),actual.severity(),BodyPart.of(mesh,actual).id(),change.equals("placed")?0:pointsBefore,actual.points(),loss,entity.getHealth(),entity.getMaxHealth(),
                    actual.id(),hit.source().getMsgId(),hit.source().getEntity()==null?"none":hit.source().getEntity().getUUID());
            hitParticles(strike,hit.source());
            if(BodySigns.open(placed)&&!hit.source().is(DamageTypeTags.IS_FIRE))emitWound("hit",loss,placed);
            // A body fighting on answers a light wound with anger, not fright (YukkuriEntity#fightsOn, HD-04).
            if(entity.isAlive())entity.mind().wounded(entity.fightsOn(),hit.source().getEntity(),loss);
            // Human staff never break a bystander by their own violence; the player still can.
            witnessInjury(hit.source().getEntity() instanceof HumanNpc,hit.source().getEntity(),loss);
        }else if(!settled&&entity.operations().settlingFlick()&&entity.isAlive()){
            entity.mind().wounded(entity.fightsOn(),hit.source().getEntity(),loss);
        }
        if(outcome!=InjuryModel.Outcome.NONE){
            coreHurt=true;
            if(entity.isAlive()){
                if(outcome==InjuryModel.Outcome.CORE_KILLED){
                    GameplayLog.event(entity,"body","exposed core hit; woundTriangle={} hitU={} hitV={} loss={} health={}; immediate death",
                            strike.hit().triangle(),strike.hit().u(),strike.hit().v(),loss,entity.getHealth());
                    terminalKill(hit.source(),true,false);
                }else if(outcome==InjuryModel.Outcome.INSTANT)terminalKill(hit.source(),true,true);
                else startDying(hit.source(),"core_"+(hit.part()==null?"body":hit.part().id()));
            }
        }
        updateMobility();entity.syncBody();
        return new HurtResult(true,loss,hit.part(),food,committed);
    }
    /** Small server-sent burst at the struck surface point: crumbs of the victim's own filling (client shards in its palette), or smoke for fire; no gameplay effect. */
    private void hitParticles(InjuryModel.Strike strike,DamageSource source){
        if(!(entity.level() instanceof ServerLevel level))return;
        var site=new BodyWound(new UUID(0,0),strike.kind(),strike.hit().triangle(),strike.hit().u(),strike.hit().v(),1,1,0,0);
        var at=WoundPlacement.outlet(entity,site);
        boolean fire=source.is(DamageTypeTags.IS_FIRE)||strike.shape().thermal();
        if(fire)level.sendParticles(ParticleTypes.SMOKE,at.x,at.y,at.z,5,.05,.05,.05,.01);
        else if(!entity.profile().houseBody())BodyEffects.emit(entity,"crumb",.1f,at,WoundPlacement.outward(entity,site));
    }
    private void emitWound(String reason,float loss,BodyWound outlet){
        if(loss<=0)return;
        int index=wounds.indexOf(outlet);
        if(index>=0)wounds.set(index,outlet.released(entity.level().getGameTime()));
        // House yukkuri retain the same server-side wound and leak accounting, without emitting injury particles.
        if(!entity.profile().houseBody())BodyEffects.emit(entity,reason,loss/Math.max(1,entity.getMaxHealth()),
                WoundPlacement.outlet(entity,outlet),WoundPlacement.outward(entity,outlet));
    }
    /**
     * Every awake yukkuri in sight but the victim and the one who inflicted it reacts (an attacker does not witness its own blow).
     * {@code byHuman}: a person's blow, which lifts each onlooker's unease only up to its own Naming#ceiling.
     */
    private void witnessInjury(boolean byHuman,net.minecraft.world.entity.Entity attacker,float loss){
        if(!(entity.level() instanceof ServerLevel level))return;
        long now=level.getGameTime();
        if(lastWitness!=Long.MIN_VALUE&&now-lastWitness<200)return;
        lastWitness=now;
        for(var witness:level.getEntitiesOfClass(YukkuriEntity.class,entity.getBoundingBox().inflate(8),other->other!=entity&&other!=attacker&&other.isAlive()
                &&!other.life().isSleeping()&&other.distanceToSqr(entity)<=64
                &&Senses.sawHarm(other,entity,attacker))){
            if (attacker instanceof YukkuriEntity peer && GlassSight.sees(witness, peer)
                    && GroupInteractionGoal.casualWitness(witness, entity, peer)) {
                GroupInteractionGoal.noticeScuffle(witness, peer, EmotionEvent.WITNESSED_WOUND);
                continue;
            }
            boolean heldOrTortured = byHuman
                    || attacker instanceof YukkuriEntity hunter && hunter.profile().dangerToYukkuri()
                    || entity.operations().pose() == OperationLife.Pose.PIN
                    || entity.operations().pose() == OperationLife.Pose.FIXED
                    || entity.operations().pose() == OperationLife.Pose.HOOK
                    || Pin.predatorHeld(entity) != null || ParentCarry.predatorHeld(entity) != null;
            if (heldOrTortured) witness.mind().witnessedKinTorture(entity, attacker, loss);
            if (!witness.mind().feltWitnessed(EmotionEvent.WITNESSED_WOUND, entity, attacker, loss, 100))
                continue;
            Performances.play(witness, "fear.wound_witnessed", Facts.of(""));
        }
    }
    /** A point on the underside (lowest fifth of the skin) where a hot floor or campfire touches the sole. */
    private WoundSurface.Hit soleSite(){return InjuryModel.soleSite(entity);}
    /** Test and scenario tool: a wound of the given kind and severity on a region, through the normal wound logic. */
    public boolean woundAt(BodyPart part,String kind,int severity){
        var woundKind=WoundKind.parse(kind);
        var shape=woundKind==WoundKind.SCORCH?(part==BodyPart.BOTTOM?WoundShape.SOLE_BURN:WoundShape.WHOLE_BURN):WoundShape.defaultFor(woundKind);
        return woundAt(part,kind,severity,shape);
    }
    public boolean woundAt(BodyPart part,String kind,int severity,WoundShape shape){
        if(entity.level().isClientSide||!entity.isAlive()||settled)return false;
        var woundKind=WoundKind.parse(kind);
        if(shape==null||shape.kind()!=woundKind)return false;
        var mesh=WoundSurface.get(entity.subspecies().assetId());var hit=part.site(mesh,new Random(entity.getRandom().nextLong()));if(hit==null)return false;
        insertWound(new BodyWound(ModRandom.identity(entity.getRandom()),woundKind,hit.triangle(),hit.u(),hit.v(),Math.clamp(severity,1,3),entity.profile().portionScale(),0,0,severity,shape));
        entity.syncBody();return true;
    }
    /** Burn the sole badly enough to lose its spring (scenario/status tool; actual sole burns use insertWound). */
    public boolean burnFoot(){
        var hit=soleSite();if(hit==null||entity.level().isClientSide||!entity.isAlive())return false;
        insertWound(new BodyWound(ModRandom.identity(entity.getRandom()),WoundKind.SCORCH,hit.triangle(),hit.u(),hit.v(),3,entity.profile().portionScale(),0,0));
        return footBurned;
    }
    /** Restore sole mobility after treatment, also used by the status tool. */
    public void mendFoot(){footBurned=false;footScorch=0;updateMobility();}
    private void checkSole(BodyWound wound,WoundSurface mesh){
        if(wound.kind()!=WoundKind.SCORCH||wound.shape()!=WoundShape.SOLE_BURN)return;
        var b=mesh.bounds();if(mesh.anchor(wound).y>b[1]+(b[4]-b[1])*BodyConstants.SOLE_HEIGHT_BAND)return;
        footScorch=Math.min(12,footScorch+wound.severity());
        if(!footBurned&&(wound.severity()>=3||footScorch>=4)){
            footBurned=true;
            GameplayLog.event(entity,"body","sole burned; wound={} severity={} accumulated={}",wound.id(),wound.severity(),footScorch);
            entity.mind().felt(EmotionEvent.SOLE_BURN); Performances.play(entity, "sad.sole_burned", Facts.of("sole_burned"));
            if(entity.level() instanceof ServerLevel level)level.sendParticles(ParticleTypes.SMOKE,entity.getX(),entity.getY()+.05,entity.getZ(),6,.1,.02,.1,.01);
            updateMobility();
        }
    }
    /** Share of its walk this body keeps: none dying, 0.3 with a baked sole, 0.6 weak. A crawling body already crawls at its own pace and divides this out (YukkuriEntity.crawlScale). */
    public double mobility(){return dying>0?0:(footBurned?.3:1)*(weak()?.6:1)*SqueezeMarks.mobilityFactor(keptGrip,keptClamp);}
    private void updateMobility(){
        var speed=entity.getAttribute(Attributes.MOVEMENT_SPEED);if(speed==null)return;
        boolean currentWeak=weak();
        if(!currentWeak&&entity.isAlive())entryFood=-1;
        if(observedWeak!=null&&observedWeak!=currentWeak)
            GameplayLog.event(entity,"body","weakness {} -> {}; health {}/{} threshold={}",observedWeak,currentWeak,entity.getHealth(),entity.getMaxHealth(),WEAK_HEALTH_RATIO);
        observedWeak=currentWeak;
        double factor=mobility();
        if(factor>=1)speed.removeModifier(MOBILITY);
        else speed.addOrUpdateTransientModifier(new AttributeModifier(MOBILITY,factor-1,AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
    }
    /** At capacity strengthen the nearest existing injury; never move an old scar. */
    public void addWound(BodyWound wound){if(!entity.isAlive())return;insertWound(wound);}
    private void insertWound(BodyWound wound){if(entity.level().isClientSide||settled)return;var mesh=WoundSurface.get(entity.subspecies().assetId());if(!mesh.valid(wound))return;
        checkSole(wound,mesh);
        if(wounds.size()<MAX_WOUNDS)wounds.add(wound);else{int best=0;float distance=Float.MAX_VALUE;var p=mesh.anchor(wound);
            for(int i=0;i<wounds.size();i++){var w=wounds.get(i);float d=mesh.anchor(w).distanceSquared(p)+(w.kind()==wound.kind()?0:10000)+(w.shape()==wound.shape()?0:1000);if(d<distance){distance=d;best=i;}}
            var old=wounds.get(best);wounds.set(best,old.withSeverity(Math.min(3,old.severity()+1)));}
        refreshWounds();
    }
    public void tick(){
        if(entity.level().isClientSide||!entity.isAlive())return;
        if(stainRun>0){
            squeezeMouthSmear=Math.max(squeezeMouthSmear,Math.min(1f,1f-(--stainRun)/(float)STAIN_RUN_TICKS));
            syncSqueezeMarksNow();
        }
        if(dying>0){
            entity.getNavigation().stop();
            if(entity.operations().limpInHand()){
                if(dying>1){
                    dying--;
                    if(dying==40)entity.showReaction("dying_closed","",io.github.longshou.mcyukkuri.entity.presentation.FaceRules.Tier.LONG);
                    if(dying%20==0||dying==1)entity.syncBody();
                }
                return;
            }
            if(--dying==0)finishDying();else if(dying%20==0)entity.syncBody();return;
        }
        if(squeezeMouthSmear>0f&&stainRun==0){
            // Water washes it off soon, rain slowly.
            boolean dipped=entity.isInWaterOrBubble();
            squeezeMouthSmear=Math.max(0f,squeezeMouthSmear-1f/(dipped?STAIN_WASH_TICKS:entity.isInWaterOrRain()?STAIN_RAIN_TICKS:STAIN_DRY_TICKS));
            if(dipped||ticks%20==0||squeezeMouthSmear==0f)syncSqueezeMarksNow();
        }
        if(entity.inert())return;if(ticks++%200==0)WoundSurface.warm(entity.subspecies().assetId());
        int previousToxin=toxin;
        var life=entity.life();
        if(life.wetness()>40&&life.hygiene()<40){
            if(++moldExposure>=1200){advanceMold("wet_dirty_skin");moldExposure=0;entity.syncBody();}
        }else moldExposure=Math.max(0,moldExposure-1);
        if(mold==0&&ticks%MoldContagion.SAMPLE==0)sampleMoldContact();
        if(mold>0){
            noticeOwnMold();
            // Mould spreads on dirty skin and holds still on clean skin; the terminal stage reaches the core.
            if(life.hygiene()<50&&++moldSpread>=6000){moldSpread=0;advanceMold("spread");entity.syncBody();}
            if(ticks%400==0){if(mold>=MOLD_TERMINAL){damageCore("mold");return;}if(mold>=3)damage(.25f+mold*.1f,"mold");}
        }
        if(toxin>0&&ticks%400==0)toxin--;
        if(ticks%20==0){
            updateMobility();
            if(!squeezeMarks.isEmpty()){
                var mesh=WoundSurface.get(entity.subspecies().assetId());
                var decayed=new ArrayList<SqueezeMarks.Mark>(squeezeMarks.size());
                for(var m:squeezeMarks){
                    var next=m.decay(20);
                    if(!next.expired()&&!SqueezeMarks.coveredByDent(mesh,next,wounds))decayed.add(next);
                }
                squeezeMarks=List.copyOf(decayed);
            }
            if(keptGrip>0f||keptClamp>0f){
                float cap=SqueezeMarks.maxKeptForWounds(wounds);
                int maxSev=SqueezeMarks.maxDentSeverity(wounds);
                float mult=(life.isSleeping()?2f:1f)*(life.nutrition()>=50&&life.hygiene()>=50?1.5f:1f);
                keptGrip=SqueezeMarks.recoverKept(keptGrip,cap,20,mult,maxSev);
                keptClamp=SqueezeMarks.recoverKept(keptClamp,cap,20,mult,maxSev);
                enforceKeptWoundBound();
            }
            syncSqueezeMarksNow();
        }
        boolean open=wounds.stream().anyMatch(BodySigns::open);
        if(burns>0&&ticks%400==0){if(life.hygiene()>=40&&life.nutrition()>=30){if(entity.getRandom().nextFloat()<entity.conditions().effects().heal()&&healBurn())life.spendNutrition(1);}else if(burns>=4)damage(.5f,"burn");}
        if(wound>0&&ticks%200==0){
            var leaking=wounds.stream().filter(w->w.leakLoss()>0).toList();
            float total=0;for(var cut:leaking)total+=cut.leakLoss();
            if(total>0){
                float before=entity.getHealth();damage(Math.min(1,total),LEAK);
                float loss=Math.max(0,before-entity.getHealth());
                if(loss>0){
                    for(var cut:leaking)emitWound("leak",loss*cut.leakLoss()/total,cut);
                    GameplayLog.event(entity,"body","wound leak outlets={} health={} -> {} loss={}",leaking.size(),before,entity.getHealth(),loss);
                    if(entity.isAlive()&&!life.isSleeping()&&life.mealTicks()==0&&!entity.isPanicking()&&!entity.hasReaction())
                        Performances.play(entity, "sad.wound_leak", Facts.of(ReactionSpeech.woundLeak(healthRatio(), total)));
                }
                if(!entity.isAlive())return;
            }
        }
        // Severe wounds do not heal naturally; orange juice treats all grades. Never close wounds while actively crushed in GRIP.
        if(wound>0&&ticks%400==0&&!"GRIP".equals(entity.contactPose())&&life.nutrition()>=30&&life.hygiene()>=30&&entity.getRandom().nextFloat()<entity.conditions().effects().heal())healMild();
        if(!open&&mold<3&&!sick()&&ticks%600==0&&life.nutrition()>50&&entity.getHealth()<entity.getMaxHealth()
                &&entity.getRandom().nextFloat()<entity.conditions().effects().regen()){
            if(life.spendNutrition(4))entity.heal(1);
        }
        if(previousToxin>=SICK_TOXIN&&toxin<SICK_TOXIN)GameplayLog.event(entity,"body","toxin sickness cleared; toxin {} -> {}",previousToxin,toxin);
    }
    public void discoverMold(String reason) {
        if (!entity.skills().assessed(Ability.MOLD_LORE)) {
            double chance = .15 + .30 * entity.life().personality().temperament().clever();
            entity.skills().discover(Ability.MOLD_LORE, entity.getRandom().nextDouble() < chance, reason);
        }
    }

    private void noticeOwnMold() {
        discoverMold("own_mold");
        int tier = BodySigns.moldTier(mold);
        boolean knows = entity.skills().knows(Ability.MOLD_LORE);
        if (tier == noticedMoldTier && (knows || ticks % 2400 != 0)) return;
        if (entity.hasReaction() || entity.life().isSleeping() || entity.isPanicking() || entity.life().mealTicks() > 0
                || entity.hasDelayedLine() || entity.level().getGameTime() < entity.nextSpeech(0)) return;
        if (knows) Performances.play(entity, "fear.own_mold_known", Facts.of(""));
        else Performances.play(entity, "sad.mold_itch", Facts.of(""));
        // The tier counts as noticed only once it has been said: a line lost to the others' talk is noticed again.
        entity.speakCueThen(knows ? "mold_self_aware" : "mold_itch", null, () -> {
            // A slow danger weighs half as much as a blow from a non-predator (.6).
            if (knows) entity.mind().feeling().begin(EmotionCourse.Kind.TERROR, .3f, null, entity.blockPosition());
            noticedMoldTier = tier;
            entity.moldExile().cried();
        });
    }

    private static boolean atDen(YukkuriEntity resident, ShelterBlockEntity den) {
        return den.holds(resident) || resident.distanceToSqr(Vec3.atCenterOf(den.entrance())) <= 9;
    }

    private void sampleMoldContact() {
        var den = entity.habitat().shelter();
        YukkuriEntity source = null;
        int tier = 0;
        if (den != null && den.owns(entity.getUUID()) && atDen(entity, den)) {
            var bed = den.bed(entity.getUUID());
            var reach = entity.getBoundingBox().inflate(MoldContagion.TOUCH);
            for (var id : den.residentIds()) {
                if (!(((ServerLevel)entity.level()).getEntity(id) instanceof YukkuriEntity other)
                        || !other.isAlive() || !atDen(other, den)) continue;
                int visible = BodySigns.moldTier(other.body().mold());
                if (visible > tier && (reach.intersects(other.getBoundingBox()) || entity.life().isSleeping()
                        && other.life().isSleeping() && bed != null && bed.equals(den.bed(id)))) {
                    source = other;
                    tier = visible;
                }
            }
        }
        int before = moldContact;
        moldContact = MoldContagion.next(before, MoldContagion.gain(tier, (int)entity.life().hygiene()));
        if (moldContact >= MoldContagion.THRESHOLD) {
            GameplayLog.event(entity, "body", "mold caught from={} exposure={}", source.getUUID(), moldContact);
            moldContact = 0;
            advanceMold("contact");
            entity.syncBody();
        } else if (before < MoldContagion.THRESHOLD / 2 && moldContact >= MoldContagion.THRESHOLD / 2) {
            GameplayLog.limited(entity, "body", "mold_contact", 1200, "mold contact exposure={} tier={}", moldContact, tier);
        }
    }

    private void advanceMold(String reason){
        int before=mold;mold=Math.min(MOLD_TERMINAL,mold+1);
        if(before!=mold)GameplayLog.event(entity,"body","mold stage {} -> {}; reason={} hygiene={} wetness={}",
                before,mold,reason,entity.life().hygiene(),entity.life().wetness());
    }
    /** The next eligible light wound to close: actively leaking tears first (highest loss), then oldest. */
    private void healMild(){int i=BodyWound.nextHealIndex(wounds,w->injury(w)&&w.kind()!=WoundKind.SCORCH&&!severe(w)&&!entity.operations().pinsWound(w.id()));
        if(i<0)return;healWound(i);refreshWounds();}
    private boolean healBurn(){for(int i=0;i<wounds.size();i++){var w=wounds.get(i);if(w.kind()!=WoundKind.SCORCH||severe(w))continue;
            healWound(i);refreshWounds();return true;}return false;}
    private void healWound(int index){var wound=wounds.get(index);
        if(wound.severity()==1){wounds.remove(index);entity.status().marks().healed(wound);}
        else wounds.set(index,wound.heal());
        GameplayLog.event(entity,"body","wound healing {}/{}:{} -> {}; wound={}",wound.kind().id(),wound.shape().id(),wound.severity(),Math.max(0,wound.severity()-1),wound.id());}
    /** Must exceed the ordinary 1-health/600-tick food regeneration even on a small child. */
    private static final String STEM_DEPLETION="stem_nutrition_depletion";
    public void stemDepletionDamage(float amount){damage(entity.damageSources().starve(),amount,STEM_DEPLETION);}
    public boolean stemDepleting(){return internalDamageCause.equals(STEM_DEPLETION);}
    /** Internal attrition; the cause is kept only for a death this very hit causes. */
    private void damage(float amount,String cause){damage(entity.damageSources().generic(),amount,cause);}
    private DamageSource silentSource(DamageSource base){
        var holder=entity.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(INTERNAL_LOSS);
        return base==null?new DamageSource(holder):new DamageSource(holder,base.getDirectEntity(),base.getEntity());
    }
    private void damage(DamageSource source,float amount,String cause){
        boolean continuousLoss=LEAK.equals(cause)||"squeeze_vomit".equals(cause)||"mold".equals(cause)||"burn".equals(cause);
        boolean throttledSqueeze="squeeze".equals(cause);
        long now=entity.level().getGameTime();
        boolean mute=continuousLoss||(throttledSqueeze&&now-lastHurtFlashTick<FLASH_COOLDOWN_TICKS);
        if(dying==0&&!settled&&entity.operations().squeezing()
                &&("squeeze".equals(cause)||"squeeze_vomit".equals(cause)||LEAK.equals(cause))
                &&amount>=entity.getHealth()-0.05f){
            float safe=Math.max(0f,entity.getHealth()-0.05f);
            if(safe>0f){
                boolean flashDeath=now-lastHurtFlashTick>=FLASH_COOLDOWN_TICKS;
                if(flashDeath)lastHurtFlashTick=now;
                String previous=internalDamageCause;internalDamageCause=cause;
                try{entity.hurtInternal(flashDeath?source:silentSource(source),safe);}finally{internalDamageCause=previous;}
            }
            startSqueezeDeath(source,SqueezeDeform.modeFor(entity.growthScale()*entity.getScale()),1f);
            return;
        }
        if(!mute&&(throttledSqueeze||"squeeze_death_vomit".equals(cause)))lastHurtFlashTick=now;
        DamageSource actual=mute?silentSource(source):source;
        String previous=internalDamageCause;internalDamageCause=cause;
        try{entity.hurtInternal(actual,amount);}finally{internalDamageCause=previous;}
    }
    /** The internal cause behind the death being settled: an explicit terminal cause, internal attrition, then the dying cause. */
    private String internalDeathCause(){
        if(!terminalCause.isEmpty())return terminalCause;
        if(!internalDamageCause.isEmpty())return internalDamageCause;
        return dying>0||coreHurt?dyingCause:"";
    }
    /** Light enough for sugar-water saliva to close: anything short of a deep wound (komicolle 11518838; C2: 重伤治不了). */
    public static boolean lickable(BodyWound w){return injury(w)&&!severe(w);}
    public boolean hasLeakingWound(){return wounds.stream().anyMatch(w->w.leakLoss()>0);}
    public boolean canLickMend(){return wounds.stream().anyMatch(this::canLickWound);}
    private boolean canLickWound(BodyWound wound){return lickable(wound)&&!entity.operations().pinsWound(wound.id());}
    /** A finished lick: closes the worst actively leaking mild wound (else oldest mild) one level and restores a little health. */
    public boolean lickMend(){
        if(entity.level().isClientSide||!entity.isAlive())return false;
        int i=BodyWound.nextHealIndex(wounds,this::canLickWound);
        if(i<0)return false;
        healWound(i);refreshWounds();entity.heal(2);return true;
    }
    /** A step of a soak in orange juice: the oldest wound orange juice treats ({@link #juiceTreats}) that the operations are not
     *  holding closes one grade, deep wounds included, but only a grade at a time (the dose from a bottle clears them all at once). */
    public boolean soakMend(){
        if(entity.level().isClientSide||!treatmentAllowed())return false;
        for(int i=0;i<wounds.size();i++){var w=wounds.get(i);if(!juiceTreats(w)||entity.operations().pinsWound(w.id()))continue;
            healWound(i);refreshWounds();return true;}
        return false;
    }
    /** The internal cause of the death that settled into remains (empty while alive or when no remains were placed); not saved. */
    private String settledCause="";
    public String settledCause(){return settledCause;}
    public void died(){died(null);}
    public void died(DamageSource source){died(source,false);}
    public void died(DamageSource source,boolean stemDepletion){died(source,stemDepletion,false);}
    public void died(DamageSource source,boolean stemDepletion,boolean sukkiriExhaustion){
        died(source,stemDepletion,sukkiriExhaustion,List.of());
    }
    public void died(DamageSource source,boolean stemDepletion,boolean sukkiriExhaustion,List<RemainsStem> stems){
        died(source,stemDepletion,sukkiriExhaustion,stems,false);
    }
    /**
     * The one death settlement. {@code noRemains}: the body leaves no corpse (one chiselled to pieces); the same list of what the remains
     * would have carried (mouth load, paper cover, the stem, the junk headwear) falls as real items where it stood instead, and the
     * rest of the settlement (shelter claim, {@code settled}, the ledgers of the other death hooks) is unchanged.
     */
    public void died(DamageSource source,boolean stemDepletion,boolean sukkiriExhaustion,List<RemainsStem> stems,boolean noRemains){
        if(settled||!(entity.level() instanceof ServerLevel level))return;
        if(source!=null&&source.is(DamageTypes.FELL_OUT_OF_WORLD))return;
        var stemList=stems==null?List.<RemainsStem>of():stems;
        String internal=internalDeathCause();
        var mouth=entity.component(YukkuriComponents.MOUTH);
        var carried=mouth.itemsForRemains();
        int paperSheets=entity.life().paperCoverCount();
        carried.addAll(entity.life().paperCoverItems());
        if(noRemains){diedWithoutRemains(level,source,stemDepletion,sukkiriExhaustion,stemList,internal,carried,paperSheets);return;}
        var remains=RemainsEntity.snapshot(entity,source,stemDepletion,sukkiriExhaustion,internal,stemList);
        RemainsEntity.retainCarriedItems(remains,carried);
        var found = entity.life().foundShelter();
        var opening = found == null ? null : Vec3.atBottomCenterOf(found.entrance());
        boolean setDown = opening != null && SurfaceApproach.stands(entity, opening) && SurfaceApproach.clearLastStep(entity, opening)
                && RemainsEntity.place(entity.level(), opening, entity.yBodyRot, remains, true);
        boolean placedBody = setDown || RemainsEntity.place(level,entity.position(),entity.yBodyRot,remains,false);
        boolean placed = placedBody || !stemList.isEmpty()&&ItemContact.release(entity,remains,entity.position(),Vec3.ZERO)!=null;
        var head = entity.life().custody();
        if (head.junk() != null && head.releaseJunk(variant -> placed || YukkuriWorldData.get(level).dropDeathHeadwear(entity))) {
            GameplayLog.event(entity, "headwear", "junk death transfer item={} destination={}",
                    JunkHeadwear.item().getItem(), placed ? "remains" : "world");
        }
        if(!placed){
            for(var stem:stemList)GameplayLog.event(entity,"body","stem remains refused brood={} progress={} reason=entity_and_item_rejected",stem.brood(),stem.progress());
            return;
        }
        var find = mouth.stack(Purpose.FIND);
        if (!find.isEmpty()) GameplayLog.event(entity, "treasure", "find death transfer item={} count={}", find.getItem(), find.getCount());
        var keepsake = mouth.stack(Purpose.KEEPSAKE);
        if (!keepsake.isEmpty()) GameplayLog.event(entity, "keepsake", "death transfer item={} count={}", keepsake.getItem(), keepsake.getCount());
        entity.treasure().mouthLost();
        mouth.remainsAcceptedItems();
        if (paperSheets > 0) {
            entity.life().clearPaperCoverForRemains();
            GameplayLog.event(entity, "habitat", "paper cover death transfer item=minecraft:paper count={}", paperSheets);
        }
        if (found != null) found.release(entity.getUUID());
        settled=true;settledCause=internal;entity.syncBody();
        var stored=remains.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        if (placedBody) {
            DeathStains.record(level, setDown && opening != null ? opening : entity.position(),
                    entity.subspecies().assetId(), RemainsCause.of(stored), entity.getUUID(),
                    entity.family().partner(), entity.growthScale() * entity.getScale() * entity.profile().modelScale());
        }
        GameplayLog.event(entity,"body","death settled into remains; cause={} internal={} category={} core_hurt={} food={} stem_depletion={} sukkiri_exhaustion={}",
                source==null?"none":source.getMsgId(),internal.isEmpty()?"none":internal,RemainsCause.of(stored),coreHurt,remainsFood(),stemDepletion,sukkiriExhaustion);
        for(var stem:stemList)GameplayLog.event(entity,"body","stem remains brood={} progress={} count={} absent={} placement={}",
                stem.brood(),stem.progress(),stem.count(),stem.absentMask(),placedBody?"body":"item");
    }
    /**
     * The death that leaves no corpse. Every item the remains would have carried is released where the body stood, a refused spawn is kept
     * by the world data and dropped later (nothing vanishes); a brood stem leaves as the remains item that holds it, because the stem is
     * only ever the remains' own.
     */
    private void diedWithoutRemains(ServerLevel level,DamageSource source,boolean stemDepletion,boolean sukkiriExhaustion,List<RemainsStem> stems,
                                    String internal,ListTag carried,int paperSheets){
        var at=entity.position().add(0,.05,0);
        var items=new ArrayList<ItemStack>();
        for(int i=0;i<carried.size();i++){
            var stack=ItemStack.parseOptional(level.registryAccess(),carried.getCompound(i));
            if(!stack.isEmpty())items.add(stack);
        }
        if(!stems.isEmpty())items.add(RemainsEntity.snapshot(entity,source,stemDepletion,sukkiriExhaustion,internal,stems));
        for(var stack:items){
            Vec3 ground=Facilities.doll(stack)?ItemContact.releaseSurface(entity,at):null;
            boolean spawned=ground!=null?PlacedDollEntity.place(level,stack,ground,entity.yBodyRot)!=null
                    :ItemContact.release(entity,stack,at,Vec3.ZERO)!=null;
            if(!spawned)YukkuriWorldData.get(level).deferDrop(level,at,stack);
            GameplayLog.event(entity,"body","no-remains death drop item={} count={} spawned={}",stack.getItem(),stack.getCount(),spawned);
        }
        var head=entity.life().custody();
        if(head.junk()!=null&&head.releaseJunk(variant->YukkuriWorldData.get(level).dropDeathHeadwear(entity)))
            GameplayLog.event(entity,"headwear","junk death transfer item={} destination=world",JunkHeadwear.item().getItem());
        entity.treasure().mouthLost();
        entity.component(YukkuriComponents.MOUTH).remainsAcceptedItems();
        if(paperSheets>0)entity.life().clearPaperCoverForRemains();
        var found=entity.life().foundShelter();
        if(found!=null)found.release(entity.getUUID());
        settled=true;settledCause=internal;entity.syncBody();
        GameplayLog.event(entity,"body","death settled without remains; cause={} internal={} dropped={} stem={}",
                source==null?"none":source.getMsgId(),internal.isEmpty()?"none":internal,items.size(),!stems.isEmpty());
    }
    public CompoundTag save(){var tag=WoundTags.write(wounds);tag.putInt("Version",3);if(!wounds.isEmpty())WoundMigration.record(tag,
            WoundSurface.get(entity.subspecies().assetId()));tag.putInt("ReleaseCursor",releaseCursor);tag.putInt("HealthVersion",1);
        tag.putInt("Ticks",ticks);tag.putBoolean("Settled",settled);
        if(deathFood>=0)tag.putFloat("PendingFood",deathFood);
        if(entryFood>=0)tag.putFloat("EntryFood",entryFood);
        tag.putBoolean("FaceMarks",faceMarks);
        if(lastBurnAt>=0)tag.putLong("LastBurnAt",lastBurnAt);
        tag.putInt("Mold",mold);tag.putInt("MoldExposure",moldExposure);tag.putBoolean("CoreHurt",coreHurt);
        tag.putInt("MoldContact",moldContact);
        tag.putInt("NoticedMoldTier",noticedMoldTier);
                tag.putBoolean("FootBurned",footBurned);tag.putInt("FootScorch",footScorch);tag.putInt("Toxin",toxin);tag.putInt("MoldSpread",moldSpread);tag.putInt("HairLoss",hairLoss);
        tag.putInt("Dying",dying);tag.putString("DyingCause",dyingCause);
        if(!squeezeMarks.isEmpty())tag.put("SqueezeMarks",SqueezeMarksTags.write(squeezeMarks).getList("SqueezeMarks",10));
        if(keptGrip>0.001f)tag.putFloat("KeptGrip",keptGrip);
        if(keptClamp>0.001f)tag.putFloat("KeptClamp",keptClamp);
        return tag;}
    public void remapSurface(String previous){
        if(wounds.isEmpty()||previous.equals(entity.subspecies().assetId()))return;
        var old=WoundSurface.get(previous);var current=WoundSurface.get(entity.subspecies().assetId());
        for(int i=0;i<wounds.size();i++){var wound=wounds.get(i);if(!old.valid(wound))continue;
            var migrated=current.remap(wound,old.anchor(wound),old.normal(wound.triangle()),old.bounds());
            wounds.set(i,migrated);
        }
        refreshWounds();
    }
    public void load(CompoundTag tag){wound=Math.clamp(tag.getInt("Wound"),0,BodyConstants.WOUND_CAP);
        // Old Bandage time is deliberately ignored: loading a save must not restore the removed treatment.
        ticks=Math.max(0,tag.getInt("Ticks"));settled=tag.getBoolean("Settled");
        faceMarks=tag.getBoolean("FaceMarks");
        lastBurnAt=tag.contains("LastBurnAt")?tag.getLong("LastBurnAt"):-1;
        mold=Math.clamp(tag.getInt("Mold"),0,8);moldExposure=Math.clamp(tag.getInt("MoldExposure"),0,1199);
        moldContact=Math.clamp(tag.getInt("MoldContact"),0,MoldContagion.THRESHOLD);
        noticedMoldTier=Math.clamp(tag.getInt("NoticedMoldTier"),0,4);
        burns=Math.clamp(tag.getInt("Burns"),0,8);hairLoss=tag.getInt("HairLoss")&7;
        coreHurt=tag.getBoolean("CoreHurt");footBurned=tag.getBoolean("FootBurned");footScorch=Math.clamp(tag.getInt("FootScorch"),0,12);toxin=
                Math.clamp(tag.getInt("Toxin"),0,12);moldSpread=Math.clamp(tag.getInt("MoldSpread"),0,12000);
        dying=Math.clamp(tag.getInt("Dying"),0,DYING_TICKS);dyingCause=tag.getString("DyingCause");if(dying>0)coreHurt=true;
        releaseCursor=Math.max(0,tag.getInt("ReleaseCursor"));wounds.clear();var savedWounds=WoundTags.read(tag);
        if(!savedWounds.isEmpty()){var mesh=WoundSurface.get(entity.subspecies().assetId());for(var wound:savedWounds){var restored=
                WoundMigration.restore(entity.subspecies().assetId(),mesh,tag,wound);if(restored!=null&&mesh.valid(restored))wounds.add(restored);}}
        refreshWounds();
        squeezeMarks=SqueezeMarksTags.read(tag);
        keptGrip=SqueezeMarksTags.readKeptGrip(tag);keptClamp=SqueezeMarksTags.readKeptClamp(tag);
        enforceKeptWoundBound();
        sentSqueezeMarks=List.of();sentKeptGrip=-1f;sentKeptClamp=-1f;
        syncSqueezeMarksNow();
        entryFood=tag.contains("EntryFood")&&Float.isFinite(tag.getFloat("EntryFood"))?Math.max(0,tag.getFloat("EntryFood")):-1;
        deathFood=tag.contains("PendingFood")&&Float.isFinite(tag.getFloat("PendingFood"))?Math.max(0,tag.getFloat("PendingFood")):-1;
        if(dying>0&&deathFood<0)freezeFood();
        updateMobility();
    }
}
