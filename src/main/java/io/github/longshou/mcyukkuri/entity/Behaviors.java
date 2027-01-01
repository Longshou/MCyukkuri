package io.github.longshou.mcyukkuri.entity;

import io.github.longshou.mcyukkuri.pose.BrimTip;

/** Stable wire IDs. Values are byte-for-byte legacy spellings, not enum names. */
public final class Behaviors {
    public static final String MARISA_EXPLORE = "marisa_explore";
    public static final String ACCESSORY = "accessory";
    public static final String AGITATION_RECOVER = "agitation_recover";
    public static final String ALICE_ACT = "alice_act";
    public static final String ALICE_APPROACH = "alice_approach";
    public static final String ALICE_WATCH = "alice_watch";
    public static final String AQUATIC_HAT_CARE = "aquatic_hat_care";
    public static final String BOAT_ALARM_CALL = "boat_alarm_call";
    public static final String BOAT_ALARM_WAIT = "boat_alarm_wait";
    public static final String BOAT_ANSWER_CALL = "boat_answer_call";
    public static final String BOAT_BE_CARRIED = "boat_be_carried";
    public static final String BOAT_CALL = "boat_call";
    public static final String BOAT_CALM = "boat_calm";
    public static final String BOAT_CARRY_YOUNG = "boat_carry_young";
    public static final String BOAT_DRIFT = "boat_drift";
    public static final String BOAT_DRINK = "boat_drink";
    public static final String BOAT_EAT = "boat_eat";
    public static final String BOAT_FLEE = "boat_flee";
    public static final String BOAT_PADDLE = "boat_paddle";
    public static final String BANK_BECKON = "bank_beckon";
    public static final String BOAT_PREPARE_CARRY = "boat_prepare_carry";
    public static final String BOAT_REASSURE = "boat_reassure";
    public static final String BOAT_RELEASE_CARRY = "boat_release_carry";
    public static final String BOAT_ROCK_STARTLE = "boat_rock_startle";
    public static final String BOAT_STEADY = "boat_steady";
    public static final String BOAT_TOILET = "boat_toilet";
    public static final String KID_BRIM_SPLASH = "kid_brim_splash";
    public static final String KID_MIMIC_PADDLE = "kid_mimic_paddle";
    public static final String BOAT_RIM_PEEK = "boat_rim_peek";
    public static final String KID_HIDE_BEHIND = "kid_hide_behind";
    /** In rain a young the cabin cannot take huddles on the brim against its parent (aquatic/BrimHuddle). */
    public static final String KID_BRIM_HUDDLE = "kid_brim_huddle";
    public static final String BREEDING_PERIOD = "breeding_period";
    /** A parent who lost sight of her child calls for it, listens, and droops when nothing answers (family/ChildCall). */
    public static final String CALL_CHILD = "call_child", CALL_LISTEN = "call_listen", CALL_UNANSWERED = "call_unanswered";
    /** Keeping watch at a pane between calls (family/GlassVigil, both sides of the glass), and the same with patience running out. */
    public static final String GLASS_WATCH = "glass_watch", GLASS_WATCH_WEARY = "glass_watch_weary";
    /** A child that heard its parent call turns to her and answers. */
    public static final String ANSWER_CALL = "answer_call";
    public static final String BECKON_CHILD = "beckon_child", ANSWER_BECKON = "answer_beckon";
    public static final String BULLY_PEER = "bully_peer";
    public static final String SELF_DEFENSE = "self_defense";
    public static final String CARE_FINISH = "care_finish";
    public static final String CARE_WAIT = "care_wait";
    public static final String CAREGIVER = "caregiver";
    /** A parent standing over a child it is lifting with its Grab (the client bows it, or plays the braid reach, from the synced action). */
    public static final String CARRY_LIFT = "carry_lift";
    public static final String CHEW = "chew";
    public static final String BRAID_EAT = "braid_eat", BRAID_EAT_BIN = "braid_eat_bin";
    public static final String BIN_SNIFF = "bin_sniff", BIN_NOSE_IN = "bin_nose_in";
    public static final String CHEW_GRUDGE = "chew_grudge";
    public static final String CHEW_RELUCTANT = "chew_reluctant";
    public static final String COMFORT_LICK = "comfort_lick";
    public static final String COMFORT_RECEIVE = "comfort_receive";
    public static final String STRUCK = "struck";
    public static final String COURTSHIP = "courtship";
    public static final String DRINK = "drink";
    public static final String ESCAPE_WATER = "escape_water";
    public static final String EVENT_SEPARATED = "event_separated";
    public static final String EXERCISE_WATCH = "exercise_watch";
    public static final String FAMILY_CHEW = "family_chew";
    public static final String FEED_CHILD = "feed_child";
    public static final String FIRST_TOILET_ASSIST = "first_toilet_assist";
    public static final String FIRST_TOILET_SEEK = "first_toilet_seek";
    public static final String FIRST_TOILET_STIMULATED = "first_toilet_stimulated";
    public static final String FIRST_TOILET_WAIT = "first_toilet_wait";
    public static final String FLEE = "flee";
    public static final String FOLLOW_PARENT = "follow_parent";
    public static final String GROUND_TOILET = "ground_toilet";
    public static final String HAT_BRIM = "hat_brim";
    public static final String HAT_CRADLE = "hat_cradle";
    public static final String HAT_HOLD = "hat_hold";
    public static final String HAT_HOLD_AQ = "hat_hold_aq";
    public static final String HAT_OFF = "hat_off";
    public static final String HAT_OFF_AQ = "hat_off_aq";
    public static final String HAT_OFF_SELF = "hat_off_self";
    public static final String HAT_OFF_SELF_AQ = "hat_off_self_aq";
    public static final String HAT_ON = "hat_on";
    public static final String HAT_ON_AQ = "hat_on_aq";
    public static final String HAT_ON_SELF = "hat_on_self";
    public static final String HAT_ON_SELF_AQ = "hat_on_self_aq";
    public static final String HAT_ON_TOSS = "hat_on_toss";
    public static final String HAT_SLIPPING = "hat_slipping";
    public static final String HAT_WALK = "hat_walk";
    public static final String HEAT_RELIEF = "heat_relief";
    public static final String HEAT_UNMET = "heat_unmet";
    public static final String HOUSE_CARRY = "house_carry";
    public static final String HOUSE_DEPOSIT = "house_deposit";
    public static final String HOUSE_ENTER = "house_enter";
    public static final String HOUSE_EXIT = "house_exit";
    public static final String HOUSE_HIDE = "house_hide";
    public static final String HOUSE_LISTEN = "house_listen";
    public static final String HOUSE_PEEK = "house_peek";
    public static final String HOUSE_PICKUP = "house_pickup";
    public static final String HOUSE_SCAVENGE = "house_scavenge";
    public static final String HOUSE_SEARCH_HOME = "house_search_home";
    public static final String HOUSE_SHAPE = "house_shape";
    public static final String HOUSE_SLEEP = "house_sleep";
    public static final String HOUSE_SNIFF = "house_sniff";
    public static final String HOUSE_STARTLED = "house_startled";
    public static final String HOUSE_TEND = "house_tend";
    public static final String IDLE = "idle";
    public static final String INDEPENDENCE_BUILD = "independence_build";
    public static final String INDEPENDENCE_FAREWELL = "independence_farewell";
    /** The parent giving up its vigil at a pane it cannot pass (family/GlassVigil): turning to go and looking back. */
    public static final String GLASS_FAREWELL = "glass_farewell";
    public static final String INDEPENDENCE_GATHER = "independence_gather";
    public static final String INDEPENDENCE_RETURN = "independence_return";
    public static final String INDEPENDENCE_VISIT = "independence_visit";
    /** The farewell's beats (family/IndependenceLife): the leaver's bow, the shared nuzzle and its looks back; the parent seeing it
     *  off, answering gladly or sobbing. */
    public static final String INDEPENDENCE_BOW = "independence_bow", INDEPENDENCE_NUZZLE = "independence_nuzzle",
            INDEPENDENCE_LOOK_BACK = "independence_look_back", INDEPENDENCE_SEE_OFF = "independence_see_off",
            INDEPENDENCE_ANSWER = "independence_answer", INDEPENDENCE_SOB = "independence_sob";
    /** A strong feeling's own goal (mind/EmotionCourse): grief at its peak and easing, the shaking after danger, a fuming sulk. */
    public static final String MOURN = "mourn", MOURN_LISTLESS = "mourn_listless", PARTING_GAZE = "parting_gaze",
            SHAKEN = "shaken", SHAKEN_WARY = "shaken_wary", SHAKEN_WEAK = "shaken_weak", SHAKEN_WARY_WEAK = "shaken_wary_weak",
            FUME = "fume";
    /** Farewell to a dead relative (social/FarewellLife): dragging away, wiping the stain, laying leaves, smoothing, stick, vigil, last look. */
    public static final String GRAVE_DRAG = "grave_drag", GRAVE_WIPE = "grave_wipe", GRAVE_LAY = "grave_lay",
            GRAVE_LAY_SMALL = "grave_lay_small", GRAVE_SMOOTH = "grave_smooth", GRAVE_STICK = "grave_stick",
            GRAVE_STICK_PLANT = "grave_stick_plant",
            GRAVE_VIGIL = "grave_vigil", GRAVE_LAST_LOOK = "grave_last_look";
    /** Driving out a moldy member (settlement/MoldExile): the residents' notice, warning, sorrow and scorn; the sick one's plea or
     *  protest, its walk away and its looks back. */
    public static final String MOLD_NOTICE = "mold_notice", MOLD_WARN = "mold_warn", MOLD_SORROW = "mold_sorrow", MOLD_SCORN = "mold_scorn",
            MOLD_PLEAD = "mold_plead", MOLD_RESIST = "mold_resist", MOLD_LEAVE = "mold_leave", MOLD_LOOK_BACK = "mold_look_back";
    public static final String LABOR = "labor";
    // leaf swaddle (family/LeafSwaddle): the parent's gathering, folding, wrapping and care; the child's answer
    public static final String LEAF_SWADDLE_APPROACH = "leaf_swaddle_approach";
    public static final String LEAF_SWADDLE_FOLD = "leaf_swaddle_fold";
    public static final String LEAF_SWADDLE_HARVEST = "leaf_swaddle_harvest";
    public static final String LEAF_SWADDLE_SEEK = "leaf_swaddle_seek";
    public static final String LEAF_SWADDLE_WRAP = "leaf_swaddle_wrap";
    public static final String SWADDLE_CLEAN = "swaddle_clean";
    public static final String SWADDLE_RECEIVE = "swaddle_receive";
    public static final String SWADDLE_REWRAP = "swaddle_rewrap";
    public static final String SWADDLE_TOILET_ASSIST = "swaddle_toilet_assist";
    public static final String SWADDLE_UNWRAP = "swaddle_unwrap";
    public static final String BEG_FOOD = "beg_food";
    /** Hungry plea at an approaching player: upright look-up plea, timid peek at distance, weary look-up from lying, and sad give-up droop. */
    public static final String FORAGE_BEG = "forage_beg", FORAGE_BEG_TIMID = "forage_beg_timid",
            FORAGE_BEG_WEARY = "forage_beg_weary", FORAGE_BEG_GIVEUP = "forage_beg_giveup";
    public static final String LISTEN_SONG = "listen_song";
    /** A listener or watcher who joins in with the dancer: the rump-dance clip with the quiet closed-smile row. */
    public static final String LISTEN_DANCE = "listen_dance";
    public static final String RUMP_DANCE = "rump_dance";
    /** The captain's rump dance seated in her hat boat (aquatic BoatDance). */
    public static final String BOAT_RUMP_DANCE = "boat_rump_dance";
    public static final String MEAL_FINISH = "meal_finish";
    public static final String MEAL_DELIGHT = "meal_delight";
    /** A raider that ate stolen food: smug and swaggering, its own gloating beat. */
    public static final String MEAL_BANDIT = "meal_bandit";
    public static final String MEAL_GRUDGE = "meal_grudge";
    public static final String MEAL_RELUCTANT = "meal_reluctant";
    /** The bite that left it full: a contented melt in place. */
    public static final String MEAL_CONTENT = "meal_content";
    public static final String MIDWIFE = "midwife";
    public static final String NEST_BUILD = "nest_build";
    public static final String NEST_CARRY = "nest_carry";
    public static final String NEST_GATHER = "nest_gather";
    public static final String NEST_HARVEST = "nest_harvest";
    public static final String NEST_PLACE = "nest_place";
    public static final String NEST_PRESS = "nest_press";
    public static final String NEST_SPREAD = "nest_spread";
    public static final String NEWBORN = "newborn";
    public static final String NEWBORN_CRAWL = "newborn_crawl";
    public static final String NEWBORN_FALL = "newborn_fall";
    public static final String NEWBORN_SLIP = "newborn_slip";
    public static final String NEWBORN_WAIT = "newborn_wait";
    public static final String NON_YUKKURI = "non_yukkuri";
    public static final String NON_YUKKURI_RIGID = "non_yukkuri_rigid";
    public static final String NONE = "none";
    public static final String NUZZLE = "nuzzle";
    public static final String PAIRING = "pairing";
    public static final String PAIRING_ACCEPT = "pairing_accept";
    public static final String PEER = "peer";
    public static final String PLAYER = "player";
    public static final String TUB_CLIMB = "tub_climb";
    public static final String JUICE_SOAK = "juice_soak";
    public static final String POSTPARTUM = "postpartum";
    public static final String PREDATOR_CHASE = "predator_chase";
    public static final String PREDATOR_BUILD = "predator_build";
    public static final String PREDATOR_DIVE = "predator_dive";
    public static final String PREDATOR_FEED = "predator_feed";
    public static final String PREDATOR_FLY = "predator_fly";
    public static final String PREDATOR_PERCH = "predator_perch";
    public static final String PREDATOR_SEARCH = "predator_search";
    public static final String PREDATOR_FLAP = "predator_flap";
    public static final String PREDATOR_SCREECH = "predator_screech";
    public static final String PREDATOR_CLEAR_PAD = "predator_clear_pad";
    public static final String PREDATOR_GATHER = "predator_gather";
    public static final String PREDATOR_RETURN = "predator_return";
    public static final String PREDATOR_SURVEY = "predator_survey";
    public static final String PREDATOR_TAKEOFF = "predator_takeoff";
    public static final String PROTECT_PEER = "protect_peer";
    /** Pressed beside a kin or friend under a roof in the rain, the partner on its left or right (the clip leans that way). */
    public static final String RAIN_HUDDLE_LEFT = "rain_huddle_left", RAIN_HUDDLE_RIGHT = "rain_huddle_right";
    public static final String ROAM = "roam";
    /** An idle wild body's own look-around between strolls, the visible cause of widened {@code perception.Vigilance}. */
    public static final String WILD_LOOK_AROUND = "wild_look_around";
    public static final String PROTECT_APPROACH = "protect_approach", PROTECT_TAUNT = "protect_taunt";
    /** A parent pleading for (or charging the hand that holds) its young, and taking it home after (family/KinWitness). */
    public static final String KIN_PLEA = "kin_plea";
    public static final String RAIN_RUN = "rain_run";
    public static final String RAIN_SHAKE = "rain_shake";
    public static final String RAIN_WAIT = "rain_wait";
    public static final String RAPEM_HELD = "rapem_held";
    public static final String RECEIVE_MASH = "receive_mash";
    public static final String RETURN_HOME = "return_home";
    public static final String SANCTION_APPROACH = "sanction_approach";
    public static final String SANCTION_BULLY = "sanction_bully";
    public static final String SANCTION_DECLARE = "sanction_declare";
    public static final String SEARCH_FAMILY = "search_family";
    public static final String SEEK_AFFECTION = "seek_affection";
    public static final String SEEK_FOOD = "seek_food";
    public static final String SEEK_SHADE = "seek_shade";
    public static final String SEEK_TOILET = "seek_toilet";
    public static final String SEEK_WARMTH = "seek_warmth";
    public static final String SEEK_WATER = "seek_water";
    public static final String SETTLEMENT_CLEAN = "settlement_clean";
    public static final String SETTLEMENT_RETURN = "settlement_return";
    public static final String SETTLEMENT_WITHDRAW = "settlement_withdraw";
    public static final String SHADE_REST = "shade_rest";
    public static final String SHARD_LICK = "shard_lick";
    public static final String SHARD_SEEK = "shard_seek";
    public static final String SHELL_RETRACT = "shell_retract";
    public static final String SHELTER_CARRY = "shelter_carry";
    public static final String SHELTER_CLEAN = "shelter_clean";
    public static final String SHELTER_GATHER = "shelter_gather";
    public static final String SHELTER_STOCK = "shelter_stock";
    /** Scraping its own hollow out of a soil face (HabitatLife DIG); standing at the face it plays the shelter_dig clip. */
    public static final String SHELTER_DIG = "shelter_dig";
    public static final String SING = "sing";
    public static final String SLEEP = "sleep";
    public static final String SLEEP_ENTER = "sleep_enter";
    public static final String SLIDE_CLIMB = "slide_climb";
    public static final String SLIDE_DOWN = "slide_down";
    public static final String STAY_HOME = "stay_home";
    public static final String STRUGGLE = "struggle";
    public static final String CONTEST_FACEOFF = "contest_faceoff";
    public static final String CONTEST_PUSH = "contest_push";
    public static final String SUMO_PREPARE = "sumo_prepare";
    public static final String SUMO_PUSH = "sumo_push";
    public static final String SWALLOW = "swallow";
    public static final String TAKE_FOOD = "take_food";
    public static final String TEACH = "teach";
    public static final String TEND_BROOD = "tend_brood";
    public static final String THREAT_HIDE = "threat_hide";
    /** Crouched deep inside grass or fern cover, peeking left and right between nervous ducks (WT-27). */
    public static final String COVER_HIDE = "cover_hide";
    public static final String THREAT_RETREAT = "threat_retreat";
    public static final String THREAT_WATCH = "threat_watch";
    /** Flattened under a roof in a thunderstorm; the flinch at a thunder clap. */
    public static final String COWER = "cower", THUNDER_STARTLE = "thunder_startle";
    public static final String TOILET = "toilet";
    public static final String TOILET_ACCIDENT = "toilet_accident";
    public static final String TOY = "toy";
    public static final String TRAMPOLINE = "trampoline";
    public static final String TUNNEL = "tunnel";
    public static final String UNUN_EXERCISE = "unun_exercise";
    public static final String WAIT = "wait";
    public static final String WAIT_CHILD = "wait_child";
    public static final String WAKE = "wake";
    public static final String WARM_UP = "warm_up";
    /** A chilled body basking still and flat in direct sun on a clear cold day. */
    public static final String SUNBATHE = "sunbathe";
    /** Stray paper gathering, laying a sheet in a gap, nosing under a cover, draping a baby, shivering and R5 cold stiffening. */
    public static final String PAPER_PULL = "paper_pull", PAPER_PICKUP = "paper_pickup", PAPER_PLACE = "paper_place", PAPER_COVER = "paper_cover",
            PAPER_COVER_CHILD = "paper_cover_child", COLD_SHIVER = "cold_shiver",
            COLD_CURL = "cold_curl", COLD_STIFF = "cold_stiff", COLD_THAW = "cold_thaw";
    public static final String WATER_EXHAUSTED = "water_exhausted";
    public static final String WATER_IMPACT = "water_impact";
    public static final String WATER_RECOVER = "water_recover";
    public static final String WATER_STRUGGLE = "water_struggle";
    public static final String WINTER_RETURN = "winter_return";
    public static final String WINTER_STAY = "winter_stay";

