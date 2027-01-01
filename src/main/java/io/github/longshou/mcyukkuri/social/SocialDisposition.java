package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.SpeciesTraits;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.headwear.Recognition;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData.Relation;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.pet.BadgeGrade;
import io.github.longshou.mcyukkuri.pet.social.BadgeSocial;
import io.github.longshou.mcyukkuri.settlement.Rumours;
import io.github.longshou.mcyukkuri.status.Identity;
import java.util.Locale;
import net.minecraft.world.entity.Entity;

/** Interaction-time reads routed through {@link Disposition}. The inputs remain with their existing owners. */
public final class SocialDisposition {
    private static final double DAY = 24000;

    private SocialDisposition() {}

    public enum Response {
        CALM, GRATEFUL, GUARDED, DEFIANT, SULKY;

        public String id() { return name().toLowerCase(Locale.ROOT); }
    }

    /** A read of the existing values before contact changes them. */
    public record Contact(double esteem, double wariness, double insistence, int closeness, int fear) {
        public Response response(boolean welcome) {
            if (wariness >= .65) return Response.GUARDED;
            if (insistence >= .52) return Response.DEFIANT;
            if (welcome && closeness >= BondLevels.TRUST_FAMILIAR) return Response.GRATEFUL;
            return welcome ? Response.CALM : Response.SULKY;
        }
    }

    public static Contact contact(YukkuriEntity entity, Entity other) {
        var personality = entity.life().personality();
        var relation = personality.relation(other == null ? null : other.getUUID());
        double esteem = selfEsteem(entity);
        double wary;
        if (other == null) wary = wariness(entity, relation);
        else if (other instanceof YukkuriEntity peer) wary = peerWariness(entity, peer, relation);
        else wary = humanWariness(entity, other, relation);
        return new Contact(esteem, wary, insistence(personality, esteem, wary, relation), relation.closeness(), relation.fear());
    }

    /** Group classification for {@link Disposition}: slave overrides identity so subdued slaves never look down. */
    public static Disposition.Group group(YukkuriEntity entity) {
        if (entity.settlement().society().slave()) return Disposition.Group.SLAVE;
        Identity id = entity.status().identity();
        if (id.wild()) return Disposition.Group.WILD;
        if (id == Identity.STRAY) return Disposition.Group.STRAY;
        if (id.companion() || id == Identity.OWNED) return Disposition.Group.OWNED;
        return Disposition.Group.OTHER;
    }

    /** Small species lean derived from existing SpeciesTraits coefficients. */
    public static Disposition.SpeciesLean speciesLean(YukkuriEntity entity) {
        var traits = SpeciesTraits.of(entity.getVariant());
        return Disposition.SpeciesLean.of(traits.provoke(), traits.bullied(), traits.affection(), traits.might(), traits.chore());
    }

    /** Age factor in [0, 1] from FamilyLife.Stage. */
    public static double grown(YukkuriEntity entity) {
        return switch (entity.family().stage()) {
            case BABY -> 0;
            case JUVENILE -> .5;
            case ADULT -> 1;
        };
    }

    /** Builds the single {@link Disposition.Inputs} snapshot from existing owners. */
    public static Disposition.Inputs inputs(YukkuriEntity entity, Entity other, Relation relation, Disposition.Target target, boolean tool) {
        var personality = entity.life().personality();
        java.util.UUID id = other == null ? null : other.getUUID();
        boolean owned = id != null && entity.pet().ownedBy(id);
        int fear = relation.fear();
        if (!owned && target == Disposition.Target.PERSON && entity.pet().isPet() && entity.pet().owner() != null) {
            fear = Math.max(fear, (int) Math.round(ownerDread(entity, entity.pet().owner()) * 60));
        }
        String harmed = id == null ? "" : entity.danger().offenseOf(id).victimKind();
        boolean harmedSelf = "struck_me".equals(harmed);
        boolean harmedKin = "struck_kin".equals(harmed) || "killed_kin".equals(harmed);
        return new Disposition.Inputs(personality.temperament(), group(entity), speciesLean(entity), grown(entity),
                relation.closeness(), fear, harmedSelf, harmedKin,
                selfEsteem(entity), entity.mind().unease(), entity.body().healthRatio(),
                owned ? ownerTie(entity) : 0, owned ? ownerDread(entity, id) : 0, target, tool);
    }

    private static Disposition.Target targetOf(YukkuriEntity entity, Entity other) {
        if (other instanceof YukkuriEntity peer)
            return peer.profile().dangerToYukkuri() && !entity.profile().dangerToYukkuri()
                    ? Disposition.Target.PREDATOR : Disposition.Target.PEER;
        return Disposition.Target.PERSON;
    }

