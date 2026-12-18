package dev.island;

/** How the Standard build names and finds the Advanced build's drawing service. */
final class EditionNames {
    private EditionNames() {}

    /** The Advanced build's drawing service, as Android lists it when it is on. */
    static String siblingService(String packageName) {
        return packageName + ".advanced/dev.island.IslandService";
    }

    /** True when Android's colon-separated list of enabled services names this component. */
    static boolean listed(String enabled, String component) {
        if (enabled == null || enabled.isEmpty()) return false;
        for (String entry : enabled.split(":")) {
            if (entry.trim().equalsIgnoreCase(component)) return true;
        }
        return false;
    }
}
