package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.season.Season;
import io.github.longshou.mcyukkuri.season.Seasons;
import io.github.longshou.mcyukkuri.settlement.HabitatLife.Task;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/** Seasonal rest, sharing and winter quarrels delegated by HabitatLife. */
final class HabitatSeasonal {
    private final HabitatLife o;
    // Transient seasonal state: none of these fields changes the save format.
    private boolean shareLoaded;
    private BlockPos shareTo;
    private int shareCooldown,quarrelCooldown;
    private long siestaDay=-1;
    private boolean arrived;
    HabitatSeasonal(HabitatLife o) { this.o=o; }
    private ServerLevel level() { return o.level(); }
    void clock() {
        if(shareCooldown>0)shareCooldown--;
        if(quarrelCooldown>0)quarrelCooldown--;
    }
    void quarrelIfNeeded(ShelterBlockEntity value) { if(value!=null&&quarrelCooldown==0&&SettlementSeasons.is(o.entity(),Season.WINTER)&&value.food()==0
            &&o.entity().life().nutrition()<30)quarrel(value); }
    int quarrelCooldown() { return quarrelCooldown; }
    void quarrelCooldown(int ticks) { quarrelCooldown=ticks; }
    void resetLoad() { shareLoaded=false; }
    void clearShareTarget() { shareTo=null; }
    boolean canSiestaContinue() { return o.targetBlock()!=null&&SettlementSeasons.is(o.entity(),Season.SUMMER)&&Seasons.noon(level())&&!o.entity().life().hasUrgentNeed(); }
    boolean canStayContinue() { return o.homeStand()!=null&&SettlementSeasons.confined(o.entity())&&!o.entity().wintering().usesWinterStores()&&!o.entity().life().hasUrgentNeed(); }
    /** Winter famine: two starving housemates over empty stores snap at each other. Sacrifice for the family is not modelled yet (plan 2.4). */
    private void quarrel(ShelterBlockEntity value) {
        for(var id:value.residentIds()) {
            if(id.equals(o.entity().getUUID())||o.entity().getUUID().compareTo(id)>0)continue;
            if(!(level().getEntity(id) instanceof YukkuriEntity other)||!other.isAlive()||other.life().nutrition()>=30
                    ||other.habitat().quarrelCooldown()>0||o.entity().distanceToSqr(other)>256)continue;
            var relations=YukkuriWorldData.get(level());
            int loss=-YukkuriConfig.WINTER_QUARREL_PENALTY.get();
            relations.relate(o.entity().getUUID(),other.getUUID(),loss);relations.relate(other.getUUID(),o.entity().getUUID(),loss);
            boolean weaker=o.entity().life().nutrition()<=other.life().nutrition();
            Performances.play(o.entity(), "sad.winter_quarrel", Facts.of("mine").band(weaker?"weaker":"stronger"));Performances.play(other, "sad.winter_quarrel", Facts.of("mine").band(weaker?"stronger":"weaker"));
            quarrelCooldown=2400;other.habitat().quarrelCooldown(2400);return;
        }
    }
    /** A rest this body would take now: the task and the cell it holds in. */
    record Rest(Task task, BlockPos at) {}
    /** Read-only: the rest on offer (winter closed nest at the bed, or the summer noon siesta in shade), or null. Both only hold the animal in place; eating still comes first. */
    Rest lookRest(ShelterBlockEntity value) {
        if(!Seasons.enabled()||o.entity().profile().dangerToYukkuri()||o.entity().family().active()
                ||o.entity().independence().householdOuting()||o.entity().life().hasUrgentNeed())return null;
        if(value!=null&&!o.entity().wintering().usesWinterStores()&&SettlementSeasons.confined(o.entity()))
            return new Rest(Task.STAY,value.bed(o.entity().getUUID()));
        long day=level().getDayTime()/24000;
        if(siestaDay==day||!SettlementSeasons.is(o.entity(),Season.SUMMER)||!Seasons.noon(level())||level().isRaining()
                ||o.entity().life().nutrition()<30||o.entity().life().covered(o.entity().blockPosition()))return null;
        BlockPos shade=null;double best=Double.MAX_VALUE;
        for(var pos:BlockPos.betweenClosed(o.entity().blockPosition().offset(-6,-2,-6),o.entity().blockPosition().offset(6,2,6))) {
            double distance=pos.distSqr(o.entity().blockPosition());
            if(distance<best&&level().hasChunkAt(pos)&&o.entity().life().covered(pos)&&ShelterBlock.shelter(level(),pos)==null
                    &&o.entity().life().dryStand(pos)&&o.entity().life().reachable(pos,false)){shade=pos.immutable();best=distance;}
        }
        if(shade==null&&value!=null){BlockPos bed=value.bed(o.entity().getUUID());if(bed!=null&&o.entity().distanceToSqr(Vec3.atBottomCenterOf(bed))<=24*24)shade=bed;}
        return shade==null?null:new Rest(Task.SIESTA,shade);
    }
    /** The rest the look found is still one this body may take (it has no urgent need, and today's siesta is not yet spent). */
    boolean restHolds(Rest rest) {
        return !o.entity().life().hasUrgentNeed()&&(rest.task()!=Task.SIESTA||siestaDay!=level().getDayTime()/24000);
    }
    /** Whether a portion may be handed on now (the cooldown after the last one is over). */
    boolean shareReady() { return shareCooldown<=0; }
    /** Begins the rest {@link #lookRest} found. */
    void commitRest(Rest rest) {
        if(rest.task()==Task.SIESTA)siestaDay=level().getDayTime()/24000;
        o.task(rest.task());o.targetBlock(rest.at());o.resetTicks();arrived=false;
    }
    /** At a gathering, a household with plenty hands one real portion to the poorest other household of the group ({@link #lookShare}'s target). */
    void shareStart(BlockPos target) {
        // Nothing is taken yet: the portion leaves the own pile by real mouth contact once the errand is under way.
        shareTo=target;shareLoaded=false;o.resetContact();o.task(Task.SHARE);o.resetTicks();shareCooldown=YukkuriConfig.SHARE_COOLDOWN.get();
    }
    /** Read-only: the poorest other household's shelter this one would hand a portion to, or null. */
    BlockPos lookShare(ShelterBlockEntity value) {
        var group=o.entity().settlement().group();
        if(group==null||shareCooldown>0||!o.carrying().isEmpty()||o.entity().independence().householdOuting()
                ||o.entity().settlement().society().dejected()||!o.entity().settlement().duties().carrying().isEmpty()
                ||!EventHooks.canEntityGrief(level(),o.entity())||o.entity().life().energy()<35||o.entity().life().nutrition()<40||Migration.moving(group)||!SettlementSeasons.assembling(level(),group)
                ||value.food()<=value.occupants()*YukkuriConfig.SHARE_SURPLUS_PER_RESIDENT.get())return null;
        if(value.pile()==null)return null;
        ShelterBlockEntity best=null;
        var box=new AABB(group.center).inflate(40);
        var members=LoadedGroupMembers.query(level(),group.id,box,
                other->other!=o.entity()&&other.isAlive()&&group.id.equals(other.settlement().groupId()));
        var tiedMembers=new ArrayList<YukkuriEntity>();
        var tiedHomes=new HashSet<BlockPos>();
        var homesByMember=new IdentityHashMap<YukkuriEntity,ShelterBlockEntity>();
        for(var other:members) {
            var shelter=other.habitat().shelter();
            if(shelter==null||shelter.getBlockPos().equals(value.getBlockPos())||shelter.food()>=shelter.occupants()*YukkuriConfig.SHARE_NEED_PER_RESIDENT.get()
                    ||shelter.food()>=shelter.foodCapacity())continue;
            if(best==null||shelter.food()<best.food()) {
                best=shelter;tiedMembers.clear();tiedHomes.clear();homesByMember.clear();
            }
            if(shelter.food()==best.food()) {
                tiedMembers.add(other);tiedHomes.add(shelter.getBlockPos());homesByMember.put(other,shelter);
            }
        }
        if(tiedHomes.size()>1) {
            var ordered=LoadedGroupMembers.encounterOrder(level(),box,tiedMembers);
            best=ordered.isEmpty()?null:homesByMember.get(ordered.getFirst());
        }
        var bestPile=best==null?null:best.pile();
        if(bestPile==null||!value.hasFoodFor(o.entity())||!o.entity().life().reachable(bestPile.standCell(),false))return null;
        return best.getBlockPos();
    }
    void tickRest(ShelterBlockEntity value) {
        if(o.task()==Task.STAY&&value!=null&&o.entity().life().canEat()&&value.food()>0){o.task(Task.FOOD);o.targetBlock(value.bed(o.entity().getUUID()));o.resetTicks();return;}
        if(o.approach(o.targetBlock())) {
            if(!arrived){arrived=true;if(o.task()==Task.SIESTA)Performances.play(o.entity(),"body.siesta",Facts.of("siesta"));}
        }
        return;
    }
    void tickShare(ShelterBlockEntity value) {
        if(!shareLoaded) {
            var own=value==null?null:value.pile();
            if(own==null||value.food()<=value.occupants()*YukkuriConfig.SHARE_SURPLUS_PER_RESIDENT.get()){o.stop();return;}
            if(!o.mouth(own))return;
            var food=value.takeFood(o.entity());
            if(food.isEmpty()){o.stop();return;}
            o.carry(food);shareLoaded=true;o.resetContact();o.resetTicks();return;
        }
        var other=shareTo==null?null:ShelterBlock.shelter(level(),shareTo);
        var pile=other==null?null:other.ensurePile();
        if(pile==null){o.task(Task.DEPOSIT);o.resetTicks();return;}
        if(!o.mouth(pile))return;
        if(other.deposit(o.carrying())){o.carry(ItemStack.EMPTY);Performances.play(o.entity(), "joy.season_share", Facts.of("share_surplus"));o.stop();}
        else{o.task(Task.DEPOSIT);o.resetTicks();}
        return;
    }
}
