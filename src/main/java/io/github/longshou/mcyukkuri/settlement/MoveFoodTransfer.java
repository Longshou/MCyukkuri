package io.github.longshou.mcyukkuri.settlement;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Pure take-and-restore transfer helper so a refused meal never loses a carried portion (zero Minecraft imports). */
final class MoveFoodTransfer {
    static <T> boolean transfer(BooleanSupplier canStart, Supplier<T> take, Predicate<T> isEmpty,
                                Predicate<T> handTo, Consumer<T> restore) {
        if (!canStart.getAsBoolean()) return false;
        T portion = take.get();
        if (isEmpty.test(portion)) return false;
        if (handTo.test(portion)) return true;
        restore.accept(portion);
        return false;
    }

    private MoveFoodTransfer() {}
}
