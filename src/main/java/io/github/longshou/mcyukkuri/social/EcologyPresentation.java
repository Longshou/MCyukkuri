package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.life.NeedWarnings;
import io.github.longshou.mcyukkuri.life.YukkuriLife;
import io.github.longshou.mcyukkuri.motor.action.Breathe;
import io.github.longshou.mcyukkuri.settlement.BanditLook;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.entity.presentation.Moments;
import io.github.longshou.mcyukkuri.entity.presentation.PresentationArbiter;
import io.github.longshou.mcyukkuri.entity.presentation.PresentationFit;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;

/** Physical conditions keep priority; authored clips and faces live in the moment table. */
public final class EcologyPresentation {
    public static String moment(String behavior) {
        return Moments.select("behaviors", behavior, "fallback_idle");
    }
    public static int duration(String behavior) { return Moments.ticks(moment(behavior)); }
    public static YukkuriAction action(String behavior) {
        return YukkuriAction.byId(Moments.clip(moment(behavior))).orElseThrow();
    }
    public static YukkuriAction group(String activity) {
        return YukkuriAction.byId(Moments.clip(Moments.select("groups", activity, "fallback_group"))).orElseThrow();
    }
    public static YukkuriAction reaction(String event) {
        if (event.equals("puff")) return YukkuriAction.PUFF;
        return YukkuriAction.byId(Moments.clip(Moments.select("reactions", event, "fallback_idle"))).orElseThrow();
    }
    private static String condition(String key) {
        return Moments.face(Moments.select("conditions", key, ""), 0, "");
    }

    /** The look of a free adult band member: its fierce role look on the march or facing a target, its calm look safe at rest. */
    public static String bandRestFace(YukkuriEntity e) {
        String rest = BanditLook.restCondition(e);
        return rest == null ? "" : condition(rest);
    }

    /** The look a band member hurries through the first drops with: the smug sneer of the leader, else the braced glare. */
    public static String bandHurryFace(YukkuriEntity e) {
        return condition("band_smug".equals(BanditLook.restCondition(e)) ? "band_smug" : "band_thinking");
    }

    public static YukkuriAction catchBreath(YukkuriEntity e) {
        return e.getVariant() == YukkuriVariant.PATCHOULI ? YukkuriAction.COUGH_MUKYU : YukkuriAction.WATER_GASP;
    }

    public static void tell(YukkuriEntity entity, NeedWarnings needs) {
        var need = needs.leading();
        double intensity = NeedWarnings.insistence(entity.life().personality().temperament());
        String face = switch (need) {
            case URINE, STOOL -> throw new IllegalStateException();
            case THIRST -> "licking";
            case SLEEP -> "yawn";
            case HUNGER -> {
                String rest = BanditLook.restCondition(entity);
                yield rest != null ? condition(rest) : hungerFace(entity);
            }
            case COLD -> "cold";
            case OVERHEATING -> Breathe.face(entity);
            case BREEDING -> throw new IllegalStateException();
        };
        YukkuriAction action = switch (need) {
            case URINE, STOOL -> throw new IllegalStateException("The toilet urge is shown by the toilet trip itself");
            case THIRST -> YukkuriAction.IDLE;
            case SLEEP -> YukkuriAction.DOZE_OFF;
            case HUNGER -> PresentationFit.fits(face, YukkuriAction.DROOP.id()) ? YukkuriAction.DROOP : YukkuriAction.IDLE;
            case COLD -> YukkuriAction.COLD_SHIVER;
            case OVERHEATING -> YukkuriAction.WATER_GASP;
            case BREEDING -> throw new IllegalStateException("Heat has its own courtship presentation");
        };
        int duration = 12 + (int) Math.round(18 * intensity);
        entity.showNeedTell(action, face, duration);
        if (need == NeedWarnings.Need.HUNGER && entity.family().adult() && intensity >= Temperament.LOW35)
            entity.speakCue("hungry");
        GameplayLog.limited(entity, "needs", "tell_" + need, 600,
                "tell need={} mask={} face={} ticks={}", need, needs.mask(), face, duration);
    }

    public static HungerFace.State hungerState(YukkuriEntity e) {
        var life = e.life();
        boolean perceived = e.forage().perceivedFood() || life.perceivedFood() || e.temptingFood();
        return new HungerFace.State(life.nutrition(), life.energy(), e.mind().unease(),
                perceived, e.forage().searchTicks(), e.forage().fruitlessSearch(), life.personality().temperament());
    }

    /** The band look a body on a den raid wears instead of any hunger face (it is raiding the larder, not begging for it). */
    private static String raidFace(YukkuriEntity e) {
        return e.life().raidDen() == null ? "" : bandRestFace(e);
    }

    /** Single hunger/food-search face resolver shared by search, idle-hungry and the HUNGER need tell. */
    public static String hungerFace(YukkuriEntity e) {
        String raid = raidFace(e);
        return raid.isEmpty() ? HungerFace.resolve(hungerState(e)) : raid;
    }

