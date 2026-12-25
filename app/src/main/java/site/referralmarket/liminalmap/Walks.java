package site.referralmarket.liminalmap;

/**
 * What the rest of the app can know about a walk, and add to it. A walk and the watching for changes
 * are one thing: the same senses, both at once.
 */
public final class Walks {
    public interface Home {
        /** Gives back the name of the record it is keeping of this walk, or null. */
        String walkBegan();
        void walkEnded();
        void mapLeft();
    }

    public static Home home;

    /** Sent to the map to end the walk that is going. */
    public static final String STOP = "site.referralmarket.liminalmap.STOP";

    private Walks() { }

    private static Session walk() {
        Session s = Session.current;
        return s != null && s.walking ? s : null;
    }

    public static boolean walking() { return walk() != null; }

    /** Walking, or turning around: what the phone reads differs because it moved. */
    public static boolean moving() {
        Session s = walk();
        return s != null && s.moving();
    }

    /** Stepping or swinging round, told apart from the phone's own buzzing. */
    public static boolean stirring() {
        Session s = walk();
        return s != null && s.stirring();
    }

    /** The phone's own outputs are on, or off again. */
    public static void quiet(boolean on) {
        Session s = walk();
        if (s != null) s.quiet(on);
    }

    /** The walk is using the camera, and so the light beside it is taken. */
    public static boolean camera() {
        Session s = walk();
        return s != null && s.camera();
    }

    /** Something changed, or was marked: it goes on the map where the phone is now. */
    public static void change(long moment, String text) {
        Session s = walk();
        if (s != null) s.change(moment, text);
    }

    /** The other readings, as name=value pairs with a tab between, to go in the map. */
    public static void readings(String pairs) {
        Session s = walk();
        if (s != null) s.readings(pairs);
    }

    /** An older kind of Bluetooth device, which only the other half's search turns up. */
    public static void bluetooth(String address, int strength, String name) {
        Session s = walk();
        if (s != null) s.classic(address, strength, name);
    }
}
