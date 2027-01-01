package io.github.longshou.mcyukkuri.entity;

import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** The clips the code requests by name. A clip's length and loop flag are the clip data's alone ({@link ClipMarkers}); this enum stores neither. */
public enum YukkuriAction {
    IDLE("idle"),
    STRETCH_SHAPE("stretch_shape"),
    SIDE_BEND("side_bend"),
    WADDLE("waddle"),
    PUFF("puff"),
    BRACE("brace"),
    STARTLE("startle"),
    TURN("turn"),
    HOP("hop"),
    HOP_LEG("hop_leg"),
    STRETCH("stretch"),
    EXERCISE_VERTICAL("exercise_vertical"),
    PRESS("press"),
    EXERCISE_ALL("exercise_all"),
    FLEE("flee"),
    ANATOMY_MAMU_EXTEND("anatomy_mamu_extend"),
    ANATOMY_MAMU_RETRACT("anatomy_mamu_retract"),
    ANATOMY_PENI_EXTEND("anatomy_peni_extend"),
    ANATOMY_PENI_RETRACT("anatomy_peni_retract"),
    // World-setting motions from motions/variants/lore/recipe.json, shipped in the motion corrections;
    // models outside a clip's `requires` tags fall back to idle.
    EAT("eat"),
    BRAID_EAT("braid_eat"),
    BRAID_EAT_BIN("braid_eat_bin"),
    BIN_SNIFF("bin_sniff"),
    BIN_NOSE_IN("bin_nose_in"),
    BIN_NOSE_IN_TAIL("bin_nose_in_tail"),
    JOY_HOP("joy_hop"),
    MEAL_CONTENT("meal_content"),
    DRINK("drink"),
    SLEEP("sleep"),
    WAKE("wake"),
    NUZZLE("nuzzle"),
    COMFORT_LICK("comfort_lick"),
    KIN_HUG_RIGHT("kin_hug_right"),
    KIN_HUG_RIGHT_SMALL("kin_hug_right_small"),
    KIN_HUG_RIGHT_BIG("kin_hug_right_big"),
    KIN_HUG_LEFT("kin_hug_left"),
    KIN_HUG_LEFT_SMALL("kin_hug_left_small"),
    KIN_HUG_LEFT_BIG("kin_hug_left_big"),
    KIN_NESTLE_LEFT("kin_nestle_left"),
    KIN_NESTLE_RIGHT("kin_nestle_right"),
    SING("sing"),
    SWAY("sway"),
    /** The upright rump-shake dance (lore recipe base-motions, all standard forms): the 4-cycle loop has the same length as sway so a listener can swap without a phase pop. */
    RUMP_DANCE("rump_dance"),
    /** The rump dance of a body wearing the wide basin hat (the aquatic Marisa ashore): deeper lean, face under the brim, rear up and out. */
    RUMP_DANCE_AQ("rump_dance_aq"),
    /** The rump dance seated in the hat boat, on boat_toilet's lean: tip in, three shakes over the brim, sit back. */
    BOAT_RUMP_DANCE("boat_rump_dance"),
    PUSH("push"),
    GREET("greet"),
    TREMBLE("tremble"),
    DROOP("droop"),
    LOOK_AROUND("look_around"),
    CALL_CHILD("call_child"),
    SHAKE("shake"),
    BROOD("brood"),
    LABOR("labor"),
    LABOR_SQUEEZED("labor_squeezed"),
    MIDWIFE("midwife"),
    BEREAVED("bereaved"),
    POSTPARTUM("postpartum"),
    POSTPARTUM_SQUEEZED("postpartum_squeezed"),
    FIRST_WAKE("first_wake"),
    FIRST_WAKE_LATE("first_wake_late"),
    BIRTH_SLIP("birth_slip"),
    BOAT_DRIFT("boat_drift"),
    BOAT_STEADY("boat_steady"),
    BOAT_PUFF("boat_puff"),
    BOAT_CALL("boat_call"),
    BOAT_BROOD("boat_brood"),
    BOAT_PADDLE("boat_paddle"),
    BOAT_PADDLE_BRAID("boat_paddle_braid"),
    BANK_BECKON("bank_beckon"),
    WATER_BECKON("water_beckon"),
    BOAT_GATHER("boat_gather"),
    BOAT_EAT("boat_eat"),
    BOAT_DRINK("boat_drink"),
    BOAT_BOARD("boat_board"),
    BOAT_TOILET("boat_toilet"),
    KID_BRIM_SPLASH("kid_brim_splash"),
    KID_MIMIC_PADDLE("kid_mimic_paddle"),
    KID_HIDE_BEHIND("kid_hide_behind"),
    KID_BRIM_HUDDLE("kid_brim_huddle"),
    BOAT_SHELTER("boat_shelter"),
    AQUATIC_HAT_CARE("aquatic_hat_care"),
    HAT_CRADLE("hat_cradle"),
    // Marisa's braid takes off, sets down, holds and puts back her own hat (lore hat.py); _AQ: the aquatic Marisa's larger hat floated at a bank.
    HAT_OFF("hat_off"),
    HAT_HOLD("hat_hold"),
    HAT_ON("hat_on"),
    HAT_ON_TOSS("hat_on_toss"),
    HAT_OFF_SELF("hat_off_self"),
    HAT_ON_SELF("hat_on_self"),
    HAT_OFF_AQ("hat_off_aq"),
    HAT_HOLD_AQ("hat_hold_aq"),
    HAT_ON_AQ("hat_on_aq"),
    HAT_OFF_SELF_AQ("hat_off_self_aq"),
    HAT_ON_SELF_AQ("hat_on_self_aq"),
    /** Shell Marisa only; other models fall back to idle. */
    SHELL_RETRACT("shell_retract"),
    HAT_BRIM("hat_brim"),
    BOAT_FIRST_BALANCE("boat_first_balance"),
    HAT_STUMBLE("hat_stumble"),
    HAT_JOSTLE("hat_jostle"),
    WATER_PLUNGE("water_plunge"),
    WATER_STRUGGLE("water_struggle"),
    WATER_STRUGGLE_TAIL("water_struggle_tail"),
    WATER_GASP("water_gasp"),
    WATER_FLAIL("water_flail"),
    WATER_FLAIL_TAIL("water_flail_tail"),
    WATER_RECOVER("water_recover"),
    WATER_HAT_FLIP("water_hat_flip"),
    WATER_HAT_GRIP("water_hat_grip"),
    WATER_HAT_CLIMB("water_hat_climb"),
    BOAT_REASSURE("boat_reassure"),
    BOAT_ALARM_CALL("boat_alarm_call"),
    BOAT_ALARM_WAIT("boat_alarm_wait"),
    BOAT_CALM("boat_calm"),
    BOAT_ANSWER_CALL("boat_answer_call"),
    BRAID_RESCUE_REACH("braid_rescue_reach"),
    BRAID_RESCUE_HOLD("braid_rescue_hold"),
    BRAID_RESCUE_SETTLE("braid_rescue_settle"),
    // Brim-dip, mouth-bite redesign (project original, not canon): see docs/FEATURES.md.
    HAT_BRIM_OFFER("hat_brim_offer"),
    HAT_HOP_UP("hat_hop_up"),
    WATER_BOB_LUNGE("water_bob_lunge"),
    HAT_SLIDE_OVER("hat_slide_over"),
    WATER_MOUTH_GRIP("water_mouth_grip"),
    WATER_HAT_SHAKE("water_hat_shake"),
    WATER_HAT_PUSH("water_hat_push"),
    BOAT_NUDGE_YOUNG("boat_nudge_young"),
    // Braid and mouth tools, capsize and self-rescue (lore aquatic_tools.py; project original, water 11 ruling).
    BRAID_CRADLE_LIFT("braid_cradle_lift"),
    // Marisa's braid lifting a young onto her brim edge and back down (lore braid_keys.py; ParentCarry.BRIM_LIFT).
    BRAID_BRIM_LIFT("braid_brim_lift"),
    BRAID_BRIM_LOWER("braid_brim_lower"),
    BE_CRADLED("be_cradled"),
    MOUTH_BITE_HOLD("mouth_bite_hold"),
    MOUTH_RELEASE("mouth_release"),
    MOUTH_ITEM_PICK("mouth_item_pick"),
    BOAT_THROWN("boat_thrown"),
    WATER_HAT_RIGHT("water_hat_right"),
    BOAT_CARGO_STOW("boat_cargo_stow"),
    BOAT_CARGO_FETCH("boat_cargo_fetch"),
    BOAT_JETTISON("boat_jettison"),
    // Resting crew of the hat home (hat_deck_layout.json crew, ecology design D 3.4; project original).
    BOAT_RIM_PEEK("boat_rim_peek"),
    // Pet shop, exam and raising performances (lore recipe v13, all standard forms).
    THINK("think"),
    NERVOUS("nervous"),
    PROUD("proud"),
    HOME_DECLARE("home_declare"),
    HOME_DECLARE_TIMID("home_declare_timid"),
    JOY_JUMP("joy_jump"),
    SULK("sulk"),
    HIDE_FACE("hide_face"),
    BEG("beg"),
    OFFER_PLEA("offer_plea"),
    OFFER_SPLIT("offer_split"),
    BOW("bow"),
    SHY("shy"),
    DOZE_OFF("doze_off"),
    STRUGGLE("struggle"),
    BASKET_IN("basket_in"),
    BASKET_OUT("basket_out"),
    IGNORE("ignore"),
    RESTRAIN("restrain"),
    // Badge social arcs (lore recipe v16, all standard forms).
    SNATCH_PULL("snatch_pull"),
    STAND_GROUND("stand_ground"),
    OFFER_BITE("offer_bite"),
    // Begging tantrum and departure (lore recipe base-motions, all standard forms): a planted two-stamp tantrum, and the walk
    // with one look back over the shoulder (it carries its own steps, see walks()).
    STAMP("stamp"),
    WALK_LOOK_BACK("walk_look_back"),
    // Motion library gaps filled (lore recipe base-motions, all standard forms): the fast bounding gait of a panic flight, the
    // spit that throws a refused bite back out (it starts on the tick the item drops), and the parting played in place.
    RUN("run"),
    FRAIL_WALK("frail_walk"),
    /** The roaming band's bold members: the chest-out sideways-rolling walk and the slow head-up stand. */
    SWAGGER_WALK("swagger_walk"),
    SWAGGER_IDLE("swagger_idle"),
    WEAK_CRAWL("weak_crawl"),
    REJECT_OR_SPIT("reject_or_spit"),
    SPIT_ALONE("spit_alone"),
    FAREWELL("farewell"),
    TURN_AWAY_TEARFUL("turn_away_tearful"),
    // Motion library gaps (lore recipe base-motions): the watch kept at a pane and its weary form, the hair and tail mood displays
    // shown with a face-only reaction (braid, sideburns, Chen tails; other forms move only the body), and Patchouli's cough.
    CROUCH_WATCH("crouch_watch"),
    CROUCH_WATCH_WEARY("crouch_watch_weary"),
    MOOD_FLUTTER("mood_flutter"),
    MOOD_FLICK("mood_flick"),
    MOOD_DROOP("mood_droop"),
    COUGH_MUKYU("cough_mukyu"),
    BOAT_LABOR("boat_labor"),
    BOAT_LABOR_SQUEEZED("boat_labor_squeezed"),
    // Weather and warmth moments (lore recipe v18, all standard forms): pressed beside a partner on its left or right in the rain,
    // flattened from a thunderstorm, basking flat in the winter sun.
    RAIN_HUDDLE_LEFT("rain_huddle_left"),
    RAIN_HUDDLE_RIGHT("rain_huddle_right"),
    COWER("cower"),
    COVER_HIDE("cover_hide"),
    SUNBATHE("sunbathe"),
    // A frightened puff with tears (lore recipe): a parent taunting a predator away from its child (moment behavior_protect_taunt).
    PUFF_TEARY("puff_teary"),
    // Landed base rig: launch .36, impact .52, settled 1.1 seconds.
    LUNGE_RAM("lunge_ram"),
    // Face squashed on a pane (GlassPress): launch .3, contact .6, impact (peel) 1.3, settled 1.9 seconds.
    GLASS_PRESS("glass_press"),
    SUKKIRI_PAIR_LOOP("sukkiri_pair_loop"),
    SUKKIRI_MAMU_LOOP("sukkiri_mamu_loop"),
    SUKKIRI_PAIR_CLIMAX("sukkiri_pair_climax"),
    SUKKIRI_MAMU_CLIMAX("sukkiri_mamu_climax"),
    SUKKIRI_ALICE_LOOP("sukkiri_alice_loop"),
    SUKKIRI_HELD_LOOP("sukkiri_held_loop"),
    SUKKIRI_HELD_CLIMAX("sukkiri_held_climax"),
    SUKKIRI_ALICE_CHASE("sukkiri_alice_chase"),
    SUKKIRI_AFTER_DAZED("sukkiri_after_dazed"),
    SUKKIRI_AFTER_TENDER("sukkiri_after_tender"),
    SUKKIRI_AFTER_PROUD("sukkiri_after_proud"),
    SUKKIRI_AFTER_MANIC("sukkiri_after_manic"),
    // Everyday sneeze (lore recipe): dust or cold reflex, own face timeline.
    SNEEZE_C("sneeze_c"),
    // Newspaper-stack paper source and cold plain-gap cover (lore recipe paper family + mouth_item_place).
    MOUTH_ITEM_PLACE("mouth_item_place"),
    PAPER_PULL("paper_pull"),
    PAPER_COVER_UNDER("paper_cover_under"),
    PAPER_COVER_CHILD("paper_cover_child"),
    COLD_SHIVER("cold_shiver"),
    // R5 cold stiffening (lore recipe cold-stiff family): curling into the freeze, motionless frozen hold, and thawing recovery.
    COLD_CURL("cold_curl"),
    COLD_STIFF("cold_stiff"),
    COLD_THAW("cold_thaw"),
    // F8 non-yukkuri syndrome (lore recipe non-yu family): motionless taut rigid lock-up and convulsive in-place seizure tremor.
    SEIZE_RIGID("seize_rigid"),
    SEIZE_TREMBLE("seize_tremble"),
    // A bout's phases (lore recipe sumo family): the braced stance, one shove cheek to cheek (motor Clash), the winner's pose; the body
    // that was shoved (motor Stagger): rocked back, thrown and caught, or down on its rump and up again; and both out of breath (motor Breathe).
    SUMO_READY("sumo_ready"),
    SUMO_SHOVE("sumo_shove"),
    SUMO_WIN("sumo_win"),
    STAGGER("stagger"),
    STAGGER_CATCH("stagger_catch"),
    STAGGER_SIT("stagger_sit"),
    CATCH_BREATH("catch_breath"),
    // Knock-down onto the back (lore knockdown family): supine slide, one failed struggle per loop, the roll back up, and the braid
    // pulling a hat that was pushed back straight again.
    SUPINE_SLIDE("supine_slide"),
    SUPINE_STRUGGLE("supine_struggle"),
    SUPINE_GETUP("supine_getup"),
    HAT_STRAIGHTEN("hat_straighten"),
    NOD("nod"),
    // The farewell to a dead relative: take the body off backwards, lick the stain away, cover, smooth, mark and take leave.
    DRAG_BACK("drag_back"),
    WIPE_GROUND("wipe_ground"),
    GRAVE_LAY("grave_lay"),
    GRAVE_LAY_SMALL("grave_lay_small"),
    GRAVE_SMOOTH("grave_smooth"),
    GRAVE_STICK("grave_stick"),
    GRAVE_STICK_PLANT("grave_stick_plant"),
    GRAVE_VIGIL("grave_vigil"),
    GRAVE_LAST_LOOK("grave_last_look");