    public static Disposition.Answer disposition(YukkuriEntity entity, Entity other) {
        return disposition(entity, other, entity.life().personality().relation(other == null ? null : other.getUUID()),
                targetOf(entity, other), false);
    }

    public static Disposition.Answer disposition(YukkuriEntity entity, Entity other, Relation relation, Disposition.Target target, boolean tool) {
        return Disposition.reckon(inputs(entity, other, relation, target, tool));
    }

    /** Tool or unknown-object disposition using the same reckoning. */
    public static Disposition.Answer thingDisposition(YukkuriEntity entity, Entity holder, boolean tool) {
        var relation = entity.life().personality().relation(holder == null ? null : holder.getUUID());
        return disposition(entity, holder, relation, Disposition.Target.THING, tool);
    }

    /** Single settled tone id for both Performances row selection and dialogue. */
    public static String tone(YukkuriEntity entity, Entity other) {
        return tone(entity, other, targetOf(entity, other), false);
    }

    public static String tone(YukkuriEntity entity, Entity other, Disposition.Target target, boolean tool) {
        var relation = entity.life().personality().relation(other == null ? null : other.getUUID());
        var in = inputs(entity, other, relation, target, tool);
        var answer = Disposition.reckon(in);
        var feeling = entity.mind().feeling();
        return Disposition.tone(answer, in, feeling.kind() == EmotionCourse.Kind.RAGE,
                feeling.kind() == EmotionCourse.Kind.JOY, feeling.subdued()).id();
    }

    /** Observer-independent readout for the status card. The individual can answer a specific person differently. */
    public static Response outlook(YukkuriEntity entity) { return contact(entity, null).response(true); }

    public static double selfEsteem(YukkuriEntity entity) {
        var personality = entity.life().personality();
        double base = Math.clamp(48 + .28 * (personality.boldness() - 50)
                - .18 * (personality.friendliness() - 50), 32, 72);
        var hat = entity.life().custody();
        long now = entity.level().getGameTime();
        // Older hatless saves can lack the start of the loss.
        double loss = !hat.lost() ? 0 : hat.since() == 0 && hat.cause().isEmpty() ? 1 : ramp(now - hat.since(), 0, DAY);
        var body = entity.body().condition();
        double illness = Math.max(ramp(body.painSeverity(), 0, 3),
                Math.max(ramp(body.mold(), 0, 3), body.sick() ? 1 : 0));
        boolean slave = entity.settlement().society().slave();
        long freed = entity.settlement().lastFreedAt();
        double recovery = slave || freed < 0 ? 0 : 1 - ramp(now - freed, 0, DAY);
        return Math.clamp(base + 2 * entity.pet().effectiveGrade().id() + (entity.treasure().count() > 0 ? 2 : 0)
                - (slave ? 14 : 0) - 12 * loss - 6 * illness - 10 * recovery - 3 * entity.status().marks().dirt(), 0, 100);
    }

    public static double dirtAversion(YukkuriEntity target, Relation relation) {
        return ramp(target.status().marks().dirt(), 1, 3) * (1 - ramp(relation.closeness(), 0, 20));
    }

    /** A kept pet's competing weight against strays from real existing facts; bonds and openness pull the other way. */
    public static StrayDislike.Result strayDislike(YukkuriEntity observer, YukkuriEntity peer) {
        return strayDislike(observer, peer, false);
    }

    /** Same weight including whether {@code peer} is approaching warmly right now. */
    public static StrayDislike.Result strayDislike(YukkuriEntity observer, YukkuriEntity peer, boolean friendlyApproach) {
        if (observer == null || peer == null || observer == peer) return StrayDislike.Result.NONE;
        if (!observer.pet().isPet() || peer.status().identity() != Identity.STRAY) return StrayDislike.Result.NONE;
        var bond = observer.life().personality().relation(peer.getUUID());
        return StrayDislike.weigh(new StrayDislike.Inputs(
                true, true, Bonds.careOrMate(observer, peer), bond.closeness(),
                observer.status().marks().dirt(), peer.status().marks().dirt(),
                Recognition.junkCovered(peer), BadgeSocial.visibleRank(peer) == BadgeGrade.NONE,
                observer.pet().obedience(), grown(observer), observer.mind().lonely(), friendlyApproach,
                observer.life().personality().temperament(), selfEsteem(observer)));
    }

    /** Horizontal speed (blocks/s) at which {@code person} is closing toward {@code entity}. */
    public static double closingSpeed(YukkuriEntity entity, Entity person) {
        var toward = entity.position().subtract(person.position()).multiply(1, 0, 1);
        if (toward.lengthSqr() < 1e-6) return 0;
        // ServerPlayer supplies its accepted packet movement here. Our own approach does not count as a rush.
        return 20 * person.getKnownMovement().dot(toward.normalize());
    }

