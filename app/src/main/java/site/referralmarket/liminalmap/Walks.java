package site.referralmarket.liminalmap;

/**
 * What the rest of the app can know about a walk, and add to it. A walk and the watching for changes
 * are one thing: the same senses, both at once.
 */
public final class Walks {
    public interface Home {
        void walkBegan();
        void walkEnded();
    }

    public static Home home;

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
