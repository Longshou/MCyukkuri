package io.github.longshou.mcyukkuri.interaction;

import io.github.longshou.mcyukkuri.social.Temperament;

/**
 * What a body says and shows when it does not take the food a person holds out. A real hindrance answers for itself: a stuffed mouth, a
 * thing that smells wrong, a sorrow that lets nothing down, something else to do. One that simply is not hungry answers by how it stands
 * to that person and by its own character, the strongest of its leanings first.
 */
public enum FoodAnswer {
    /** Any line of a stuffed mouth comes out as a mumble. */
    MUFFLED("food_later"),
    SMELLS_BAD("food_smells_bad"),
    LISTLESS(""),
    LATER("food_later"),
    SUSPICIOUS("food_suspicious"),
    PROUD("food_proud"),
    GREEDY("food_greedy_full"),
    FOR_CHILD("food_for_child"),
    SPOILT("food_spoilt"),
    FULL("food_full");

    private final String line;

    FoodAnswer(String line) { this.line = line; }

    /** What it says, "" for nothing. */
    public String line() { return line; }

    /** The moment of the offer: {@code hungry} has the appetite but cannot eat now; {@code stranger} is neither its owner nor a friend. */
    public record Offer(boolean mouthFull, boolean bad, boolean listless, boolean hungry, boolean own, boolean stranger, double wariness,
                        boolean hungryYoung, boolean sweet, int pickiness) {}

    public static FoodAnswer of(Offer at, Temperament by) {
        if (at.mouthFull) return MUFFLED;
        if (at.bad) return SMELLS_BAD;
        if (at.listless) return LISTLESS;
        if (at.hungry) return LATER;
        var best = FULL;
        double most = .5;
        for (var answer : new FoodAnswer[] {FOR_CHILD, SUSPICIOUS, PROUD, GREEDY, SPOILT}) {
            double lean = answer.lean(at, by);
            if (lean > most) { most = lean; best = answer; }
        }
        return best;
    }

    private double lean(Offer at, Temperament by) {
        return switch (this) {
            case FOR_CHILD -> at.hungryYoung ? .45 + .5 * by.caring() : 0;
            case SUSPICIOUS -> (at.stranger ? .2 : -.1) + .6 * at.wariness + (at.stranger ? .35 * by.timid() : 0);
            case PROUD -> at.stranger ? .1 + .6 * by.cocky() + .25 * (1 - by.timid()) : 0;
            case GREEDY -> .15 + .55 * by.selfish();
            case SPOILT -> at.own && !at.sweet ? .9 * at.pickiness / 100 : 0;
            default -> 0;
        };
    }
}
