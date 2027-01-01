package io.github.longshou.mcyukkuri.perception;

/**
 * A sound a body can hear: loudness is its open-air carry in blocks. A cue is added with the first caller that makes it.
 * A cue may speak to a need (a body feeling it hears and sees such cues farther) or to none; a loud cue still reaches a sleeper
 * (at a fraction of its reach), a mild one does not.
 */
public enum Cue {
    POUR_BUCKET(8, Need.WATER, false), POUR_BOTTLE(6, Need.WATER, false), FOOD_IN_BOWL(6, Need.FOOD, false),
    DEPARTURE_CRY(12, null, false),
    /** A pet pottering and chattering about its keeper's home: how one behind another still knows who is there (pet/PetLife#housemate). */
    HOUSEMATE_VOICE(10, null, false), PICKUP_ITEM(5, null, false), INSULT(20, null, true),
    /** The owner states or changes a house rule aloud. */
    RULE_CHANGE(10, null, false),
    /** A dying body's last words to its kin. */
    DYING_CRY(10, null, false),
    /** The scream of a body killed by another: farther than any call, so companions in headlong flight (who hear little) still hear whose it was. */
    DEATH_SCREAM(32, null, true),
    /** A starving devoted parent asking her child to eat her: heard by nearby kin who gather in a ring (family/OfferingAttendance). */
    OFFERING_CALL(12, null, false),
    /** A mother in labour straining and crying out: heard by her mate and young near enough. */
    LABOUR(10, null, false),
    /** A smack or scolding landing on a yukkuri: loud enough to wake kin sleeping nearby. */
    BLOW(10, null, true),
    /** A resident calls a street abuser off aloud. */
    REBUKE(8, null, false),
    /** A burrow giving way: loud enough to wake its sleepers, heard through the earth by everyone near. */
    BURROW_COLLAPSE(24, null, true),
    /** A thief eating from a den's food pile: the pile's own residents wake to it. */
    DEN_RAID(10, null, true),
    /** A crop torn and crunched in a field: a person with their back to the bed turns round for it. */
    CROP_BITE(6, null, false),
    /** A yukkuri calls nearby companions to come along: an explorer rallying its team or a bandit waving its mates in. */
    COMPANION_CALL(10, null, false),
    /** A shout of danger to kin and companions, with the twelve-block reach of the threat warning. */
    THREAT_ALARM(12, null, true),
    /** A plunging or struggling young can wake a nearby caregiver. */
    WATER_SPLASH(THREAT_ALARM.loudness, null, true),
    /** A young that has fallen out of its tree and lies on the ground calls for its parent. */
    NESTLING_CRY(12, null, false),
    /** A young that has lost its parent cries out for her: carries far in open air and wakes a sleeping parent beside it (scaled down when asleep). */
    LOST_CRY(32, null, true),
    FAMILY_CALL(32, null, false),
    TETHER_CALL(FAMILY_CALL.loudness, null, false),
    COLD_CRY(24, null, false),
    /** A hungry trapped body calling for kin or a caring person to come and help. */
    HELP_CALL(16, null, false),
    /** A wrapped young calling out to be unwrapped: volume scales with temper and constipation; heard by kin who care for it. */
    WRAP_CALL(12, null, false),
    /** A young squeezed hard in a hand wails: its parent turns to it whether or not it was looking (family/KinWitness). */
    HELD_CRY(12, null, false),
    /** A young let go from a squeezing hand sobs as it drops: a parent pleading with its head down hears that the hand let go (family/KinWitness). */
    RELEASED_CRY(10, null, false),
    /** A body crying out as its ornament leaves its head: a parent that sees or hears it still knows the bare body for its young (headwear/Recognition). */
    ACCESSORY_CRY(10, null, false),
    /** A directed puff or threat display at another body: seen by whoever faces it, heard as a hiss close by, never wakes a sleeper. */
    PUFF(6, null, false),
    /** A pet singing against its owner's rule: heard by the owner, whether or not the pet sees the owner. */
    FORBIDDEN_SING(14, null, false),
    /** A pet splashing in a tub against its owner's rule. */
    FORBIDDEN_SPLASH(8, null, false),
    /** A guilty pet muttering its worry to itself as the owner comes near. */
    GUILTY_MUTTER(5, null, false),
    /** The owner calls a pet by voice (the four commands, a scold or a question from afar): a mild sound, so a sleeper does not hear it. */
    OWNER_CALL(16, null, false),
    /**
     * The owner scolds a pet aloud: loud, so it reaches a sleeper (at the sleeper's fraction of the carry, about 10 to 13 blocks in the open,
     * a thick wall leaves a block or two) and wakes it; a mild call does not.
     */
    OWNER_SCOLD(28, null, true),
    /** The owner strokes one pet: seen by housemates facing it, heard only as a murmur at arm's length, never wakes a sleeper. */
    OWNER_ATTENDS(8, null, false),
    /** An owner walking (not sneaking) close behind a pet: mild footsteps scaled by how absorbed the pet is, never wakes a sleeper. */
    OWNER_STEP(4.5, null, false),
    /** A gate, door or trapdoor swinging open, or a block broken out: a hungry body that searched its ground out tries it again (settlement/ForageGoal). */
    WAY_OPENED(8, null, false),
    /** A broken (非油症) body screaming while it trembles: heard within 8 blocks, halved through walls; it only unsettles a calm listener (mind/MindLife#heard). */
    NON_YUKKURI_SCREAM(8, null, false),
    /** A starving body visibly lowering its mouth to probe or biting a kind's remains: seen in sight or heard within 6 blocks (halved through walls), never wakes a sleeper. */
    CARRION_ATTEMPT(6, null, false),
    /** A body shouting a sleeper awake as it rams it on the spot (entity/PeerWake): loud, so it reaches a sleeper at arm's length. */
    WAKE_SHOUT(12, null, true),
    THUNDER(96, null, true),
    /** Talk of mould that concerns the whole home: the sick one's cry or plea, a resident's answer to it. */
    MOLD_CRY(10, null, false),
    /** A raiding band's calls, boasting, peeping or rustling before it rushes a home, bowl or field; pets hear it coming. */
    BANDIT_SIGN(18, null, false);

    public enum Need { WATER, FOOD, PLAY }

    public final double loudness;
    /** The need the cue answers, or null. */
    public final Need need;
    /** Whether a sleeping body can be woken by it. */
    public final boolean loud;

    Cue(double loudness, Need need, boolean loud) { this.loudness = loudness; this.need = need; this.loud = loud; }
}