    public static double humanWariness(YukkuriEntity entity, Entity person, Relation relation) {
        double closing = closingSpeed(entity, person);
        return humanWariness(entity, person, relation, closing);
    }

    /** Wariness toward {@code person}, comparing closing speed against {@code prevClosing} to detect sudden lunges without flagging normal walks. */
    public static double humanWariness(YukkuriEntity entity, Entity person, Relation relation, double prevClosing) {
        double closing = closingSpeed(entity, person);
        double speed = 20 * person.getKnownMovement().horizontalDistance();
        double rush = Disposition.rushWariness(closing, prevClosing, entity.distanceTo(person), speed);
        var answer = disposition(entity, person, relation, Disposition.Target.PERSON, false);
        double guard = Math.max(answer.guard(), rush);
        if (person != null && !entity.pet().ownedBy(person.getUUID())) {
            var offense = entity.danger().offenseOf(person.getUUID());
            if (offense.active()) guard = Math.max(guard, .50 + .45 * offense.strength());
        }
        return guard;
    }

    /** Peer wariness including the stranger baseline from {@link Disposition}. */
    public static double peerWariness(YukkuriEntity entity, YukkuriEntity peer, Relation relation) {
        if (Bonds.careOrMate(entity, peer)) return wariness(entity, relation);
        return disposition(entity, peer, relation, Disposition.Target.PEER, false).guard();
    }

    public static double wariness(YukkuriEntity entity, Relation relation) {
        return Math.max(PuffAnswer.fearWariness(relation.fear()), Math.max(.70 * ramp(entity.mind().unease(), 35, 80),
                .45 * (1 - ramp(entity.body().healthRatio(), .30, .65))));
    }

    /** Wariness toward {@code person}: a pet's own owner uses its dread weight instead of the stranger fear curve. */
    private static double wariness(YukkuriEntity entity, Entity person, Relation relation) {
        if (!entity.pet().ownedBy(person.getUUID())) return wariness(entity, relation);
        return Math.max(ownerDread(entity, person.getUUID()), Math.max(.70 * ramp(entity.mind().unease(), 35, 80),
                .45 * (1 - ramp(entity.body().healthRatio(), .30, .65))));
    }

    /**
     * Stranger baseline guard via {@link Disposition#strangerGuard}: wild starts high and warms slowly; owned starts low;
     * clever and young add caution; species leans lightly; a pet's own owner uses {@link #ownerTie}.
     */
    public static double humanStranger(YukkuriEntity entity, Entity person, Relation relation) {
        return Disposition.strangerGuard(inputs(entity, person, relation, Disposition.Target.PERSON, false));
    }

    /** Wish for contact with {@code person} (0..1), separate from wariness, reading existing loneliness and rumours. */
    public static double contactWish(YukkuriEntity entity, Entity person, Relation relation) {
        var in = inputs(entity, person, relation, Disposition.Target.PERSON, false);
        double loneliness = in.group() == Disposition.Group.STRAY ? ramp(entity.dailyLife().affectionNeed(), 20, 85) : 0;
        var settlement = entity.settlement().group();
        long now = entity.level().getGameTime();
        double kinKind = settlement == null ? 0
                : Math.clamp((Rumours.strength(settlement, Rumours.HUMAN_KIND, now)
                        + Rumours.strength(settlement, Rumours.BADGE_FED, now)) / (double) Rumours.MAX_STRENGTH, 0, 1);
        double kinWary = settlement == null ? 0
                : Math.clamp(Rumours.strength(settlement, Rumours.WARY_HUMAN, now) / (double) Rumours.MAX_STRENGTH, 0, 1);
        return Disposition.contactWish(in, loneliness, kinKind, kinWary);
    }

    // ---- a pet's own owner: the shared owner-fear weight of OwnerFear (greeting, give-way, refuge, scold, struck stance all read it) ----

    public static double ownerTie(YukkuriEntity pet) {
        return OwnerFear.tie(pet.life().personality().attachment(), pet.pet().obedience());
    }

    /** The pet's dread of {@code person} when that person is its owner; 0 for anyone else. */
    public static double ownerDread(YukkuriEntity pet, java.util.UUID person) {
        return !pet.pet().ownedBy(person) ? 0 : OwnerFear.dread(pet.life().personality().fear(person), ownerTie(pet));
    }

    /** How torn the pet is between wanting her owner and fearing to dare (0-1); 0 for anyone else. */
    public static double ownerTorn(YukkuriEntity pet, java.util.UUID person) {
        return !pet.pet().ownedBy(person) ? 0 : OwnerFear.torn(pet.life().personality().attachment(), ownerDread(pet, person));
    }

