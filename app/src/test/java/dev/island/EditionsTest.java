package dev.island;

/** Checks how the Standard build recognises the Advanced build's service. Run by scripts/test-core.sh. */
public final class EditionsTest {
    public static void main(String[] args) {
        String sibling = EditionNames.siblingService("dev.island.astra");
        check(sibling.equals("dev.island.astra.advanced/dev.island.IslandService"), "sibling component");
        check(EditionNames.listed("dev.island.astra.advanced/dev.island.IslandService", sibling), "alone");
        check(EditionNames.listed("com.other/.Svc:dev.island.astra.advanced/dev.island.IslandService", sibling), "in a list");
        check(EditionNames.listed("DEV.ISLAND.ASTRA.ADVANCED/dev.island.IslandService", sibling), "case");
        check(!EditionNames.listed("dev.island.astra/dev.island.IslandService", sibling), "Standard itself is not the sibling");
        check(!EditionNames.listed("dev.island.astra.advanced.evil/dev.island.IslandService", sibling), "longer package");
        check(!EditionNames.listed("", sibling) && !EditionNames.listed(null, sibling), "nothing on");
        check(EditionNames.listed("x/y: dev.island.astra.advanced/dev.island.IslandService ", sibling), "spaces");
        System.out.println("Edition coexistence checks passed");
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
