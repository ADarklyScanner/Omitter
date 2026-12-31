package site.referralmarket.fieldplay;

/** Signs that something marked as known may have been marked wrongly. No Android in it, so every build checks it. */
final class Doubt {
    private static final int MOVED = 2; // this many places more than when it was marked

    private Doubt() { }

    /**
     * placesThen: how many places it had been at when it was marked along with a whole list, or -1 if it was picked by itself.
     * twins: another with its name is here right now, and only the name says either is the one marked.
     * Null when nothing looks wrong.
     */
    static String about(int placesThen, int placesNow, boolean twins) {
        if (twins) return "Two with this name are here at once. One may not be the one you marked";
        if (placesThen >= 0 && placesNow - placesThen >= MOVED) {
            return "Marked along with a whole list, and it has since turned up in " + (placesNow - placesThen) + " more places";
        }
        return null;
    }
}
