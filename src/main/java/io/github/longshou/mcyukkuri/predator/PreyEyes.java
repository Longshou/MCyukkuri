package io.github.longshou.mcyukkuri.predator;

import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** The Minecraft side of {@link PreySight}: reads the two bodies and the block the prey stands in. */
public final class PreyEyes {
    /** Concealment from which a cell counts as a hiding place worth walking into. */
    private static final double HIDING_COVER = .25;
    /** Block heights of the vegetation that hides a body, in blocks: a double plant's cell is 1.6 tall, a berry bush .9,
     *  a fern .85 and short grass .6. */
    private static final double TALL_COVER = 1.6, BERRY_COVER = .9, FERN_COVER = .85, SHORT_GRASS_COVER = .6;

    private PreyEyes() {}

    /** Whether the hunter makes out the prey now, by the two bodies' own grades and how deep the prey's cover is. */
    public static boolean seen(YukkuriEntity hunter, YukkuriEntity prey) {
        return PreySight.seen(hunter.distanceTo(prey), concealment(prey), margin(prey), moving(prey),
                grade(hunter, Ability.HUNTING), grade(prey, Ability.WILD_SURVIVAL));
    }

    /** How fully the block at the prey's feet hides a body of this height, 0 (open) to 1 (fully hidden). */
    public static double concealment(YukkuriEntity body) {
        return concealment(body.level().getBlockState(body.blockPosition()), body.getBbHeight());
    }

    /** How many times deeper than full cover the block at the prey's feet hides a body of this height (see {@link PreySight#margin}). */
    static double margin(YukkuriEntity body) {
        return PreySight.margin(coverHeight(body.level().getBlockState(body.blockPosition())), body.getBbHeight());
    }

    public static double concealment(BlockState state, double preyHeight) {
        return PreySight.concealment(coverHeight(state), preyHeight);
    }

    /** The height (blocks) of the vegetation in this cell; the tallest cell of a double plant counts as one body high. */
    public static double coverHeight(BlockState state) {
        Block block = state.getBlock();
        if (block == Blocks.TALL_GRASS || block == Blocks.LARGE_FERN) return TALL_COVER;
        if (block == Blocks.SWEET_BERRY_BUSH) return BERRY_COVER;
        if (block == Blocks.FERN) return FERN_COVER;
        if (block == Blocks.SHORT_GRASS) return SHORT_GRASS_COVER;
        return 0;
    }

    /** Whether the body stands in vegetation taller than half its own height (see {@link PreySight#concealment}). */
    static boolean covered(YukkuriEntity body) {
        return concealment(body) > 0;
    }

    /** Whether the body is hidden deeply enough in vegetation to count as under cover. */
    public static boolean inCover(YukkuriEntity body) {
        return concealment(body) >= HIDING_COVER;
    }

    /** Whether this cell holds vegetation tall enough to hide a full-grown body (short grass is not); a body of its own
     *  size uses {@link #hides(BlockState, YukkuriEntity)} instead. */
    public static boolean hides(BlockState state) { return coverHeight(state) > 0 && state.getBlock() != Blocks.SHORT_GRASS; }

    /** Whether this cell hides this body deeply enough to be worth walking into. */
    public static boolean hides(BlockState state, YukkuriEntity body) {
        return concealment(state, body.getBbHeight()) >= HIDING_COVER;
    }

    /** The chance a striking hunter misses this prey because of the cover it stands in. */
    public static double attackAvoidChance(YukkuriEntity hunter, YukkuriEntity prey) {
        return PreySight.coverAvoidChance(concealment(prey), moving(prey),
                grade(hunter, Ability.HUNTING), grade(prey, Ability.WILD_SURVIVAL));
    }

    private static boolean moving(YukkuriEntity body) {
        return body.getDeltaMovement().horizontalDistanceSqr() > PreySight.MOVING_SPEED * PreySight.MOVING_SPEED;
    }

    /** The body's grade of a wild ability: its own record once it has assessed itself ({@link #assess}), otherwise what its traits
     *  give, read without writing to it. */
    private static int grade(YukkuriEntity body, Ability ability) {
        var skills = body.skills();
        return skills.assessed(ability) ? skills.grade(ability) : fromTraits(body, ability);
    }

    private static int fromTraits(YukkuriEntity body, Ability ability) {
        var traits = body.life().personality();
        boolean adult = body.family().adult();
        return PreySight.gradeOf(ability == Ability.HUNTING
                ? PreySight.huntScore(traits.boldness(), traits.intelligence(), adult)
                : PreySight.hidingScore(traits.selfControl(), traits.intelligence(), adult));
    }

    /** A wild body records its own grades from its traits, once, on its own clock (never from another body's look at it). */
    public static void assess(YukkuriEntity body) {
        var skills = body.skills();
        for (var ability : new Ability[] {Ability.HUNTING, Ability.WILD_SURVIVAL})
            if (!skills.assessed(ability)) skills.innate(ability, fromTraits(body, ability), "wild_traits");
    }
}