    // Prefixes are also used by existing presentation selectors.
    public static final String EVENT_PREFIX = "event_";
    public static final String EVENT_BADGE_PREFIX = "event_badge_";

    /** Inputs retain their existing normalization at the caller. */
    public static String event(String card) { return EVENT_PREFIX + card; }
    public static String eventBadge(String card) { return EVENT_BADGE_PREFIX + card; }

    public static final String HOUSE_CRAWL = "house_crawl";
    public static final String HOUSE_PREFIX = "house_";
    public static final String NEST_PREFIX = "nest_";
    public static final String INDEPENDENCE_PREFIX = "independence_";

    // E4 phase observations; these names do not opt into specialized client renderer prefixes.
    public static final String CANNIBAL_AVOID = "cannibal_avoid";
    public static final String CANNIBAL_APPROACH = "cannibal_approach";
    public static final String CANNIBAL_WAIT = "cannibal_wait";
    public static final String CANNIBAL_REFUSE = "cannibal_refuse";
    public static final String CANNIBAL_HUNT = "cannibal_hunt";
    public static final String SELF_OFFER_APPROACH = "self_offer_approach";
    public static final String SELF_OFFER_ASK = "self_offer_ask";
    public static final String SELF_OFFER_INSIST = "self_offer_insist";
    public static final String SELF_OFFER_GIVE = "self_offer_give";
    public static final String TREASURE_SEEK = "treasure_seek";
    public static final String TREASURE_RETURN = "treasure_return";
    public static final String PET_TIDY = "pet_tidy";
    public static final String KEEPSAKE_CARRY = "keepsake_carry";
    public static final String KEEPSAKE_SET = "keepsake_set";
    public static final String FORAGE_MUSTER = "forage_muster";
    public static final String FORAGE_OUT = "forage_out";
    public static final String FORAGE_HARVEST = "forage_harvest";
    public static final String FORAGE_GATHER = "forage_gather";
    public static final String FORAGE_SEARCH = "forage_search";
    public static final String FORAGE_RETURN = "forage_return";
    public static final String FORAGE_LEVY = "forage_levy";
    public static final String FORAGE_SEEK = "forage_seek";
    public static final String HOME_CLAIM_FORAGE = "home_claim_forage";
    public static final String HOME_CLAIM_RETREAT = "home_claim_retreat";
    public static final String HOME_CLAIM_RETURN = "home_claim_return";
    public static final String HOME_TERRITORY = "home_territory";
    /** Shop stock at its window (shop/ShopWindow): the motor owner, noticing a customer, going to the glass, the chosen answer, the
     *  letdown or turned-up nose afterwards, and seeing off a neighbour carried away in a basket. */
    public static final String SHOP_WINDOW = "shop_window";
    public static final String WINDOW_NOTICE = "window_notice", WINDOW_APPROACH = "window_approach", WINDOW_APPEAL = "window_appeal",
            WINDOW_SHOW_OFF = "window_show_off", WINDOW_PROUD = "window_proud", WINDOW_SHY = "window_shy", WINDOW_SULK = "window_sulk",
            WINDOW_LETDOWN = "window_letdown", WINDOW_HMPH = "window_hmph", WINDOW_FAREWELL = "window_farewell", WINDOW_ENVY = "window_envy",
            WINDOW_WATCH = "window_watch", WINDOW_POLITE = "window_polite";

    /** Ordinary ground activities whose feet can yield to a crowd. Contact performances place their own actors. */
    public static boolean crowdSpacing(String behavior) {
        return switch (behavior) {
            case IDLE, ROAM, MARISA_EXPLORE, WILD_LOOK_AROUND, WAIT, STAY_HOME, RETURN_HOME, SHADE_REST, SLEEP_ENTER, SLEEP, WAKE,
                    SEEK_FOOD, SEEK_WATER, SEEK_TOILET, CHEW, SWALLOW, MEAL_CONTENT, MEAL_BANDIT -> true;
            default -> false;
        };
    }

    /** Whether a body on its own feet stands about like one of a crowd. One that lies against another never does, whatever it is about:
     *  a neighbour's nearness would press its hair through its own head. */
    public static boolean standsAbout(String behavior, String clip, boolean restingFeet) {
        return !BrimTip.embrace(clip) && (crowdSpacing(behavior) || clip.equals("idle") && restingFeet);
    }

    private Behaviors() {}
}