    private final String id;

    YukkuriAction(String id) { this.id = id; }

    public String id() { return id; }
    /** Seconds, from the clip data. */
    /** The cheek-puffing clips: a predator body never plays them. */
    public static boolean puffClip(String id) { return id.equals(PUFF.id) || id.equals(PUFF_TEARY.id) || id.equals(BOAT_PUFF.id); }
    /** The cheek-puffing faces: a predator body never shows them. */
    public static boolean puffFace(String face) { return face.equals("puff") || face.equals("puff_open") || face.equals("puff_teary"); }
    public double duration() { return ClipMarkers.of(id).seconds(); }
    public int durationTicks() { return ClipMarkers.of(id).ceilTicks(); }
    public boolean loops() { return ClipMarkers.of(id).loop(); }
    public boolean holdsEndPose() { return id.endsWith("_extend"); }
    /** A clip that carries its own steps: shown as a reaction, it replaces the walk while the body travels. */
    public boolean walks() { return id.startsWith("walk_"); }
    /** A ground gait the body shows while it travels on its own feet: the walk, the frail shamble and the weak crawl. */
    public static boolean gait(String id) {
        return WADDLE.id.equals(id) || FRAIL_WALK.id.equals(id) || WEAK_CRAWL.id.equals(id) || SWAGGER_WALK.id.equals(id);
    }
    /** A clip whose body leaves the ground: the hop-run, hops and the joy jump. YukkuriSync writes every clip through one gate that plays idle in place of these for a body that cannot spring. */
    public boolean hops() { return this == HOP || this == HOP_LEG || this == HAT_HOP_UP || this == JOY_JUMP || this == RUN; }
    public static boolean sukkiri(String id) { return id.startsWith("sukkiri_"); }
    /** The external knock-down clips (motor/BodyRoll's supine sequence). */
    public boolean knockdown() { return this == SUPINE_SLIDE || this == SUPINE_STRUGGLE || this == SUPINE_GETUP || this == HAT_STRAIGHTEN; }
    public static boolean sumo(String id) { return id.startsWith("sumo_"); }
    /** Sumo clip whose authored face timeline owns the face: ready stance. Winner pose goes through reaction/gladFace/comfort, and shoves use clip-owned faces in PresentationArbiter. */
    public static boolean sumoFixedFace(String id) { return SUMO_READY.id.equals(id); }
    /** The winner's pose at the end of a sumo bout: it stands in it for its authored length, so no stroll replaces it with the walk. */
    public boolean sumoEnd() { return this == SUMO_WIN; }
    /** Shared food-refusal clip choice: offered food gets the side-face pout; eating alone gets the plain disgust/let-down variant. */
    public static YukkuriAction foodRefusal(boolean offered) { return offered ? REJECT_OR_SPIT : SPIT_ALONE; }
    private static final Map<String, YukkuriAction> BY_ID = buildById();
    private static Map<String, YukkuriAction> buildById() {
        var map = new HashMap<String, YukkuriAction>(values().length * 2);
        for (var action : values()) map.putIfAbsent(action.id, action);
        return map;
    }
    public static Optional<YukkuriAction> byId(String id) {
        return Optional.ofNullable(BY_ID.get(id));
    }
}
