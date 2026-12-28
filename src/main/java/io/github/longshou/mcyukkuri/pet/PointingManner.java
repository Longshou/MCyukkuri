package io.github.longshou.mcyukkuri.pet;

/**
 * How a pet reads a pointing hand, weighed from its own numbers: what it makes of a hand it was never taught to read, where its eyes go
 * while the finger moves, and how long it takes over each. Every value is an interval moved by character, none a case. Pure: no entity
 * types, so tests run without Minecraft.
 */
public final class PointingManner {
    /** What a pet does with a hand it cannot read. */
    public enum Puzzle {
        /** Takes the finger for something held out to it: comes up and sniffs at it. */
        SNIFF,
        /** Looks from the hand to its owner's face with its head on one side. */
        ASK,
        /** Follows the arm half way: turns to where it could be meant, a step that way, and looks back whether that was it. */
        GUESS
    }

    /** Where the eyes rest while the finger is not settled. */
    public enum Glance { HAND, FACE, ALONG }

    /** The character that answers: 0..100 traits, dread 0..1, the grade of reading hands 0..3. */
    public record Reader(int intelligence, int boldness, int selfControl, double dread, boolean young, int grade) {
        double wit() { return Math.clamp(intelligence / 100.0, 0, 1); }
        double nerve() { return Math.clamp(boldness / 100.0, 0, 1); }
        double calm() { return Math.clamp(selfControl / 100.0, 0, 1); }
        double fear() { return Math.clamp(dread, 0, 1); }
    }

    private PointingManner() {}

    /** The pull of coming up to sniff: the simple and the small ones, held back by dread and by a timid nature. */
    static double sniff(Reader r) {
        return Math.max(.02, (1.15 * (1 - r.wit()) + (r.young ? .45 : 0)) * (.45 + .55 * r.nerve()) * (1 - .85 * r.fear()));
    }

    /** The pull of asking the owner's face: everybody's way, the stronger the more it minds its owner's temper. */
    static double ask(Reader r) { return .42 + .35 * r.fear() + .15 * (1 - r.nerve()); }

    /** The pull of a half guess: grows steeply with wit; a small one seldom has the idea. */
    static double guess(Reader r) { return Math.max(.02, 1.25 * r.wit() * r.wit() * (r.young ? .35 : 1) * (1 - .5 * r.fear())); }

    /** What it does this time ({@code roll} 0..1): the pulls against each other, so the same pet mostly answers in its own way, not always. */
    public static Puzzle puzzle(Reader r, double roll) {
        // Squared: a clear leaning wins nearly always, a close one stays open.
        double sniff = sniff(r) * sniff(r), ask = ask(r) * ask(r), guess = guess(r) * guess(r);
        double at = Math.clamp(roll, 0, 1) * (sniff + ask + guess);
        return at < sniff ? Puzzle.SNIFF : at < sniff + ask ? Puzzle.ASK : Puzzle.GUESS;
    }

    /** Where it looks next once a glance is over: the hand between any two others; a reader of hands looks along the arm more than at the face. */
    public static Glance next(Glance last, Reader r, double roll) {
        if (last != Glance.HAND) return Glance.HAND;
        double along = .12 + .2 * r.grade + .25 * r.wit();
        return roll < along / (along + .45 + .3 * r.fear()) ? Glance.ALONG : Glance.FACE;
    }

    /** Ticks one glance rests: long on the hand (a steady pet longer, a small one shorter), a second or so elsewhere. */
    public static int glanceTicks(Glance glance, Reader r, double roll) {
        double span = glance == Glance.HAND ? 34 + 30 * r.calm() : 20 + 8 * r.wit();
        return (int) Math.round(span * (r.young ? .75 : 1) * (.85 + .3 * Math.clamp(roll, 0, 1)));
    }

    /** Ticks from the settled finger to the moment it has understood and sets off (about 0.7 s for a beginner, a third of a second for a master, longer in dread). */
    public static int readTicks(Reader r) { return (int) Math.round(14 - 2.4 * r.grade + 9 * r.fear() + (r.young ? 2 : 0)); }

    /** Ticks it looks at the place before its feet follow. */
    public static int turnTicks(Reader r) { return (int) Math.round(11 - 2 * r.grade); }

    /** How far a finger may run round it (radians, fading) before its head swims: two circles or so for a small excitable one, three for a steady one. */
    public static double dizzyAt(Reader r) { return (11 + 6 * r.calm()) * (r.young ? .8 : 1); }

    /** Ticks a hidden hand is waited for before the pet comes round to look for it (1.5 s for a restless one, 3 s for a patient one). */
    public static int seekAfter(Reader r) { return (int) Math.round(30 + 30 * r.calm()); }
}
