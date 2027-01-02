package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.motor.Attach;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.motor.action.Climb;
import io.github.longshou.mcyukkuri.motor.action.Swim;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import io.github.longshou.mcyukkuri.perception.Senses;

/**
 * Real immersion, its phases and calls for help, and the breath after reaching safety; never damage immunity (YukkuriLife
 * applies the immersion damage). It never moves the body: the water's lift is the motor's, the way out is the EscapeWater
 * intent's ({@link #struggles}).
 */
public final class WaterDistress {
    /** Below this energy a body in water is spent. */
    public static final int SPENT_ENERGY = 20;
    public enum Phase {
        IDLE, IMPACT, STRUGGLE, EXHAUSTED, RECOVER;

        static Phase entry(boolean airborneDry, int pendingPlunge, boolean eyesUnder) {
            return airborneDry || pendingPlunge > 0 || eyesUnder ? IMPACT : STRUGGLE;
        }
    }
    enum BankFooting {
        AIR, EDGE, STAND;

        static BankFooting of(boolean onGround, boolean wholeFootprintDryAndSupported) {
            if (!onGround) return AIR;
            return wholeFootprintDryAndSupported ? STAND : EDGE;
        }

        static boolean safeDrinkWater(boolean solidFloor, boolean dropsDown) {
            return solidFloor && !dropsDown;
        }

        static boolean walkOutAllowed(boolean inWater, boolean stillSource) {
            return !inWater || stillSource;
        }

