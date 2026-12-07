package slotsync;

/**
 * Plain model classes using plain arrays + integer counters (no Java Collections).
 * An ID generator replaces UUID (which lives in java.util).
 */
public final class IdGenerator {

    private static long counter = System.currentTimeMillis() % 1_000_000_000L;

    public static synchronized String nextId(String prefix) {
        counter++;
        return prefix + "-" + Long.toString(counter, 36) + "-" + Long.toString(System.nanoTime() % 1_000_000L, 36);
    }

    private IdGenerator() {}
}
