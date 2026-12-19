package dev.island.events;

/**
 * Turns battery broadcasts into at most one banner per crossing, so a level that hovers around a
 * threshold, or the many updates Android sends while charging, never floods the island. Pure Java.
 */
final class BatteryWatch {
    static final int NONE = 0;
    static final int CRITICAL = 1;
    static final int FULL = 2;

    /** At or below this level, unplugged, the battery is critical. */
    static final int CRITICAL_LEVEL = 5;
    /** The critical banner may show again only after the level climbs past this. */
    static final int CRITICAL_RESET = 8;
    /** The low banner may show again only after the level climbs past this. */
    static final int LOW_RESET = 20;

    static final class Reading {
        final int level;
        final boolean full;
        final boolean plugged;
        final boolean wireless;

        Reading(int level, boolean full, boolean plugged, boolean wireless) {
            this.level = level;
            this.full = full;
            this.plugged = plugged;
            this.wireless = wireless;
        }
    }

    private int level = -1;
    private boolean plugged;
    private boolean criticalShown;
    private boolean fullShown;
    private boolean lowShown;

    /** Learns the current state without reporting anything, such as from a sticky broadcast. */
    void prime(Reading reading) {
        level = reading.level;
        plugged = reading.plugged;
        criticalShown = !plugged && level >= 0 && level <= CRITICAL_LEVEL;
        fullShown = plugged && reading.full;
        lowShown = false;
    }

    /** Returns the banner this reading earns, if any. */
    int update(Reading reading) {
        level = reading.level;
        plugged = reading.plugged;
        if (plugged || level > CRITICAL_RESET) criticalShown = false;
        if (plugged || level >= LOW_RESET) lowShown = false;
        if (!plugged) fullShown = false;
        if (!plugged && level >= 0 && level <= CRITICAL_LEVEL && !criticalShown) {
            criticalShown = true;
            lowShown = true;
            return CRITICAL;
        }
        if (plugged && reading.full && !fullShown) {
            fullShown = true;
            return FULL;
        }
        return NONE;
    }

    /** Android's own low battery broadcast. Returns true the first time per crossing. */
    boolean low() {
        if (plugged || lowShown) return false;
        lowShown = true;
        return true;
    }

    void unplugged() {
        plugged = false;
        fullShown = false;
    }

    int level() {
        return level;
    }
}
