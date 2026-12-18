# Shizuku starts the unlock reader by name in its own process.
-keep class dev.island.advanced.UnlockReader {
    public <init>(...);
}
