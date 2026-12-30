package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** Delegated life state; persistence stays in the original YukkuriLife compound. */
final class LifeDoses {
    private final YukkuriLife o;
    LifeDoses(YukkuriLife o) { this.o = o; }

    private int spicyTicks, sprayDelay, drugSleep;
    private int leakCooldown, flourDoses, flourWindow, sinceFlour;
    private boolean addicted, returnDoseBottle;
    int spicyTicks(){return spicyTicks;}

    int sprayDelay(){return sprayDelay;}

    int drugSleep(){return drugSleep;}

    void drink(float relief){o.relieveDryness(relief);spicyTicks=Math.max(0,spicyTicks-Math.round(relief*4));o.drank();}

    boolean canTakeDose(ItemStack dose){return Consumables.oral(dose)&&!o.entity().family().awaitingLanding()&&o.mouth().isEmpty()&&o.mealTicks()==0&&o.entity().isAlive()&&!o.entity().inert()
            &&!o.entity().isPanicking()&&!o.entity().isCommandPlaying()&&!o.entity().operations().active()&&!o.isSleeping()&&!o.entity().isInWaterOrBubble()&&Consumables.applicable(o.entity(),dose);}

    boolean beginDose(ItemStack one,UUID player,boolean returnBottle){
        if(one.getCount()!=1||!canTakeDose(one)||!o.beginDoseMeal(one, player, returnBottle))return false;
        o.beginConsumption();o.entity().family().stop();o.entity().social().stop();o.entity().groupInteraction().stop();o.entity().playLife().stop();
        o.entity().getNavigation().stop();o.entity().setPersistenceRequired();return true;
    }

    boolean canSpray(){return o.entity().isAlive()&&!o.entity().inert()&&!o.entity().isPanicking()&&!o.entity().isCommandPlaying()&&!o.entity().operations().active()
            &&!o.isSleeping()&&!o.entity().isInWaterOrBubble()&&!o.entity().isOnFire()&&sprayDelay==0&&drugSleep==0;}

    boolean sedated(){return sprayDelay>0||drugSleep>0;}

    void shortenDrugSleep(int ticks){if(drugSleep>ticks)drugSleep=Math.max(ticks,0);}

    int distress(){return o.entity().mind().stressView();}

    boolean involuntaryRelease(String cause, boolean force){
        if(o.entity().level().isClientSide||!o.entity().isAlive()||leakCooldown>0||o.bowel()<15||o.entity().isInWaterOrBubble()||o.entity().getVehicle()!=null&&!force)return false;
        if(!force&&o.entity().getRandom().nextFloat()>=Math.min(1f,.3f+o.bowel()/100f))return false;
        // Stuck fast, or held in by a cloth swaddle: nothing comes out.
        if(o.wrapStuck()||o.entity().pet().care().swaddled())return false;
        // A closed leaf swaddle catches it: the load goes into the wrap instead of onto the ground (family/LeafSwaddle).
        if(o.entity().leafSwaddle().catchesRelease()){if(!o.entity().leafSwaddle().soil("involuntary:"+cause))return false;leakCooldown=2400;return true;}
        Vec3 outlet=ToiletContact.anus(o.entity(),0);
        if(outlet==null)outlet=o.entity().position().add(0,.05,0);
        if(!ToiletContact.drop(o.entity(),outlet))return false;
        o.leaked();leakCooldown=2400;
        Performances.play(o.entity(), "sad.leak", Facts.of("leak"));
        return true;
    }

    boolean addicted(){return addicted;}
    boolean withdrawing(){return addicted&&sinceFlour>6000;}

    int flourDoses(){return flourDoses;}

    int sinceFlour(){return sinceFlour;}

    boolean takeFlour(){
        o.addNutrition(8);o.increaseDryness(20);
        flourDoses++;flourWindow=2400;sinceFlour=0;
        if(!addicted&&flourDoses>=3){addicted=true;Performances.play(o.entity(),"body.flour_craving",Facts.of("craving"));}
        return true;
    }

    void emotionTick(){
        if(leakCooldown>0)leakCooldown--;
        if(o.entity().tickCount%100==0&&distress()>=YukkuriLife.DISTRESS_LEAK)involuntaryRelease("distress",false);
        if(flourWindow>0&&--flourWindow==0)flourDoses=0;
        if(sinceFlour<1000000)sinceFlour++;
        if(addicted){
            // Withdrawal: shaking, restless, more stress, every half minute; after two game days clean the habit is gone.
            if(withdrawing()&&sinceFlour%600==0){o.entity().mind().add(2,"flour_withdrawal");if(!o.isSleeping())Performances.play(o.entity(), "sad.flour_craving", Facts.of("craving"));}
            if(sinceFlour>48000){addicted=false;flourDoses=0;}
        }
    }

    boolean spray(){
        if(!canSpray())return false;
        o.entity().playAction("doze_off");
        o.interrupt();sprayDelay=90;o.entity().setPersistenceRequired();Performances.play(o.entity(),"body.spray_drowsy",Facts.of("spray_drowsy"));
        o.level().sendParticles(ParticleTypes.CLOUD,o.entity().getX(),o.entity().getEyeY(),o.entity().getZ(),8,.15,.08,.15,.015);return true;
    }
    void tickSpice() { if(spicyTicks>0&&--spicyTicks%80==0)o.entity().body().irritated(); }
    void tickSpray() {
        if(sprayDelay>0&&--sprayDelay==0){o.interrupt();drugSleep=400;o.beginDrugSleep();o.entity().family().stop();o.entity().social().stop();o.entity().groupInteraction().stop();
                o.entity().playLife().stop();}
    }
    private long drugCounted = -1;
    /** The drug wears off once a tick, whether the body lies in its own sleep or is held, strapped or broken down meanwhile. */
    void tickDrugSleep() {
        long now = o.level().getGameTime();
        if (drugSleep == 0 || drugCounted == now) return;
        drugCounted = now;
        drugSleep--;
    }
    void clearDrugSleep() { drugSleep = 0; }
    void spicyTicks(int ticks) { spicyTicks = ticks; }
    boolean returnBottle() { return returnDoseBottle; }
    void returnBottle(boolean value) { returnDoseBottle = value; }
    void clearReturnBottle() { returnDoseBottle = false; }
    void stopSedation() { sprayDelay = drugSleep = 0; }
    void save(CompoundTag tag) { tag.putInt("SpicyTicks",spicyTicks);tag.putInt("SprayDelay",sprayDelay);tag.putInt("DrugSleep",drugSleep);tag.putInt("LeakCooldown",leakCooldown);
            tag.putInt("FlourDoses",flourDoses);tag.putInt("FlourWindow",flourWindow);tag.putInt("SinceFlour",sinceFlour);tag.putBoolean("Addicted",addicted);
            tag.putBoolean("ReturnDoseBottle",returnDoseBottle); }
    void load(CompoundTag tag) { spicyTicks=Math.clamp(tag.getInt("SpicyTicks"),0,240);sprayDelay=Math.clamp(tag.getInt("SprayDelay"),0,90);
            drugSleep=Math.clamp(tag.getInt("DrugSleep"),0,600);leakCooldown=Math.clamp(tag.getInt("LeakCooldown"),0,2400);flourDoses=Math.clamp(tag.getInt("FlourDoses"),0,16);
            flourWindow=Math.clamp(tag.getInt("FlourWindow"),0,2400);sinceFlour=Math.max(0,tag.getInt("SinceFlour"));addicted=tag.getBoolean("Addicted");
            returnDoseBottle=tag.getBoolean("ReturnDoseBottle"); }

}