        /** Height sampled for bank-water checks along a step: on an upward step feet still cross at {@code fromY} before rising. */
        static double dryCheckY(double fromY, double sampleY) {
            return Math.min(fromY, sampleY);
        }
    }
    /** A fall in the water that is over within a couple of seconds (a step off a bank edge) leaves no fright; a real struggle starts here. */
    private static final int SHAKEN_FROM=60;
    private final YukkuriEntity entity;
    private Phase phase=Phase.IDLE;
    private int phaseTicks, immersionTicks, callWait, pendingPlunge, drySupportTicks;
    /** Set by a deliberate step into the water (a swim to the hat): nobody is asked for help until it is worn out or back ashore. */
    private boolean wading;
    /** A fall, throw or missed hop startled it on entry. Even a deliberate swim becomes distress at exhaustion. */
    private boolean startled;
    /** The last dry tick had her off the ground (a fall, a missed hop): the tick she meets water she falls in. */
    private boolean airborneDry;
    /** Chen occasionally slaps water with her tails for this immersion (rolled once on entry, else body-only flail). */
    private boolean tailFlail;
    /** Authored plunge/impact clip for the current fall or IMPACT phase (defaults to {@link YukkuriAction#WATER_PLUNGE}). */
    private YukkuriAction impactClip=YukkuriAction.WATER_PLUNGE;
    private boolean impactLogged;
    private long enteredTick=Long.MIN_VALUE;
    private long lastTick=Long.MIN_VALUE, closedTick=Long.MIN_VALUE;
    private ServerLevel lastLevel;
    private long threatTick=Long.MIN_VALUE;
    private ServerLevel threatLevel;
    private boolean cachedThreat;
    public WaterDistress(YukkuriEntity entity){this.entity=entity;}
    private ServerLevel level(){return (ServerLevel)entity.level();}
    public Phase phase(){return phase;}
    public int phaseTicks(){return phaseTicks;}
    public int immersionTicks(){return immersionTicks;}
    public boolean startled(){return startled;}
    public boolean tailFlail(){return tailFlail;}
    public YukkuriAction impactClip(){return impactClip;}
    private int impactLength(){return ClipMarkers.of(impactClip.id()).length();}
    /** Its water incident ended (the breath after it included) within the last {@code ticks}. */
    public boolean closedWithin(long ticks){return closedTick!=Long.MIN_VALUE&&entity.level().getGameTime()-closedTick<=ticks;}
    public boolean active(){return phase!=Phase.IDLE;}
    BankFooting bankFooting() {
        boolean grounded = entity.onGround();
        return BankFooting.of(grounded, grounded && SurfaceApproach.stands(entity, entity.position()));
    }
    /** Paid swimming effort: read from the body's running Swim. */
    public boolean effort(){return entity.isInWaterOrBubble()&&!entity.predatorFlying()&&!entity.family().flying()
            &&entity.motor().current() instanceof Swim swim&&swim.pushing();}
    /** Server-side status readout; no target search or rescue state changes are performed here. */
    public String statusDetail(){
        return "phase="+phase+" phaseTicks="+phaseTicks+" immersion="+immersionTicks+" energy="+entity.life().energy()+" air="+entity.getAirSupply();
    }
    /** Called where a body really falls in: it shows the plunge pose until it touches the water. */
    public void wade(){wading=true;}
    public void plunge(){plunge(YukkuriAction.WATER_PLUNGE);}
    /** Called where a body is thrown or falls in with a specific authored impact clip (e.g. {@link YukkuriAction#BOAT_THROWN}). */
    public void plunge(YukkuriAction clip){
        if(entity.level().isClientSide||entity.profile().amphibious())return;
        impactClip=clip==null?YukkuriAction.WATER_PLUNGE:clip;
        impactLogged=false;
        pendingPlunge=impactLength();
        enteredTick=entity.level().getGameTime();
        GameplayLog.limited(entity, "water", "plunge", 200,
                "body fell immersed={} phase={} clip={}", () -> new Object[]{entity.isInWaterOrBubble(), phase, impactClip.id()});
        if(entity.isInWaterOrBubble()&&(phase==Phase.IDLE||phase==Phase.RECOVER))enterWater();
    }
    /** Logs once when a caller-supplied plunge clip (such as {@link YukkuriAction#BOAT_THROWN}) is actually published. */
    public void observePresentation(String clip, long start, String shown){
        if(impactLogged||impactClip==YukkuriAction.WATER_PLUNGE||!impactClip.id().equals(clip))return;
        impactLogged=true;
        GameplayLog.event(entity,"water","thrown clip={} start={} face={} phase={} ticks={}",
                clip,start,shown,airbornePlunge()?"FALLING":phase.name(),impactLength());
    }
    public boolean airbornePlunge(){return pendingPlunge>0&&!entity.isInWaterOrBubble()&&!entity.onGround()
            &&!entity.family().flying();}
    public int airbornePlungeTicks(){int len=impactLength();return Math.clamp(len-pendingPlunge,0,len);}
    public String activity(){return switch(phase){
        case IDLE->Behaviors.IDLE;case IMPACT->Behaviors.WATER_IMPACT;case STRUGGLE->Behaviors.WATER_STRUGGLE;
        case EXHAUSTED->Behaviors.WATER_EXHAUSTED;case RECOVER->Behaviors.WATER_RECOVER;
    };}
    private void set(Phase next){
        if(phase!=next){
            Phase before = phase; int elapsed = phaseTicks;
            phase=next;phaseTicks=0;
            if(next==Phase.EXHAUSTED)startled=true;
            if(next==Phase.IDLE)tailFlail=false;
            if(next!=Phase.IMPACT&&pendingPlunge==0){impactClip=YukkuriAction.WATER_PLUNGE;impactLogged=false;}
            if(before==Phase.RECOVER&&next==Phase.IDLE)closedTick=entity.level().getGameTime();
            if(next==Phase.RECOVER&&!entity.profile().aquatic()&&(startled&&immersionTicks>=SHAKEN_FROM||before==Phase.EXHAUSTED))shaken(before);
            GameplayLog.limited(entity, "water", "phase." + next, 200,
                    "phase={} -> {} previousTicks={} immersion={} energy={} air={} sheltered={}", () -> new Object[]{
                        before, next, elapsed, immersionTicks, entity.life().energy(), entity.getAirSupply(), Attach.sheltered(entity)});
        }
    }
    /**
     * Safe on dry ground after a real struggle: a land creature is shaken (a fright course, so it neither sings nor plays at once, and shows
     * the aftermath). How shaken follows how long it fought and whether it was spent; how long it lasts follows its boldness and self-control.
     */
    private void shaken(Phase before){
        float fought=Mth.clamp((immersionTicks-SHAKEN_FROM)/500f,0,1);
        entity.mind().feeling().begin(EmotionCourse.Kind.TERROR,.15f+.3f*fought+(before==Phase.EXHAUSTED?.2f:0),null,entity.blockPosition());
    }
    private void enterWater(){
        startled=!wading;
        var action=entity.motor().current();
        var owner=entity.motor().owner();
        tailFlail = entity.getVariant() == YukkuriVariant.CHEN
                && entity.getRandom().nextFloat() < 0.25f + 0.15f * (entity.life().personality().boldness() / 100f);
        GameplayLog.event(entity,"water","entered at={} action={} owner={} last={} velocity={} tail={}",
                GameplayLog.at(entity.position()),action==null?"none":action.id(),owner==null?"none":owner.ownerId(),
                entity.motor().lastDetail(),GameplayLog.at(entity.getDeltaMovement()),tailFlail);
        int elapsed=impactClip!=YukkuriAction.WATER_PLUNGE&&pendingPlunge>0?airbornePlungeTicks():0;
        immersionTicks=0;set(Phase.entry(airborneDry,pendingPlunge,entity.isEyeInFluid(FluidTags.WATER)));pendingPlunge=0;
        if(phase==Phase.IMPACT&&elapsed>0)phaseTicks=Math.min(elapsed,Math.max(0,impactLength()-1));
        if(phase!=Phase.IMPACT){impactClip=YukkuriAction.WATER_PLUNGE;impactLogged=false;}
        enteredTick=entity.level().getGameTime();
        if(!entity.inert()){entity.life().wakeForDanger("water");if(!entity.predatorFlying())entity.getNavigation().stop();}
    }
    /** Entity-owned server clock, including disabled AI. YukkuriLife alone applies immersion damage. */
    public void tick(){
        if(entity.level().isClientSide||!entity.isAlive())return;
        if(entity.profile().amphibious()){
            if(phase!=Phase.IDLE||immersionTicks!=0||pendingPlunge!=0||wading||startled){
                phase=Phase.IDLE;phaseTicks=immersionTicks=pendingPlunge=drySupportTicks=0;wading=startled=tailFlail=false;
                impactClip=YukkuriAction.WATER_PLUNGE;impactLogged=false;
            }
            return;
        }
        var current=level();long now=current.getGameTime();
        if(lastLevel==current&&lastTick==now)return;lastLevel=current;lastTick=now;
        boolean sameTick=enteredTick==now;
        if(callWait>0)callWait--;
        if(!sameTick&&pendingPlunge>0&&--pendingPlunge==0&&phase!=Phase.IMPACT){impactClip=YukkuriAction.WATER_PLUNGE;impactLogged=false;}
        if(!sameTick)phaseTicks++;
        if(entity.isInWaterOrBubble()){
            drySupportTicks=0;
            if(phase==Phase.IDLE||phase==Phase.RECOVER)enterWater();
            shedHeadRiders();
            airborneDry=false;
            immersionTicks=Math.min(24000,immersionTicks+1);
            if(phase==Phase.IMPACT&&phaseTicks>=impactLength())set(Phase.STRUGGLE);
            if(phase!=Phase.IMPACT&&worn())set(Phase.EXHAUSTED);
            if(!entity.inert()&&!entity.isCommandPlaying()&&!entity.operations().active()
                    &&callWait==0&&phase!=Phase.IMPACT&&(!entity.profile().aquatic()&&!wading||phase==Phase.EXHAUSTED||entity.family().stemChoicePending())){entity.speak("water_help");callWait=phase==Phase.EXHAUSTED?90:55;}
            return;
        }
        if(wading&&immersionTicks>0)wading=false;
        airborneDry=!entity.onGround()&&!entity.isPassenger();
        // An upward flight or airborne tumble is not a completed rescue; standing on dry ground or aboard (a dry hat, a carrier) is.
        if(phase==Phase.IMPACT||phase==Phase.STRUGGLE||phase==Phase.EXHAUSTED){
            if(entity.predatorFlying()||entity.family().flying()||!entity.isPassenger()&&bankFooting()!=BankFooting.STAND){drySupportTicks=0;return;}
            if(++drySupportTicks<3)return;
            set(Phase.RECOVER);
        }
        if(phase==Phase.RECOVER&&realThreat()){set(Phase.IDLE);return;}
        if(phase==Phase.RECOVER&&phaseTicks>=56){
            set(Phase.IDLE);immersionTicks=0;
        }
    }
    /**
     * A carrier that falls in (airborne on contact) or whose head goes under loses the young on her head: they drop into the water
     * with her and then escape or are rescued like any thrown rider. Swimming or wading with her head clear sheds none;
     * braid- and mouth-held young are not touched here.
     */
    private void shedHeadRiders(){
        if(!entity.isVehicle()||entity.isPassenger()||!airborneDry&&!entity.isEyeInFluid(FluidTags.WATER))return;
        ParentCarry.shedHead(entity,entity.getDeltaMovement().scale(.5),airborneDry?"carrier_fell_in":"carrier_eyes_under");
    }
    /** Really worn now, from the body's own state: its energy is nearly spent, or its vanilla breath is gone (its head has been under
     *  the water long enough). Immersion time alone is not exhaustion. */
    private boolean worn(){return entity.life().energy()<SPENT_ENERGY||entity.getAirSupply()<=0;}
    /** The body cuts its recovery short for something of its own on the bank (shaking the water off): the water no longer shows on it,
     *  and the incident counts as closed now. */
    public void endBreath(){
        if(phase!=Phase.RECOVER)return;
        set(Phase.IDLE);immersionTicks=0;
    }
    /** A short recovery may interrupt leisure, but never an urgent need, threat escape, player command or a young of hers crying
     *  for help in the water. */
    public boolean restingBreath(){
        return phase==Phase.RECOVER&&phaseTicks<32&&!entity.inert()&&!entity.isCommandPlaying()
                &&!entity.operations().active()&&!realThreat()&&!youngInWater()
                &&!entity.life().hasUrgentNeed()&&!entity.family().flying()&&!entity.predatorFlying();
    }
    private boolean youngInWater(){
        return Senses.withinReach(level(),entity.getEyePosition(),Cue.WATER_SPLASH,entity).stream()
                .anyMatch(young->young.isAlive()&&young.isInWaterOrBubble()&&!young.family().adult()
                        &&Bonds.parentOf(entity,young)
                        &&(Senses.sees(entity,young)||Senses.hears(entity,young.getEyePosition(),null,Cue.WATER_SPLASH)));
    }
    /**
     * The escape goal's question, asked once a tick in water: may the body work its way out now? Not while the plunge's
     * impact lasts, nor with its AI off, a command or an operation playing, while it flies or while something carries it (its
     * carrier or host moves it). Updates the phases first.
     */
    public boolean struggles(){
        if(entity.level().isClientSide||entity.profile().amphibious()||!(escaping()||climbing())||entity.isPassenger()||entity.inert()||entity.isCommandPlaying()
                ||entity.operations().active()||entity.predatorFlying()||entity.family().flying())return false;
        tick();
        return phase!=Phase.IMPACT||!entity.isInWaterOrBubble();
    }
    /** A grounded body still over the bank lip has one land step left in the same escape. */
    public boolean escaping(){return !entity.profile().amphibious()&&(entity.isInWaterOrBubble()||!entity.isPassenger()
            &&(phase==Phase.IMPACT||phase==Phase.STRUGGLE||phase==Phase.EXHAUSTED)&&bankFooting()==BankFooting.EDGE);}
    /** Mid-climb out of the water: lifting the body clear of it does not end the escape, the climb does. */
    public boolean climbing(){return entity.motor().current() instanceof Climb;}
    private boolean realThreat(){
        if(entity.isOnFire())return true;
        var attacker=entity.getLastHurtByMob();
        if(attacker!=null&&attacker.isAlive()&&entity.distanceToSqr(attacker)<=64)return true;
        var current=level();long now=current.getGameTime();
        if(threatLevel==current&&threatTick==now)return cachedThreat;
        threatLevel=current;threatTick=now;
        return cachedThreat=!current.getEntitiesOfClass(LivingEntity.class,entity.getBoundingBox().inflate(6,3,6),
                other->other!=entity&&other.isAlive()&&(other instanceof Enemy
                        ||other instanceof YukkuriEntity y&&y.profile().dangerToYukkuri())&&Senses.sees(entity,other)).isEmpty();
    }
    public CompoundTag save(){
        var tag=new CompoundTag();tag.putString("Phase",phase.name());tag.putInt("PhaseTicks",phaseTicks);
        tag.putInt("Immersion",immersionTicks);
        tag.putBoolean("Startled",startled);
        tag.putInt("PendingPlunge",pendingPlunge);
        tag.putBoolean("TailFlail",tailFlail);
        if(impactClip!=YukkuriAction.WATER_PLUNGE)tag.putString("ImpactClip",impactClip.id());
        return tag;
    }
    public void load(CompoundTag tag){
        try{phase=Phase.valueOf(tag.getString("Phase"));}catch(IllegalArgumentException ex){phase=Phase.IDLE;}
        phaseTicks=Math.clamp(tag.getInt("PhaseTicks"),0,24000);immersionTicks=Math.clamp(tag.getInt("Immersion"),0,24000);
        startled=tag.getBoolean("Startled");
        drySupportTicks=0;
        impactClip=tag.contains("ImpactClip")?YukkuriAction.byId(tag.getString("ImpactClip")).orElse(YukkuriAction.WATER_PLUNGE):YukkuriAction.WATER_PLUNGE;
        pendingPlunge=Math.clamp(tag.getInt("PendingPlunge"),0,impactLength());
        if(phase!=Phase.IMPACT&&pendingPlunge==0)impactClip=YukkuriAction.WATER_PLUNGE;
        impactLogged=true;enteredTick=Long.MIN_VALUE;
        tailFlail=tag.getBoolean("TailFlail")&&entity.getVariant()==YukkuriVariant.CHEN;
        callWait=0;lastLevel=threatLevel=null;lastTick=threatTick=Long.MIN_VALUE;
    }
}