    /**
     * Activity-rank face for active food search ({@code forage_seek}, {@code seek_food}): shows staged searching faces and
     * perceived-food {@code open_drool} over {@code nervous}/{@code frail_walk} clip spans and premature nutrition weakness,
     * while keeping weak/dejected/drained baselines and yielding to a running need tell.
     */
    public static String hungerActivityFace(YukkuriEntity e) {
        String behavior = e.getBehaviorId();
        boolean beg = Behaviors.FORAGE_BEG.equals(behavior) || Behaviors.FORAGE_BEG_TIMID.equals(behavior)
                || Behaviors.FORAGE_BEG_WEARY.equals(behavior) || Behaviors.FORAGE_BEG_GIVEUP.equals(behavior);
        if (!beg && !Behaviors.FORAGE_SEEK.equals(behavior) && !Behaviors.SEEK_FOOD.equals(behavior)) return "";
        // A raider on a den raid wears its band's fierce look while it charges and grabs, never the hungry drool of a beggar;
        // this rides over the need tell and every other hunger-face fallback so no layer can repaint it.
        String raid = raidFace(e);
        if (!raid.isEmpty()) return raid;
        if (e.life().isSleeping() || e.life().mealTicks() > 0 || e.isInWaterOrBubble()
                || e.isPanicking() || e.hurtTime > 0 || e.reactingTo("need_tell")
                || e.level().getGameTime() < e.speechEnd() && e.species().recentlyAte(100)
                || e.life().constipated() && e.life().bowel() >= 70) return "";
        if (e.body().weak() || e.settlement().society().dejected() || e.aftermathDrain() > 0) return "";
        if (beg) {
            String id = moment(behavior);
            long start = id.equals(e.getMomentId()) ? e.getAnimationStartTick() : e.getBehaviorStartTick();
            return Moments.face(id, Math.max(0, e.level().getGameTime() - start) / 20f, HungerFace.worst());
        }
        var state = hungerState(e);
        String face = Behaviors.FORAGE_SEEK.equals(behavior)
                ? e.forage().heldFace(state, e.level().getGameTime())
                : hungerFace(e);
        // Yield when the resolved face already matches the arbiter's baseline(feeds=false), so starvation/fatigue leaves no FaceRules low.
        if (e.life().weakness() >= YukkuriLife.WEAKNESS_WARNING) {
            String baseline = StateOverrides.face(PresentationArbiter.weaknessBaseline(e));
            if (face.equals(baseline)) return "";
        }
        return face;
    }

    public static String expression(YukkuriEntity e, String fallback) {
        if (!e.isPassenger() && e.isInWaterOrBubble()) return condition("immersed");
        if (e.life().isSleeping() || e.family().awaitingLanding()) return condition("sleeping");
        if (e.isPanicking() || e.hurtTime > 0) return condition("startled");
        if ((e.woundComfort().receiving() || e.woundComfort().soothed()) && e.body().condition().hasSkinOrBurnDamage())
            return condition(e.woundComfort().inContact() ? "soothed" : "discomfort");
        if (e.body().condition().needsPainExpression() || e.life().spicyTicks() > 0) return condition("hurt");
        if (e.life().constipated() && e.life().bowel() >= 70) return condition("discomfort");
        String id = moment(e.getBehaviorId());
        var row = Moments.row(id);
        long start = id.equals(e.getMomentId()) ? e.getAnimationStartTick() : e.getBehaviorStartTick();
        String expression = Moments.face(id, (e.level().getGameTime()-start)/20f, "");
        if (row.has("face_condition")) {
            boolean active = switch (row.get("face_condition").getAsString()) {
                case "moving" -> e.getDeltaMovement().horizontalDistanceSqr() > .0001;
                case "urgent_toilet" -> e.life().toiletPressure() >= 90;
                default -> throw new IllegalArgumentException("Unknown face condition");
            };
            if (active) expression = row.get("condition_face").getAsString();
        }
        if (expression.isEmpty()) expression = e.contactPose().equals("RUB") ? condition("rub")
                : e.getBehaviorId().equals(Behaviors.FORAGE_SEEK) || e.getBehaviorId().equals(Behaviors.SEEK_FOOD)
                || e.life().nutrition() < 30 ? hungerFace(e)
                : e.life().energy() < 25 ? condition("tired")
                // A roaming band's members, calm and with nothing else on their faces, wear their own rough look instead of the plain one.
                : fallback.equals("neutral") && BanditLook.restCondition(e) != null ? condition(BanditLook.restCondition(e))
                : fallback.equals("neutral") && !e.fighting() && !e.predator().pressingHunt() && !e.life().grippingFood()
                && !e.component(YukkuriComponents.MOUTH).isStashedFull() ? calmFace(e) : fallback;
        // A band member hurrying to cover from the first drops is braced, not plain/working; real fright and hurt come through other layers.
        if (expression.equals("pursed") && e.getBehaviorId().equals(Behaviors.RAIN_RUN) && BanditLook.restCondition(e) != null) expression = bandHurryFace(e);
        return e.profile().dangerToYukkuri() ? Moments.predatorFace(expression) : e.mind().feeling().personal(e.getBehaviorId(), expression);
    }

    private static String calmFace(YukkuriEntity e) {
        var age = e.family().elder() ? CalmFace.Age.ELDER
                : e.isBaby() ? CalmFace.Age.BABY
                : !e.family().adult() ? CalmFace.Age.JUVENILE : CalmFace.Age.ADULT;
        var mood = e.mind().mood();
        return CalmFace.choose(new CalmFace.Inputs(
                e.profile().dangerToYukkuri(),
                e.getVariant().dialogueSpecies(),
                age,
                e.life().personality().temperament(),
                e.dailyLife().affectionNeed(),
                mood.comfort(),
                e.mind().unease(),
                mood.low() != null,
                !e.life().hasAccessory() && !e.life().accessoryCustodied(),
                PresentationFit.work(PresentationFit.RULES, e.getAnimationId()),
                e.mind().fadingFace() != null || e.family().missingFace() != null,
                PresentationArbiter.inDanger(e),
                e.life().temperature().cold(),
                e.getHealth() < e.getMaxHealth() || e.body().condition().hasSkinOrBurnDamage(),
                e.level().getGameTime(),
                e.getUUID().hashCode()));
    }
    private EcologyPresentation() {}
}