    /** Continuous stance of the pet toward her owner ({@link OwnerFear.Stance}). */
    public static OwnerFear.Stance ownerStance(YukkuriEntity pet, java.util.UUID person) {
        return OwnerFear.stance(pet.life().personality().attachment(), ownerDread(pet, person));
    }

    /** The awe at which an approaching person makes a body step aside. */
    public static final double GIVE_WAY_AWE = .6;

    /**
     * How much a body defers to a person: the fear any person starts with, its fear of this one and a hurt or uneasy body's
     * wariness, and, for a pet, its trained obedience to its owner. Range 0-1; see {@link #GIVE_WAY_AWE} for yielding.
     */
    public static double humanAwe(YukkuriEntity entity, Entity person, Relation relation) {
        var answer = disposition(entity, person, relation, Disposition.Target.PERSON, false);
        double awe = Math.max(answer.guard(), wariness(entity, person, relation));
        if (entity.pet().ownedBy(person.getUUID()))
            awe = Math.max(Math.max(awe, .20 + .60 * ramp(entity.pet().obedience(), 20, 90)), ownerDread(entity, person.getUUID()));
        else
            awe -= .55 * answer.insolence();
        return Math.clamp(awe, 0, 1);
    }

    /** The same towards a person it does not know. */
    public static double strangerAwe(YukkuriEntity entity) {
        var relation = entity.life().personality().relation(null);
        var answer = disposition(entity, null, relation, Disposition.Target.PERSON, false);
        return Math.clamp(Math.max(answer.guard(), wariness(entity, relation)) - .55 * answer.insolence(), 0, 1);
    }

    /** Learned avoidance grows through the existing cautious and high-fear bands. */
    public static double learnedRetreatRadius(Relation relation) {
        return relation.fearBand()==0?0:2+ramp(relation.fear(),30,60);
    }

    /** For a pet's own owner, learned avoidance reads {@link OwnerFear#retreatRadius} instead of the stranger fear band. */
    public static double learnedRetreatRadius(YukkuriEntity entity, Entity other, Relation relation) {
        if (entity.pet().ownedBy(other.getUUID())) return OwnerFear.retreatRadius(ownerDread(entity, other.getUUID()));
        return learnedRetreatRadius(relation);
    }

    public static double confidence(double esteem) { return ramp(esteem, 44, 56); }

    public static double insistence(YukkuriPersonality personality, double esteem, double wariness, Relation relation) {
        return Math.min(confidence(esteem), personality.temperament().cocky())
                * (1 - .50 * wariness) * (1 - ramp(relation.closeness(), 0, 20));
    }

    static double demandProbability(YukkuriPersonality personality, double esteem, double wariness, Relation relation, float nutrition) {
        double hunger = 1 - ramp(nutrition, 30, 50);
        return ramp(insistence(personality, esteem, wariness, relation), .23 - .08 * hunger, .52);
    }

    public static double foodTheftDrive(YukkuriEntity actor) {
        var p = actor.life().personality();
        return .45 * (1 - ramp(actor.life().nutrition(), 15, 45)) + .35 * p.boldness() / 100.0
                + .40 * (1 - p.selfControl() / 100.0);
    }

    public static double ramp(double value, double low, double high) {
        return Math.clamp((value - low) / (high - low), 0, 1);
    }

    /** Whether this body reads the pair's current or recent care as safe contact. */
    public static boolean caringContact(YukkuriEntity a, YukkuriEntity b) {
        return a.life().personality().fear(b.getUUID()) < BondLevels.SOCIAL_FEAR_LIMIT
                && (a.kindness().helping(b) || b.kindness().helping(a)
                    || a.life().fedBy(b.getUUID()) || b.life().fedBy(a.getUUID())
                    || a.woundComfort().helping(b) || b.woundComfort().helping(a));
    }

    /**
     * Whether a homeowner tolerates a strange baby near its home rather than warning or chasing it.
     * Scales continuously with friendliness, self-control and attachment, reduced by wariness or prior dislike.
     */
    public static boolean toleratesStrangeYoung(YukkuriEntity owner, YukkuriEntity young, Contact contact) {
        if (young.family().stage() != FamilyLife.Stage.BABY) return false;
        var p = owner.life().personality();
        double warmth = .45 * ramp(p.friendliness(), 20, 75)
                + .30 * ramp(p.selfControl(), 20, 80)
                + .25 * ramp(p.attachment(), 20, 80)
                + (young.family().orphaned() ? .15 : 0)
                - .40 * contact.wariness()
                - .30 * ramp(-contact.closeness(), 0, 20);
        return warmth >= .45;
    }
}
