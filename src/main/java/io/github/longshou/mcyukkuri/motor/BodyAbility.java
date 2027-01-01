package io.github.longshou.mcyukkuri.motor;

import io.github.longshou.mcyukkuri.entity.SpeciesProfile;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.GrowthSize;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.motor.geom.AbilityMath;
import io.github.longshou.mcyukkuri.motor.geom.ArcSolver;
import io.github.longshou.mcyukkuri.motor.geom.Ballistic;
import io.github.longshou.mcyukkuri.motor.geom.BodyRollMath;
import io.github.longshou.mcyukkuri.motor.geom.Gait;
import java.util.Locale;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;

/** What one body can do right now: the S/E/H/I/F formulas over {@link AbilityTable} coefficients and {@link AbilityModifier} factors; the host load L is 1 when a caller knows none. */
public record BodyAbility(boolean canJump, double hopHeight, double hopReach, double hopSpeed, double leapSpeed, double stepUp,
                          double walkSpeed, double turnRate, double swimSpeed, double climbRise, double grip, double scale) {
    /** A body that carries nothing: the host load factor L stays 1. */
    public static BodyAbility of(YukkuriEntity body) { return of(body, 0); }

    /** Reads the ability of {@code body}, where {@code load} is the host's load in the units of L. The {@code scale} is S, which the arc solver uses for its minimum clearance. */
    public static BodyAbility of(YukkuriEntity body, double load) {
        AbilityMath.Values ability = values(body, load);
        double temperament = temperament(body);
        return new BodyAbility(ability.canJump(), ability.hopHeight(), ability.hopReach(), Gait.hop(ability.size(), temperament),
                Gait.leap(ability.size(), temperament), ability.stepUp(), Gait.walk(ability.walkSpeed(), temperament),
                ability.turnRate(), Gait.swim(ability.swimSpeed(), temperament), ability.climbRise(), ability.grip(),
                ability.size());
    }

    public static double fitness(YukkuriEntity body) { return fitnessAt(body, body.life().energy()); }

    /** The fitness this body would have at {@code energy}, health and pain as they are now. */
    public static double fitnessAt(YukkuriEntity body, double energy) {
        return AbilityMath.fitness(energy, body.getHealth(), body.getMaxHealth(),
                body.body().painSeverity(), body.body().footBurned(), AbilityTable.current(), AbilityModifier.of(body));
    }

    private static AbilityMath.Values values(YukkuriEntity body, double load) {
        return AbilityMath.compute(inputs(body, load), AbilityTable.current(), AbilityModifier.of(body));
    }

    /** Character and present mood: boldness sets the usual pace, a grieving or groggy body drags itself along. */
    public static double temperament(YukkuriEntity body) {
        return Gait.temperament(body.life().personality().boldness()) * body.mind().feeling().pace() * body.life().groggySpeed();
    }

    public static double growthPace(YukkuriEntity body) {
        var family = body.family();
        return GrowthSize.movement(family.stage(), family.scale(), body.profile().houseBody());
    }

    /** Energy below this is tired: the sleepy face and the worn gait begin together (see PresentationArbiter). */
    public static final double TIRED_ENERGY = 25;

    /** The one authority for a body with nothing to spare: starving (YukkuriLife.starving, the Weakness-effect state),
     *  badly hurt (health at or under a third) or exhausted (energy under {@link #TIRED_ENERGY}). It waddles at its ordinary
     *  walk at most: no request may ask it faster, and it cannot spring (see {@link #cannotSpring}). Light wounds and a full bowel do not count. */
    public static boolean frail(YukkuriEntity body) {
        return body.body().weak() || body.life().energy() < TIRED_ENERGY || body.life().starving();
    }

    /** Whether the body can show a joy reaction (a pleased face or hop) at all: awake and not lying down to sleep, with something to spare (not frail). */
    public static boolean canShowJoy(YukkuriEntity body) {
        return !body.life().goingToSleep() && !frail(body);
    }

    /** A panicking body that is merely tired (not weak, starving or foot-burned) pushes past fatigue to run for its life. */
    public static boolean runsOnAdrenaline(YukkuriEntity body) {
        return body.isPanicking() && !body.body().weak() && !body.life().starving() && !body.body().footBurned();
    }

    /** Whether any hop, run, vanilla step jump or in-place hop clip is shut to this body: frail (unless fleeing on adrenaline), or a baked sole. */
    public static boolean cannotSpring(YukkuriEntity body) {
        return body.body().footBurned() || frail(body) && !runsOnAdrenaline(body);
    }

    /** Slowing of a tired body not already weak (BodyLife slows a weak one) or fleeing on adrenaline: up to a quarter at no energy. */
    public static double fatigue(YukkuriEntity body) {
        if (body.body().weak() || runsOnAdrenaline(body)) return 1;
        return 1 - .25 * Math.clamp((TIRED_ENERGY - body.life().energy()) / TIRED_ENERGY, 0, 1);
    }

    /** Keep the goal's request intact for repaths. Convert it when vanilla consumes it. */
    public static double groundModifier(YukkuriEntity body, double request) {
        double attribute = body.getAttributeValue(Attributes.MOVEMENT_SPEED);
        if (attribute == 0) return request; // A dying body has no drive.
        if (frail(body) && !runsOnAdrenaline(body)) request = Math.min(request, 1);
        return groundModifier(attribute, request, groundPaceFactor(body));
    }

    /** A body at {@code attribute} walking {@code request} under {@code paceFactor}: the control value vanilla consumes. */
    public static double groundModifier(double attribute, double request, double paceFactor) {
        if (attribute == 0) return request;
        return Gait.groundControl(attribute * request, paceFactor) / attribute;
    }

    /** The pace factor of a body's ground: its temperament, what it carries and its species' walk factor (a slow species covers less ground). */
    public static double groundPaceFactor(YukkuriEntity body) {
        return temperament(body) * carrying(body) * AbilityModifier.of(body).factor("walk_speed") * body.conditions().effects().walk();
    }

    /** The dry ground this body covers in one tick at {@code request} (blocks). */
    public static double groundTravel(YukkuriEntity body, double request) {
        double attribute = body.getAttributeValue(Attributes.MOVEMENT_SPEED);
        return attribute == 0 ? 0 : Gait.travel(attribute * request, groundPaceFactor(body));
    }

    /** Honest expected horizontal travel pace (blocks/tick) at {@code request}, matching the frail cap, crawling gait and amphibious bed. */
    public static double expectedTravelPace(YukkuriEntity body, double request) {
        double req = frail(body) && !runsOnAdrenaline(body) ? Math.min(request, 1) : request;
        return body.crawler() || body.isCrawling()
                ? body.crawlSpeed() * body.species().stride(req)
                : groundTravel(body, req) * (body.profile().amphibious() && body.isInWaterOrBubble() ? 0.5 : 1.0);
    }

    public static double flightPace(YukkuriEntity body, double request) {
        if (frail(body) && !runsOnAdrenaline(body)) request = Math.min(request, 1);
        return Gait.flight(body.getAttributeValue(Attributes.FLYING_SPEED), request, growthPace(body), temperament(body))
                * body.species().stride(request) * (body.body().weak() ? .6 : fatigue(body)) * wingLift(body) * body.conditions().effects().walk();
    }

    /** A predator's wings are built for the chase: up to 1.4 times the common flier's pace, in proportion to its fitness (energy, health, pain), so a spent hunter has none of it. */
    public static double wingLift(YukkuriEntity body) {
        return body.profile().ecology() == SpeciesProfile.Ecology.PREDATOR ? 1 + .4 * fitness(body) : 1;
    }

    /** The highest flight displacement per tick the body can reach: the common flier's ceiling, lifted for a predator. */
    public static double flightCeiling(YukkuriEntity body) { return Gait.HUMAN_WALK * wingLift(body); }

    /** The share of a full flier this body has (0..1): only a species the data gives the {@code flight} capability flies,
     *  an adult at full fitness is 1, and a fledgling earns its wings with wing practice and fitness. */
    public static double flightCapability(YukkuriEntity body) {
        return AbilityMath.flightCapability(AbilityModifier.flag(body, AbilityModifier.FLIGHT),
                body.family().adult(), body.childhood().wingPractice(), fitness(body));
    }

    /** Whether the data gives this body's species the swim capability: it can cross open water to a goal by its own stroke. */
    public static boolean swims(YukkuriEntity body) { return AbilityModifier.flag(body, AbilityModifier.SWIM); }

    /** The pace it presses or swims with (blocks a tick): its swim speed in water, its walk speed out of it. */
    public double pace(boolean inWater) { return inWater ? swimSpeed : walkSpeed; }

    /** Vanilla stores ground velocity after friction. Recover its actual last ground step, rather than
     * relying on position/old-position whose sampling depends on the entity's tick order. */
    public static Vec3 groundMotion(YukkuriEntity body) {
        var below = body.getBlockPosBelowThatAffectsMyMovement();
        double friction = body.level().getBlockState(below).getFriction(body.level(), below, body);
        return body.getDeltaMovement().multiply(1, 0, 1).scale(1 / (friction * Ballistic.AIR_DRAG));
    }

    /** Energy one charged jump costs, made or missed. */
    public static final float CHARGE_COST = 6;

    /** Why this body cannot press low and spring right now, or null when it can: no jump in it (too young, worn out, weak, burnt feet,
     *  asleep, dying), about to give birth, carrying a young or a full mouth, or too little left to pay for the spring. */
    public static String chargeRefusal(YukkuriEntity body) {
        if (frail(body) || body.body().footBurned() || !of(body).canJump()) return "cannot_spring";
        if (body.family().nearTerm()) return "near_birth";
        if (!body.getPassengers().isEmpty() || ParentCarry.mouthCarrying(body) || body.component(YukkuriComponents.MOUTH).isStashedFull())
            return "laden";
        return body.life().energy() < CHARGE_COST ? "no_strength" : null;
    }

    /** The charged jump this body has now; meaningful only where {@link #chargeRefusal} names nothing. */
    public static AbilityMath.Charge charge(YukkuriEntity body) {
        var ability = of(body);
        return AbilityMath.charge(ability.hopHeight(), ability.hopReach(), body.species().traits().might());
    }

    /** How far into its own charged jump's range this body dares go (0..1): its boldness, all of it when it flees for its life. */
    public static double courage(YukkuriEntity body) {
        return body.isPanicking() ? 1 : body.life().personality().boldness() / 100.0;
    }

    /** The highest bank or ledge it can strain over by a hop and a hook of the braid (see {@link AbilityMath#scrambleRise}). */
    public double scrambleRise() { return AbilityMath.scrambleRise(hopHeight, climbRise); }

    /** Safe vertical ledge drop (blocks) for this body (see {@link AbilityMath#safeDrop}); less for young, never under one step. */
    public double safeDrop(boolean adult) { return AbilityMath.walkDrop(AbilityMath.safeDrop(scale, hopHeight, climbRise, adult)); }

    public double runningReach(double groundSpeed, double rise) {
        return ArcSolver.runningReach(hopHeight, hopReach, groundSpeed, rise, hopSpeed);
    }

    /** An adult's ram effort per stroke, from its current pace, fitness, size and species strength. */
    public static double bashPower(YukkuriEntity body) {
        var ability = of(body);
        return body.family().adult() && ability.canJump()
                ? ability.walkSpeed() * ability.scale() * ability.grip() * body.species().traits().might() : 0;
    }

    private static double bodyMass(YukkuriEntity body) {
        return body.getBbWidth() * body.getBbWidth() * body.getBbHeight();
    }

    /** The horizontal step a shove from {@code body} leaves on {@code peer}: the shover's own pace lifted by its
     *  mass ratio to the peer (half to twice) and its species' might, so a light prey skids further than a heavy one. */
    public static double shoveSpeed(YukkuriEntity body, YukkuriEntity peer) {
        double ratio = Math.clamp(bodyMass(body) / Math.max(1E-6, bodyMass(peer)), .5, 2);
        return of(body).walkSpeed() * (5 + 3 * ratio) * body.species().traits().might();
    }

    /** The speed (blocks a step) one planted step of a tottering body takes off the shove that threw it: two of its own strides, so a tired or
     *  hurt one goes farther, and less on slippery ground. */
    public static double footing(YukkuriEntity body) {
        var below = body.getBlockPosBelowThatAffectsMyMovement();
        double slip = body.level().getBlockState(below).getFriction(body.level(), below, body);
        return 2 * of(body).walkSpeed() * Math.clamp((1 - slip) / (1 - .6), .25, 1);
    }

    /** The upward launch of a blow that throws {@code peer} off its feet (a predator's wing swat): it peaks at a quarter to
     *  half a block, higher the lighter the peer is against {@code body} (the same half-to-twice mass ratio as
     *  {@link #shoveSpeed}) and the mightier {@code body}'s species; visibly airborne, always far under the 3-block fall line. */
    public static double tossLift(YukkuriEntity body, YukkuriEntity peer) {
        double ratio = Math.clamp(bodyMass(body) / Math.max(1E-6, bodyMass(peer)), .5, 2);
        return Ballistic.launchFor((.25 + .25 * (ratio - .5) / 1.5) * body.species().traits().might());
    }

    /** Probability {@code [0, 1]} that a wing swat from {@code hunter} flips {@code target} supine (size-gap gated:
     *  similar-sized adults stay on their feet with a blunt shove; much smaller prey tumble onto their back). */
    public static double swatKnockdownChance(YukkuriEntity hunter, YukkuriEntity target) {
        return BodyRollMath.swatKnockdownChance(bodyMass(hunter), bodyMass(target),
                hunter.species().traits().might(), target.species().traits().might(), target.body().healthRatio());
    }

    /** Whether a wing swat from {@code hunter} knocks {@code target} supine for a draw {@code roll} in {@code [0, 1)}. */
    public static boolean swatKnocksDown(YukkuriEntity hunter, YukkuriEntity target, double roll) {
        double chance = swatKnockdownChance(hunter, target);
        return chance > 0 && roll < chance;
    }

    /** Holding a body scales Walk and Swim by {@code 1 - .5 * heldWidth / carrierWidth}. */
    public static double carrying(YukkuriEntity body) {
        for (var passenger : body.getPassengers())
            if (passenger instanceof YukkuriEntity held) return 1 - .5 * held.getBbWidth() / Math.max(1E-6, body.getBbWidth());
        return 1;
    }

    /** The parameter fingerprint of the loaded ability data, for the {@code body.ability} readout. */
    public String fingerprint() { return AbilityTable.fingerprint(); }

    /** Every value plus the data fingerprint. */
    public String detail() {
        return String.format(Locale.ROOT,
                "%s h=%.2f r=%.2f s=%.2f walk=%.3f turn=%.1f swim=%.3f climb=%.2f grip=%.2f S=%.2f fp=%s",
                canJump ? "can_jump" : "cannot_jump", hopHeight, hopReach, stepUp, walkSpeed, turnRate, swimSpeed,
                climbRise, grip, scale, fingerprint());
    }

    private static AbilityMath.Inputs inputs(YukkuriEntity body, double load) {
        var condition = body.body();
        return new AbilityMath.Inputs(body.growthScale() * body.getScale(), body.life().energy(), body.getHealth(),
                body.getMaxHealth(), condition.painSeverity(), condition.footBurned(),
                body.family().adult() || body.childhood().canJump(), condition.dying(), body.life().isSleeping(), load, cannotSpring(body));
    }
}
