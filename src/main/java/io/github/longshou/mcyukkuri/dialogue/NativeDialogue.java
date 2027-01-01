package io.github.longshou.mcyukkuri.dialogue;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.IntUnaryOperator;
import java.util.function.Predicate;
import net.minecraft.util.RandomSource;

/** Packaged, curated native dialogue. No client types or Mod dialogue fallback. */
public final class NativeDialogue {
    public record Line(String id, String key, String species, String age, List<String> events, int ticks, String sound, String quirk,
                       String variant, Map<String, String> voices, Map<String, Integer> voiceTicks) {
        /**
         * A shared line has one recording per speaker species and stage. Species-specific lines
         * carry a fixed recording, so this returns their ordinary sound unchanged.
         */
        public String soundFor(String speakerSpecies, String speakerTier) {
            if (voices == null || voices.isEmpty()) return sound == null ? "" : sound;
            String chosen = voices.get(speakerSpecies + "." + speakerTier);
            if (chosen == null) chosen = switch (speakerTier) {
                case "baby", "juvenile" -> voices.get(speakerSpecies + ".young");
                case "young" -> voices.get(speakerSpecies + ".juvenile");
                default -> null;
            };
            if (chosen == null) chosen = voices.get(speakerSpecies + ".adult");
            if (chosen == null) chosen = sound;
            return chosen == null ? "" : chosen;
        }

        /**
         * Duration in ticks matching the speaker's own voice recording when per-voice timings exist,
         * falling back across young/juvenile/adult and finally to {@link #ticks}.
         */
        public int ticksFor(String speakerSpecies, String speakerTier) {
            if (voiceTicks == null || voiceTicks.isEmpty()) return ticks;
            Integer chosen = voiceTicks.get(speakerSpecies + "." + speakerTier);
            if (chosen == null) chosen = switch (speakerTier) {
                case "baby", "juvenile" -> voiceTicks.get(speakerSpecies + ".young");
                case "young" -> voiceTicks.get(speakerSpecies + ".juvenile");
                default -> null;
            };
            if (chosen == null) chosen = voiceTicks.get(speakerSpecies + ".adult");
            return chosen != null && chosen >= 1 ? chosen : ticks;
        }
    }
    private static final Map<String, Line> LINES;
    private static final Map<String, List<Line>> EVENTS;
    static {
        Map<String, Line> lines = new LinkedHashMap<>();
        Map<String, List<Line>> events = new HashMap<>();
        try (var stream = NativeDialogue.class.getResourceAsStream("/assets/mcyukkuri/dialogue/catalog.json")) {
            if (stream == null) throw new IllegalStateException("Missing native dialogue catalog");
            for (Line line : new Gson().fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), Line[].class)) {
                if (line.ticks() < 1 || lines.put(line.key(), line) != null) throw new IllegalStateException("Invalid dialogue " + line.id());
                for (String event : line.events()) events.computeIfAbsent(indexKey(line.species(), line.age(), line.quirk(), event), k -> new ArrayList<>()).add(line);
            }
        } catch (Exception e) { throw new ExceptionInInitializerError(e); }
        events.replaceAll((key, choices) -> List.copyOf(choices));
        LINES = Collections.unmodifiableMap(lines);
        EVENTS = Collections.unmodifiableMap(events);
    }
    public static Line byKey(String key) { return LINES.get(key); }
    public static Collection<Line> lines() { return LINES.values(); }
    public static Set<String> events() {
        Set<String> result = new TreeSet<>();
        for (Line line : lines()) result.addAll(line.events());
        return result;
    }
    private static String indexKey(String species, String tier, String quirk, String event) {
        return species + "/" + tier + "/" + event + (quirk == null || quirk.isEmpty() ? "" : "/" + quirk);
    }
    /**
     * Baby and juvenile can fall back to young, and young to juvenile. Species lines keep their own quirk first;
     * when a quirked species has only tic-neutral lines for the event, those are used before falling back to shared lines.
     * Adults keep their own tier. For each variant where the species has fewer than {@link #SHARED_FILL_BELOW} own lines,
     * lines from the shared {@code * / *} pool join after the species' own lines ({@code null} and {@code "plain"}
     * are treated as the same variant); with three or more own lines, shared lines of that variant stay out.
     */
    public static List<Line> choices(String species, String tier, String quirk, String event) {
        return resolveChoices(EVENTS, species, tier, quirk, event);
    }

    static List<Line> resolveChoices(Map<String, List<Line>> events, String species, String tier, String quirk, String event) {
        var exact = events.get(indexKey(species, tier, quirk, event));
        var specific = exact != null ? exact : tierFallback(events, species, tier, quirk, event);
        if (specific == null && quirk != null && !quirk.isEmpty()) {
            var neutral = events.get(indexKey(species, tier, null, event));
            specific = neutral != null ? neutral : tierFallback(events, species, tier, null, event);
        }
        var shared = events.get(indexKey("*", "*", null, event));
        if (specific == null) return shared != null ? shared : List.of();
        return mergeWithShared(specific, shared);
    }

    private static List<Line> tierFallback(Map<String, List<Line>> events, String species, String tier, String quirk, String event) {
        return switch (tier) {
            case "baby", "juvenile" -> events.get(indexKey(species, "young", quirk, event));
            case "young" -> events.get(indexKey(species, "juvenile", quirk, event));
            default -> null;
        };
    }

    /** Shared lines of a variant join unless the kind already has at least this many own lines of that variant. */
    static final int SHARED_FILL_BELOW = 3;

    private static List<Line> mergeWithShared(List<Line> specific, List<Line> shared) {
        if (shared == null || shared.isEmpty()) return specific;
        Map<String, Integer> ownCounts = new HashMap<>();
        for (Line line : specific) ownCounts.merge(variantKey(line.variant()), 1, Integer::sum);
        List<Line> extra = null;
        for (Line line : shared) {
            if (ownCounts.getOrDefault(variantKey(line.variant()), 0) < SHARED_FILL_BELOW) {
                if (extra == null) extra = new ArrayList<>();
                extra.add(line);
            }
        }
        if (extra == null) return specific;
        List<Line> merged = new ArrayList<>(specific.size() + extra.size());
        merged.addAll(specific);
        merged.addAll(extra);
        return List.copyOf(merged);
    }

    private static String variantKey(String variant) {
        return variant == null || variant.isEmpty() ? "plain" : variant;
    }
    /** Resolved event id and candidate lines after owner-relation routing and safe fallback. */
    public record Resolved(String event, List<Line> choices) {}

    /**
     * Routes {@code event} through {@link SpeechAddress#toward} when addressing the owner.
     * Falls back to the shared event ONLY when the owner event has no line for this speaker's species/tier
     * AND only to shared lines whose Chinese text carries no harsh or generic human address.
     */
    public static Resolved resolve(String species, String tier, String quirk, String event, SpeechAddress.HumanRelation relation) {
        String routed = SpeechAddress.toward(event, relation);
        if (routed.equals(event)) return new Resolved(event, choices(species, tier, quirk, event));
        var ownerChoices = choices(species, tier, quirk, routed);
        if (!ownerChoices.isEmpty()) return new Resolved(routed, ownerChoices);
        var sharedChoices = choices(species, tier, quirk, event);
        return resolveFallback(routed, ownerChoices, event, sharedChoices, line -> SpeechAddress.hasHarshAddress(ZhCn.TEXT.get(line.key())));
    }

    /** Pure fallback resolution for owner-routed events: shared lines with harsh/generic address are never admitted. */
    static Resolved resolveFallback(String ownerEvent, List<Line> ownerChoices, String sharedEvent, List<Line> sharedChoices,
                                    Predicate<Line> hasHarsh) {
        if (!ownerChoices.isEmpty()) return new Resolved(ownerEvent, ownerChoices);
        var safe = sharedChoices.stream().filter(line -> !hasHarsh.test(line)).toList();
        return new Resolved(sharedEvent, safe);
    }

    /**
     * Prefer a line neighbours haven't just said, then a fresh line matching the ordered style chain (own lines weighted 2:1 over shared), then the least recently spoken.
     * {@code beat}: the style names the face or act already chosen, so only its own lines are said while any is fresh.
     */
    public static Line select(List<Line> choices, List<String> styleOrder, boolean beat, List<String> recent, Set<String> nearby, RandomSource random) {
        return selectLine(choices, styleOrder, beat, recent, nearby, random::nextInt);
    }

    static boolean isAddressCarrying(List<Line> choices) {
        for (Line line : choices) {
            if (SpeechAddress.isAddressVariant(line.variant())) return true;
            for (String ev : line.events()) {
                if (SpeechAddress.isOwnerEvent(ev)) return true;
            }
        }
        return false;
    }

    static Line selectLine(List<Line> choices, List<String> styleOrder, List<String> recent, Set<String> nearby, IntUnaryOperator nextInt) {
        return selectLine(choices, styleOrder, false, recent, nearby, nextInt);
    }

    /** How much likelier a line of the speaker's own temper is than a plain one sharing its turn. */
    private static final int TEMPER_WEIGHT = 3;

    static Line selectLine(List<Line> choices, List<String> styleOrder, boolean beat, List<String> recent, Set<String> nearby, IntUnaryOperator nextInt) {
        if (choices.isEmpty()) return null;
        boolean addressCarrying = isAddressCarrying(choices);
        List<Line> allowed = choices.stream().filter(line -> {
            String v = line.variant();
            if (v != null && DialogueStyle.STATE_VARIANTS.contains(v) && !styleOrder.contains(v)) return false;
            return !addressCarrying || v == null || "plain".equals(v) || styleOrder.contains(v);
        }).toList();
        if (allowed.isEmpty()) return null;
        var candidates = allowed.stream().filter(line -> !nearby.contains(line.key())).toList();
        if (candidates.isEmpty()) candidates = allowed;
        var fresh = candidates.stream().filter(line -> !recent.contains(line.key())).toList();
        if (fresh.isEmpty()) return Collections.min(candidates, Comparator.comparingInt(line -> recent.indexOf(line.key())));
        // A temper with only a line or two would say the same words every time: it shares its turn with the next styles, down to plain.
        boolean shares = !beat && !DialogueStyle.takesStance(styleOrder);
        List<Line> pool = new ArrayList<>();
        for (String style : styleOrder) {
            for (Line line : fresh) if (style.equals(variantKey(line.variant()))) pool.add(line);
            if (!pool.isEmpty() && (!shares || pool.size() >= SHARED_FILL_BELOW || !DialogueStyle.sharesTurn(style))) break;
        }
        if (pool.isEmpty()) pool = fresh.stream().filter(line -> line.variant() == null).toList();
        if (pool.isEmpty()) {
            if (addressCarrying) return null;
            pool = fresh;
        }
        if (pool.size() == 1) return pool.getFirst();
        int total = 0;
        for (Line line : pool) total += weight(line);
        int pick = nextInt.applyAsInt(total);
        for (Line line : pool) {
            pick -= weight(line);
            if (pick < 0) return line;
        }
        return pool.getLast();
    }

    private static int weight(Line line) {
        return ("*".equals(line.species()) ? 1 : 2) * ("plain".equals(variantKey(line.variant())) ? 1 : TEMPER_WEIGHT);
    }
    /** Whether this exact tier (no fallback) has a line for the event. */
    public static boolean has(String species, String tier, String quirk, String event) { return EVENTS.containsKey(indexKey(species, tier, quirk, event)); }
    /** Small talk and lane manners: what a body says when nothing else fills its heart ({@code YukkuriEntity#strongMoment} silences them). */
    public static boolean everyday(String event) {
        return switch (event) {
            case "yield_way", "yield_pass", "lane_blocked", "lane_blocked_sleep", "lane_giveup",
                 "hello", "hello_shop", "hello_newborn", "peer", "peer_badge_greet", "known_peer", "house_peek" -> true;
            default -> false;
        };
    }
    public static boolean isToiletDone(String event) {
        return "toilet_done".equals(event) || "toilet_done_boat".equals(event);
    }
    public static boolean isWaitFamily(String event) {
        return "wait_family".equals(event) || "wait_family_regroup".equals(event)
                || "wait_family_see_off".equals(event) || "wait_family_wait_child".equals(event);
    }
    public static boolean isColdEvent(String event) {
        return "cold".equals(event) || "cold_ask_warm".equals(event);
    }
    public static boolean isHungryEvent(String event) {
        return "hungry".equals(event) || "hungry_child_mash".equals(event) || "hungry_stem".equals(event)
                || "hungry_stranded".equals(event) || "hungry_quarrel".equals(event)
                || "hungry_pet_refuse".equals(event) || "hungry_empty_nest".equals(event)
                || "hungry_pet_cmd_cancel".equals(event);
    }
    public static boolean isLostParentEvent(String event) {
        return "lost_parent".equals(event) || "lost_parent_moved_on".equals(event);
    }
    public static boolean isProtectTauntEvent(String event) {
        return "protect_taunt".equals(event) || "protect_taunt_predator".equals(event) || "protect_taunt_peer".equals(event);
    }
    /** One-shot rescue, help, alarm, and kin-distress calls that may enter the post-line speech gap (periodic repeats like {@code water_help} keep it). */
    public static boolean ignoresGap(String event) {
        return switch (event) {
            case "family_alarm_call", "family_alarm_answer", "braid_rescue_offer",
                 "braid_rescue_grip", "braid_rescue_mouth_grip",
                 "child_spotted", "pile_thief_seen", "pile_call_others",
                 "kin_plea_nuzzle", "kin_plea_kowtow", "kin_plea_cry", "kin_charge",
                 "kin_plea_nuzzle_more", "kin_plea_kowtow_more", "kin_plea_cry_more", "kin_charge_more",
                 "kin_grip_cry", "kin_released_sob", "person_came_running", "airborne", "lifted_sky",
                 "greet_sleepy", "greet_mouth_full", "greet_hurt", "greet_afraid",
                 "greet_beaten", "greet_angry", "greet_plead", "greet_broken" -> true;
            default -> false;
        };
    }
    /** Whether an incoming line may break off a running equal-priority cry (for example, spotting the missing child mid-sob). */
    public static boolean breaksRunning(String runningEvent, String incomingEvent) {
        return "child_call_tears".equals(runningEvent) && "child_spotted".equals(incomingEvent);
    }

    /** Heat, courtship, aftermath, and elopement events are strictly adult-only and spoken by sexually mature adults. */
    public static boolean adultOnly(String event) {
        if (event == null) return false;
        return switch (event) {
            case "heat_start", "heat_want", "heat_unmet", "heat_refuse",
                 "heat_relief_1", "heat_relief_2", "heat_relief_3",
                 "courtship", "courtship_held", "courtship_refused",
                 "aftermath_realize", "aftermath_shock",
                 "elope_invite", "elope_leave",
                 "confess", "confess_mate",
                 "sukkiri_boast", "sukkiri_boast_ask", "sukkiri_boast_praised",
                 "sukkiri_boast_shock", "sukkiri_boast_wait",
                 "sukkiri_hide", "sukkiri_lie", "sukkiri_naive",
                 "exam_hide_fail",
                 "rapem_hunt", "rapem_act", "rapem_moan",
                 "rapem_review_good", "rapem_review_bad", "rapem_buffet",
                 "rapem_alarm", "rapem_flee", "rapem_victim",
                 "rapem_victim_climax", "rapem_victim_safe", "rapem_victim_after" -> true;
            default -> false;
        };
    }

    /** Resolves the voice/text tier for {@code event}; returns {@code null} when an adult-only event is refused for an immature body. */
    public static String resolveTier(String event, String requestedTier, boolean firstNewbornHello, boolean pairingEligible) {
        if (adultOnly(event)) return pairingEligible ? "adult" : null;
        return firstNewbornHello ? "young" : requestedTier;
    }

    public static int priority(String event) {
        return switch (event) {
            // A child missing, seen again and pressed close: the shout and the cries break in, the calls and the words after take their turn.
            case "child_call_tears", "child_spotted", "child_sees_parent", "child_answer_cry",
                 "child_search_start", "count_children_missing" -> 3;
            case "child_call_ask", "child_call_loud", "child_search_ask_peer", "child_search_blame", "child_search_grumble",
                 "child_answer_here", "child_lost_brave", "child_lost_brave_water", "reunion_relief", "reunion_brief", "reunion_child",
                 "reunion_scold", "reunion_comfort", "reunion_home", "kin_returned" -> 2;
            // Somebody at the food pile: the gasp breaks in, what is said to the thief and over the food keeps its turn.
            case "pile_thief_seen", "pile_call_others", "cold_rescue_call" -> 3;
            case "pile_shout_yukkuri", "pile_shout_human", "pile_press_yukkuri", "pile_press_human", "pile_scold_away", "pile_look_after",
                 "pile_plead_yukkuri", "pile_plead_human", "pile_whimper", "pile_mourn", "pile_friend_took",
                 "cold_rescue_go", "cold_rescue_relieved", "home_guard_join" -> 2;
            // What a body answers to food held out to it, or put into its hat.
            case "food_full", "food_later", "food_suspicious", "food_greedy_full", "food_for_child", "food_take_for_child", "food_found_bowl", "food_spoilt", "food_proud", "food_smells_bad",
                 "hat_food_full", "hat_food_stored", "dose_refuse" -> 2;
            // A call a body in danger must hear: an alarm, and the rescuer's call to the young she goes for (it finds her by it).
            case "family_alarm_call", "family_alarm_answer", "braid_rescue_offer" -> 4;
            case "wounded", "wounded_owner", "wounded_leak", "wounded_leak_heavy", "wounded_leak_critical", "wounded_dropped", "wounded_fall", "wounded_pin", "wounded_coat_crush",
                    "hurt_flee", "hurt_defy", "hurt_freeze", "hurt_endure", "hurt_tame_plea",
                    "hurt_plea", "plea_spare", "plea_spare_owner", "plea_spare_pinned", "plea_spare_home",
                    "afraid", "afraid_owner", "afraid_flood", "afraid_peer", "afraid_threat", "afraid_lesson", "afraid_human",
                    "watch_startle", "family_alarm_flee", "lost_accessory", "accessory_cut", "accessory_taken", "accessory_snatched", "accessory_unreachable", "family_died", "lost_parent", "lost_parent_moved_on", "owner_lost", "birth", "non_yukkuri", "non_yukkuri_wither", "renamed_upset",
                    "dying", "dying_kin", "kin_dying", "stem_detached", "owner_died", "sacrifice",
                    "protect_taunt", "protect_taunt_predator", "protect_taunt_peer", "protect_shield", "protect_threat", "protect_peer",
                    "offer_ask", "offer_insist", "offer_give", "offer_refuse", "offer_eat", "offer_grief", "offer_spared",
                    "offer_hesitate", "offer_refuse_corpse", "offer_witness_plea",
                    "boat_rock_startle", "water_help", "hull_feels_heavy_warm", "hull_feels_heavy_cold",
                    "braid_rescue_grip", "braid_rescue_mouth_grip",
                    "self_rescue_hat", "self_rescue_hat_seek", "self_rescue_grip",
                    "self_rescue_climb", "self_rescue_slip", "hat_drifting", "hat_out_of_reach", "hurt", "hurt_spicy", "hurt_glass",
                    "sole_burned", "leak", "swaddle_soiled", "eat_waste", "pee_leak_cry", "pee_sprayed",
                    "hair_cut_fear", "den_sealed_fear", "den_raided_fear", "burrow_collapse", "arm_grabbed",
                    "newborn_hurt_fear", "red_eye_omen", "witnessed_attack", "learned_witness_fear",
                    "learned_cue_fear", "learned_cue_owner", "fire_fear", "predator_swat", "predator_cornered",
                    "shelter_removed_fear", "street_kicked",
                    "person_came_running", "person_slip_cry", "person_struck_me", "person_struck_kin", "person_struck_friend", "person_struck_known",
                    "person_insolent_struck", "doll_snatch_flee",
                    "lifted_stranger_start", "gripped_stranger_hold", "kin_lift_attack", "airborne", "lifted_sky",
                    "greet_sleepy", "greet_mouth_full", "greet_hurt", "greet_afraid",
                    "greet_beaten", "greet_angry", "greet_plead", "greet_broken",
                    "renamed_protest", "renamed_despair", "renamed_broken",
                    "raincoat_birth_ask" -> 3; // sole_burned: the hot-foot cry must not be cut by the same hit's wounded; leak: the involuntary accident outranks the urge line it follows
            // Seeing newborns unexpectedly after missing the birth, and the play-equipment too-big opening beats.
            case "late_birth_surprise" -> 3;
            case "late_birth_overjoyed", "late_birth_sorry", "late_birth_boast",
                 "play_too_big_bold", "play_too_big_vain", "play_too_big_timid", "play_too_big_parent" -> 2;
            // What a fright leaves to be said, the stroke's answer (gentle) and the nuzzle are performance lines, not chatter.
            case "shaken_after", "taunt_flinch_cry", "shaken_check", "gentle", "kneaded_glad", "kneaded_squeal", "rub_enough", "wash_cold", "wash_ease", "nuzzle", "nuzzle_comfort_child", "fed", "predator_meal_tasty", "returned_accessory", "accessory_reassembled", "accessory_returned_player",
                    "treated", "treated_owner", "treated_wound", "treated_scar", "treated_mold", "newborn", "hatched", "awake", "awake_morning", "lesson_learned",
                    "child_worry_parent", "child_flee_diverted", "rule_witnessed", "den_call_answer", "leader_gone_sad", "migrate_news",
                    "first_sail_hello", "owner_reunion", "succession_hello", "settlement_hello",
                    "pair_formed", "own_name_ack", "exam_intro", "audience_cheer", "audience_cheer_dance", "settlement_welcome", "junk_greeting",
                    "thing_snatch", "hat_stores_refuse", "kotatsu_stew_refuse", "greet_after_wail", "lesson_wait_start",
                    "keepsake_pickup", "shard_partial", "den_evicted_shrug", "dish_guard_claim",
                    "share_child", "share_doll", "share_stew", "share_nest", "share_surplus",
                    "house_pickup_egg", "house_pickup_food", "house_pickup_lint",
                    "house_deposit_egg", "house_deposit_food", "house_deposit_lint",
                    "child_lost_call", "land_beside_child", "await_adoption", "wild_adopted", "care_answer", "kin_welcome_back",
                    "family_alarm_calm", "braid_rescue_safe", "braid_rescue_safe_ashore", "self_rescue_safe", "hat_recovered",
                    "glass_wait", "glass_child_answer", "glass_ram", "glass_farewell", "search_family", "search_family_captured", "call_aboard", "care_ashore" -> 2;
            case "give_up_search", "give_up_search_abandon" -> 3;
            // A parent's plea or charge for its young in a person's hand, the young's wail and sob, and the parent's first words on reaching it:
            // cries of the moment, never swallowed by chatter.
            case "kin_plea_nuzzle", "kin_plea_kowtow", "kin_plea_cry", "kin_charge", "kin_grip_cry", "kin_reunion", "kin_stand", "kin_beg" -> 3;
            // The heavier plea at a further blow, and the sob as the hand opens, come inside the 5 s grip while the first plea or the
            // wail (rank 3) still runs: they break in on it, as the hand's new act does.
            case "kin_plea_nuzzle_more", "kin_plea_kowtow_more", "kin_plea_cry_more", "kin_charge_more", "kin_released_sob" -> 4;
            // The huddle and the gentle lift, the owner's return (welcome or holding back), the jealous crowd, the apology and its answer, and
            // the young comforting its cowed parent: beats of a scene, in turn with the others nearby.
            case "kin_huddle", "kin_lift_calm", "kin_lift_tense", "kin_lift_tense_down", "owner_welcome_leap", "owner_welcome_calm", "owner_welcome_hang_back",
                 "owner_welcome_torn", "gentle_owner_torn", "gentle_owner_flinch",
                 "owner_welcome_aloof", "jealous_puff", "jealous_shove", "jealous_gave_up", "quarrel_apology", "quarrel_apology_answered",
                 "kin_comfort_come", "kin_comfort_come_cowed", "kin_comfort_pressed", "kin_comfort_received", "kin_beside" -> 2;
            // A discipline beat's own words come in the same tick as the scold's generic answer (rank 2) and must replace it.
            case "scold_endure", "scold_shrink", "scold_break", "scold_crushed", "scold_contrast_dazed", "scold_contrast_ashamed" -> 3;
            // Peer-wake call/shout breaks in on and replaces any running blocked-lane complaint (rank 2); a peer startled awake cries out at once.
            case "wake_call", "wake_shout", "wake_startle_peer", "wake_startle_alarm", "wake_startle_approach",
                 "wake_dazed", "wake_dazed_alarm", "wake_dazed_hit", "wake_dazed_touch", "stuck_help", "owner_grip_release", "owner_abandoned",
                 "rub_peek", "rub_more" -> 3;
            // The wail of a blow on a cowed pet, and the betrayal a tick after the hand that comforted it struck, replace the struck cry and the
            // discipline beat of the same blow (said at rank 3).
            case "flick_cry_out", "betrayed" -> 4;
            // Period onset, the staged sukkiri completion, its unmet ending and the aftermath realization
            // are one-off state beats; they must not be swallowed by ordinary chatter.
            case "heat_start", "heat_relief_1", "heat_relief_2", "heat_relief_3", "heat_unmet", "aftermath_realize",
                 "heat_refuse", "rapem_hunt", "rapem_act", "rapem_moan", "rapem_review_good", "rapem_review_bad", "rapem_buffet" -> 2;
            // The hunted victim's alarm, flight and struggle rank with wounds, above everything else.
            case "rapem_alarm", "rapem_flee", "rapem_victim", "rapem_victim_climax", "rapem_victim_safe", "rapem_victim_after" -> 3;
            // Exam and shop performances interrupt ordinary chatter but never urgent distress.
            case "exam_nervous", "exam_answer", "exam_unsure", "exam_hide_fail",
                 "exam_sorry", "exam_pass", "exam_fail", "badge_proud", "shop_appeal", "shop_bought",
                 "shop_sold_sad", "shop_sold_proud",
                 "beg_ask", "beg_offer", "beg_refuse", "beg_plead_again", "beg_pester", "beg_cry", "beg_thanks",
                 "beg_robbed", "beg_chase", "beg_grudge", "beg_help", "beg_curse",
                 "forage_beg_empty", "forage_beg_timid", "forage_beg_weary", "forage_beg_giveup",
                 // Matchmaking, permit, badge-wearing, basket, spray and wild-plea reactions are one-off moments tied to a player action.
                 "date_meet", "date_fond", "permit_glad", "courtship_held", "badge_pinned", "badge_taken", "spray_drowsy",
                 "basket_refuse", "basket_refuse_guarded", "basket_refuse_defiant", "basket_refuse_weary", "basket_enter", "basket_exit",
                 "handover_plea", "tool_appease", "tool_appease_owner", "scorn_hurt", "refuse", "wash_refuse", "receive_mash",
                 "thunder", "deibu_developed", "wild_plea_keep", "pet_report_owner", "pet_report_calm_owner",
                 "predator_restrain", "predator_obey", "predator_defy", "predator_screech",
                 // Badge social arcs: every beat's line must stay in step with its animation, so none may be swallowed by the quiet-gap rule.
                 "badge_envy", "badge_admire", "badge_glance", "badge_ask", "badge_show_kind", "badge_show_kind_owner", "badge_pull_back", "badge_envy_snark", "badge_humble",
                 "badge_thanks", "badge_mock", "badge_retort", "badge_plaza_retort", "pet_report_hurt", "pet_report_hurt_owner", "plea_sad", "plea_sad_shop", "plea_sad_reserve_lost",
                 "badge_pity", "elder_warn", "elder_kind", "caught_guilty", "scolded",
                 "pet_stray_disgust", "stray_shun_retort",
                 "exam_answer_owner", "exam_answer_owner_becoming",
                 // The pet's awe of its owner: rule-change answers, witness reactions, holding back, penance beats and secret-brood responses.
                 "rule_tighten", "rule_tighten_sad", "rule_cower", "rule_sulk", "rule_yield", "rule_loosen", "rule_grateful",
                 "rule_witness_envy", "rule_witness_wary",
                 "rule_bystander_fear", "rule_bystander_gulp", "rule_bystander_good",
                 "rule_hold", "rule_hold_song", "rule_hold_eat", "rule_hold_yard", "rule_hold_bully",
                 "rule_gasp", "rule_mutter", "rule_beg", "rule_vow", "rule_excuse", "rule_wait",
                 "rule_thanks", "rule_accept", "rule_withdraw", "rule_confess", "rule_guilty_shy",
                 "ask_good_proud", "ask_good_sweat", "ask_good_bluff", "ask_stammer", "ask_deflect",
                 "question_confused", "question_wronged", "question_scared",
                 "question_deny", "question_deny_puff", "question_lie", "question_slip",
                 "question_confess", "lie_broken", "question_relief",
                 "confess", "confess_mate", "sukkiri_hide", "sukkiri_lie", "sukkiri_naive",
                 "sukkiri_boast", "sukkiri_boast_ask", "sukkiri_boast_wait", "sukkiri_boast_praised", "sukkiri_boast_shock",
                 "rule_boast", "rule_boast_ask", "rule_boast_wait", "rule_boast_praised", "rule_boast_shock",
                 "partner_blame",
                 // The owner's voice commands: each answers the call just given.
                 "cmd_come", "cmd_come_eager", "cmd_come_afraid", "cmd_come_hesitate", "cmd_follow_distracted", "cmd_follow_hurry", "cmd_stay_fidget", "cmd_nest_sulk", "cmd_lost",
                 "cmd_point_defy", "cmd_point_puzzled", "cmd_point_go", "cmd_point_arrived", "tidy_start", "tidy_done", "tidy_beside",
                 // Its answer to a wheel click, the waking scold and each rung a kindness lifts it up after discipline.
                 "pet_praised", "invite_refuse", "wake_startle", "wake_grumpy", "owner_picked_up", "owner_put_down",
                 // Peer wake answers (take turns after the waker's call/shout) and the failed-wake murmur.
                 "wake_failed", "wake_sorry", "wake_peer_grumpy", "wake_stay", "wake_defy",
                 "soothe_dazed", "soothe_teary_smile", "soothe_nuzzle", "soothe_recovered",
                 // Treats, requests to the owner, mood, walks on the lead and the swaddle answer something the owner just did or ask for something now.
                 "snack_eat", "snack_greedy", "snack_refuse", "ask_food", "ask_water", "ask_snack", "ask_play", "ask_walk", "request_thanks", "request_thanks_wash", "request_thanks_child_fed", "request_sulk", "mood_good",
                 "ask_repeat_worry", "ask_repeat_fear",
                 "human_food_ask", "human_food_demand", "food_complain", "food_delight", "food_delight_bandit", "food_grudge",
                 "food_reluctant", "food_spit", "uneasy", "uneasy_distress", "bitter", "bitter_poison", "glow",
                         "mood_ok", "mood_bad", "mood_bad_no_cover", "harness_tug", "walk_enjoy", "swaddle_on",
                         "lead_pet_on", "lead_hurry", "lead_alarm", "lead_relief", "lead_struggle", "lead_struggle_tired",
                         "lead_spent", "lead_stranger_on", "lead_stranger_off", "lead_stranger_look",
                         "wait_impatient", "wait_quiet", "yield_pass", "lane_blocked", "lane_blocked_sleep", "lane_giveup" -> 2; // all leash and lane-wait lines rank 2: they never block or cut a hurt or distress line (rank 3)
            // These lines answer an event as it happens.
            case "thing_san", "thing_san_keepsake", "thing_san_play", "thing_san_admire", "treasure_stolen", "narrate_steal_bold", "narrate_hide", "doll_talk",
                 "contest_faceoff", "contest_tussle", "contest_won_food", "contest_won_bed", "contest_won_toy", "contest_lost",
                 "contest_yield_polite", "contest_thanks", "contest_yield_complain", "contest_puff", "contest_puff_raid", "contest_puff_fold", "contest_threat",
                 "contest_won_doll",
                 "sumo_start", "sumo_win", "sumo_lose",
                 "doll_snatch_claim", "doll_stolen", "doll_snatch_defy",
                 "addr_human_hostile_wary", "addr_human_hostile_rude",
                 "addr_predator_remilia", "addr_predator_flandre" -> 2;
            // A junk headwear being put on, refused, mocked or taken off answers the person handling the wearer right now.
            case "junk_thanks", "junk_unsure", "junk_indignant", "junk_afraid", "junk_mocked_wince",
                 "leader_gone_fear", "food_dreaded", "hook_rescue_start", "aftermath_shock",
                 "territory_yield_fear", "treatment_panic", "bout_fear", "learned_nest_safe",
                 "disowned_alone", "alone_call", "courtship_refused", "toilet_accident", "forage_gave_up", "dish_wait_giveup",
                 "pee_leak_joy", "pee_leak_ashamed", "pee_leak_shrug", "pee_puddle_disgust",
                 "pee_parent_comfort", "pee_sibling_laugh", "pee_sibling_shrink", "pee_taunt", "pee_admonish", "need_swaddle_care",
                 "stem_call_mother", "stem_foster_accept", "stem_foster_refuse",
                 "stem_owner_imprint", "stem_refused_stray", "stem_alone",
                 "shelter_contest_puff", "gulp_sick",
                 "person_stranger_near", "person_curious_watch",
                 "person_known_near", "person_keeps_following", "person_young_beside",
                 "person_tool_in_hand", "person_sent_off", "person_food_in_hand",
                 "person_insolent_stand", "person_insolent_near", "person_insolent_food", "person_insolent_leave", "person_insolent_refuse",
                 "stray_ask_pester", "stray_ask_timid", "stray_ask_hesitate",
                 "stray_refuse_curse", "stray_refuse_slink", "stray_refuse_droop",
                 "take_it_easy_tired", "take_it_easy_angry",
                 "kin_lift_follow", "kin_lift_protest", "kin_lift_plead", "kin_lift_dare_not", "held_call", "held_spent", "kin_held_fear", "kin_held_creep",
                 "kin_held_follow", "kin_held_plead", "kin_held_scold", "kin_held_ram", "kin_held_weep",
                 "lifted_stranger_hold", "lifted_known_start", "lifted_known_hold", "lifted_put_down",
                  "peer_stranger_greet", "owner_slight", "boxed_fear", "peer_retreat_fear", "person_struck_peer",
                  "parent_feed_care", "parent_accept_care", "parent_meet_kin", "parent_feed_watch", "parent_feed_angry", "parent_feed_wary", "mold_partial_relief",
                  "greet_shy", "greet_exhausted", "greet_puzzled", "greet_bothered",
                  "greet_after_startle", "greet_after_sob", "greet_after_resent" -> 2;
            // The dead and the smell of them: the stench, brief/cold kin-death beats, the taboo meal and the hunt of a hatless monster answer something happening right now.
            case "stench", "eat_kin", "hunt_sweet", "pit_order", "pit_slave_submit", "kin_died_brief", "kin_died_cold" -> 2;
            // Seeing someone eat the dead: the guard's alarm outranks chatter and the drive, relent and give-up words, the witness's disgust and the
            // eater's shame or defiance answer something happening right now (the guard's alarm is a cry of the moment, with the other 3s).
            case "corpse_eater_seen" -> 3;
            case "corpse_guard_warn", "corpse_guard_drive", "corpse_guard_relent", "corpse_guard_give_up", "corpse_eater_unwilling",
                 "corpse_eater_ashamed", "corpse_eater_defiant", "corpse_eater_tempt",
                 "carrion_drawn", "carrion_look", "carrion_stench_retreat",
                 "corpse_eater_tempt_ashamed", "corpse_eater_tempt_greedy", "corpse_eater_tempt_desperate", "corpse_eater_tempt_hollow" -> 2;
            // Settlement calls and headwear beats: a hunt call, a ration, a scolding or a torn / mended ornament answers something that just happened.
            case "accessory_torn", "famine" -> 3;
            // The farewell's and the mould exile's beats are in step with their poses: none may be swallowed by chatter.
            case "farewell_say", "farewell_say_teary", "farewell_bless", "farewell_cry", "farewell_go", "farewell_look_back",
                 "driven_curse", "driven_farewell", "child_curse_parent",
                 "sever_shock", "sever_plea", "sever_grievance", "sever_protest", "sever_farewell", "sever_look_back",
                 "sever_cold_scoff", "sever_cold_leave", "sever_cold_mutter",
                 "sibling_sever_cry_elder", "sibling_sever_cry_younger", "sibling_sever_protest_elder", "sibling_sever_protest_younger", "sibling_sever_scared", "sibling_sever_cold", "sibling_sever_uneasy",
                 "sibling_stepin_plea_elder", "sibling_stepin_plea_younger", "sibling_stepin_soothed", "sibling_stepin_rebuffed",
                 "parent_stepin_soothe_elder", "parent_stepin_soothe_younger", "parent_stepin_nudge", "parent_stepin_ignore",
                 "mold_itch", "mold_self_aware", "mold_notice_unaware", "mold_shun_unaware", "mold_worry_unaware",
                 "malnutrition_start", "malnutrition_recover",
                 "keep_child", "drive_child_tearful", "drive_child_cold", "left_ashore_warm", "left_ashore_cold", "mold_sorrow_mate",
                 "drive_child_tearful_left", "drive_child_cold_left", "left_ashore_again_warm", "left_ashore_again_cold",
                 "left_ashore_last_warm", "left_ashore_last_cold", "wait_calm", "wait_ferry",
                 "wait_again_teary", "wait_again_puff", "wait_again_shrug", "load_hesitate",
                 "vow_partner_young", "vow_to_mother", "vow_to_father", "vow_blame_parent", "vow_for_child",
                 "parting_gaze", "parting_over",
                 "mold_notice", "mold_warn", "mold_scorn", "mold_sorrow", "mold_plea", "mold_resist", "mold_leave", "mold_child_cry" -> 2;
            case "hunt_call", "hunt_join", "hunt_refuse", "hunt_back", "hunt_cancel", "hunt_empty", "ration_give", "ration_get", "unfair_ration", "famine_over", "rule_blocked",
                 "food_refused", "food_withdrawn", "reconcile_refuse", "rule_excuse_defiant",
                 "kin_lift_peer_calm", "kin_lift_peer_tense", "wash_refused_guarded",
                 "eat_corpse", "corpse_guard_flee", "mold_cured_return", "mold_return_plea",
                 "migrate_discuss", "migrate_object", "migrate_agree", "migrate_pack",
                 "migrate_look_back", "migrate_set_out", "migrate_arrive", "grave_clear", "grave_bury", "shard_gathered", "accessory_mended",
                 "hatless_scorn", "hatless_jeer", "hatless_shoo", "hatless_whisper", "hatless_answer", "hatless_monster",
                 "hatless_sanction", "hatless_sanction_drive", "home_declare" -> 2;
            // Muffled vocalisations when cheeks are stuffed full of stored food (replaces ordinary speech >= 1).
            case "mouth_muffle" -> 2;
            case "sleep", "sleep_carrier", "sleep_cover", "sleep_corner", "house_peek", "peer", "peer_badge_greet", "known_peer", "idle" -> 0;
            // Ambient restlessness during a still-running period yields to everything else.
            case "heat_want" -> 0;
            default -> event.startsWith("count_children_") || event.startsWith("count_stock_") ? 2 : 1;
        };
    }

    /** Resolves the bare self-name for {@code {self}}: fat Reimu always calls itself Deibu (灵胖) until thin again. */
    public static String selfName(boolean deibu, String customName, boolean small, boolean chinese,
                                  String deibuSelf, String smallSelf, String speciesSelf) {
        if (deibu) return deibuSelf;
        if (customName != null && !customName.isEmpty()) return customName;
        if (small && chinese) return smallSelf;
        return speciesSelf;
    }

    /** Substitutes hardcoded Reimu self-references in existing lines while fat; unchanged otherwise. */
    public static String replaceDeibuSelf(String text, boolean deibu, String lang, String deibuSelf) {
        if (!deibu) return text;
        if (lang.startsWith("zh")) return text.replace("灵梦", deibuSelf);
        if (lang.startsWith("ja")) return text.replace("れいむ", deibuSelf);
        return text.replace("Reimu", deibuSelf);
    }

    /** Server-side Chinese text matching {@code SpeechBubble.layout}: substitutes {@code {mister}}, {@code {self}}, deibu self-name and baby slurring. */
    public static String shown(String key, String species, boolean small, boolean baby, String customName, boolean deibu) {
        String raw = ZhCn.TEXT.getOrDefault(key, key);
        String text = raw;
        if (baby) text = text.replace("先生", "先森");
        if (raw.contains("{mister}")) text = text.replace("{mister}", baby ? "先森" : "先生");
        String deibuSelf = ZhCn.TEXT.getOrDefault("dialogue.self.mcyukkuri.reimu_deibu", "灵胖");
        if (raw.contains("{self}")) {
            String self = selfName(deibu, customName, small, true, deibuSelf,
                    ZhCn.TEXT.getOrDefault("dialogue.self.mcyukkuri.small", "窝"),
                    ZhCn.TEXT.getOrDefault("dialogue.self.mcyukkuri." + species, species));
            text = text.replace("{self}", self);
        }
        text = replaceDeibuSelf(text, deibu, "zh", deibuSelf);
        return text.replace('\r', ' ').replace('\n', ' ');
    }

    private static final class ZhCn {
        static final Map<String, String> TEXT = load();

        private static Map<String, String> load() {
            Map<String, String> map = new HashMap<>();
            try (var stream = NativeDialogue.class.getResourceAsStream("/assets/mcyukkuri/lang/zh_cn.json")) {
                if (stream == null) return Map.of();
                var root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
                for (var entry : root.entrySet()) {
                    if (entry.getKey().startsWith("dialogue.") && entry.getValue().isJsonPrimitive()) {
                        map.put(entry.getKey(), entry.getValue().getAsString());
                    }
                }
            } catch (Exception e) {
                throw new ExceptionInInitializerError(e);
            }
            return Collections.unmodifiableMap(map);
        }
    }

    private NativeDialogue() {}
}
