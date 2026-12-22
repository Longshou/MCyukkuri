package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData.Relation;
import java.util.Locale;
import net.minecraft.world.entity.Entity;

/** Interaction-time reads. The inputs remain with their existing owners. */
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
        double wary = other == null || other instanceof YukkuriEntity ? wariness(entity, relation) : humanWariness(entity, other, relation);
        return new Contact(esteem, wary, insistence(personality, esteem, wary, relation), relation.closeness(), relation.fear());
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

    public static double humanWariness(YukkuriEntity entity, Entity person, Relation relation) {
        double stranger = humanStranger(entity, person, relation);
        var toward = entity.position().subtract(person.position()).multiply(1, 0, 1).normalize();
        // ServerPlayer supplies its accepted packet movement here. Our own approach does not count as a rush.
        double closing = 20 * person.getKnownMovement().dot(toward);
        double rush = .85 * ramp(closing, .75, 3.5) * (1 - ramp(entity.distanceTo(person), 1.5, 6));
        return Math.max(Math.max(stranger, rush), wariness(entity, person, relation));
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
     * The fear of any person a body starts with: a wild body fears more; closeness to this one settles it, and a pet's own owner is no
     * stranger however little closeness it has yet: its attachment and obedience take most of the floor away (its fear of that owner is
     * {@link #wariness}, not this). Range .12-.85.
     */
    public static double humanStranger(YukkuriEntity entity, Entity person, Relation relation) {
        int boldness = entity.life().personality().boldness();
        double stranger = entity.status().identity().wild()
                ? .50 + .35 * (1 - ramp(boldness, 40, 90))
                : .12 + .34 * (1 - ramp(boldness, 35, 65));
        double known = entity.pet().ownedBy(person.getUUID()) ? 1 - .8 * ownerTie(entity) : 1;
        return stranger * known * (1 - ramp(relation.closeness(), 0, 8));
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
        double awe = Math.max(humanStranger(entity, person, relation), wariness(entity, person, relation));
        if (entity.pet().ownedBy(person.getUUID()))
            awe = Math.max(Math.max(awe, .20 + .60 * ramp(entity.pet().obedience(), 20, 90)), ownerDread(entity, person.getUUID()));
        return Math.clamp(awe, 0, 1);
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
