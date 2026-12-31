package site.referralmarket.fieldplay;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The devices being watched closely: how often each shows up, for how long, and where. It is slow to judge.
 * A place is told by where the phone is, or by the Wi-Fi in reach when the location isn't known.
 * No Android in it, so every build checks it.
 */
final class Tail {
    static final long VISIT_GAP = 15 * 60_000L; // away this long, and hearing it again is another time
    private static final long STEADY = 3 * 60_000L; // samples closer than this are one unbroken stretch
    private static final double SAME_PLACE = 250, FAR = 800; // metres
    private static final long ENOUGH = 45 * 60_000L;
    private static final int ENOUGH_NETWORKS = 4, PLACE_SIZE = 40, PLACES = 200;

    static final class Spot {
        double lat = Double.NaN, lon = Double.NaN;
        final Set<String> networks = new TreeSet<>();
        boolean located() { return !Double.isNaN(lat); }
    }

    static final class Stay {
        int times;
        long ms, last;
    }

    static final class Watched {
        String name = "";
        long since, last, ms, road; // road: time heard while on the move
        int times;
        final Map<Integer, Stay> at = new TreeMap<>();
    }

    final List<Spot> spots = new ArrayList<>();
    final Map<String, Watched> watched = new LinkedHashMap<>();

    void watch(String key, String name, long now) {
        if (watched.containsKey(key)) return;
        Watched w = new Watched();
        w.name = name;
        w.since = now;
        watched.put(key, w);
    }

    /** The number of the place the phone is at, or -1 when there is no telling. */
    int spot(double[] here, Set<String> networks) {
        for (int i = 0; i < spots.size(); i++) {
            Spot s = spots.get(i);
            if (here != null && s.located()) {
                if (metres(s.lat, s.lon, here[0], here[1]) < SAME_PLACE) return remember(i, here, networks);
            } else if (networks.size() >= ENOUGH_NETWORKS && s.networks.size() >= ENOUGH_NETWORKS) {
                int both = 0;
                for (String n : s.networks) if (networks.contains(n)) both++;
                if (both >= 0.25 * Math.min(s.networks.size(), networks.size())) return remember(i, here, networks);
            }
        }
        if (here == null && networks.size() < ENOUGH_NETWORKS || spots.size() >= PLACES) return -1;
        spots.add(new Spot());
        return remember(spots.size() - 1, here, networks);
    }

    private int remember(int i, double[] here, Set<String> networks) {
        Spot s = spots.get(i);
        if (here != null && !s.located()) { s.lat = here[0]; s.lon = here[1]; }
        for (String n : networks) if (s.networks.size() < PLACE_SIZE) s.networks.add(n);
        return i;
    }

    /** A watched device heard now. spot is -1 on the road or somewhere unknown. True if it turned up somewhere new. */
    boolean heard(String key, int spot, boolean riding, long now) {
        Watched w = watched.get(key);
        if (w == null || now <= w.last) return false;
        long gap = now - w.last, add = w.last > 0 && gap <= STEADY ? gap : 0;
        if (w.last == 0 || gap > VISIT_GAP) w.times++;
        w.last = now;
        w.ms += add;
        if (riding) { w.road += add; return false; }
        if (spot < 0) return false;
        Stay stay = w.at.get(spot);
        boolean fresh = stay == null;
        if (fresh) w.at.put(spot, stay = new Stay());
        if (fresh || now - stay.last > VISIT_GAP) stay.times++;
        else if (now - stay.last <= STEADY) stay.ms += now - stay.last;
        stay.last = now;
        return fresh && w.at.size() > 1;
    }

    /** The widest gap between two places it was heard, in metres; -1 when fewer than two have a location. */
    double spread(Watched w) {
        double most = -1;
        for (int a : w.at.keySet()) {
            for (int b : w.at.keySet()) {
                Spot x = spots.get(a), y = spots.get(b);
                if (a < b && x.located() && y.located()) most = Math.max(most, metres(x.lat, x.lon, y.lat, y.lon));
            }
        }
        return most;
    }

    boolean concerning(Watched w) {
        boolean moved = w.at.size() >= 3 || w.at.size() == 2 && w.road >= 10 * 60_000L;
        return moved && w.ms >= ENOUGH && spread(w) >= FAR;
    }

    String verdict(Watched w) {
        if (w.times == 0) return "Not heard since you started watching it";
        if (concerning(w)) return "Turning up in different parts of town. Worth a look";
        if (w.at.size() <= 1) return w.road > 0 ? "Heard on the move, but at one place at most. Not enough to say" : "Only at one place so far. It may simply be there";
        double wide = spread(w);
        if (wide >= 0 && wide < FAR) return "A few places, all close together. Probably local";
        return "Seen in " + w.at.size() + " places. Not enough to say yet";
    }

    static double metres(double lat1, double lon1, double lat2, double lon2) {
        double up = Math.toRadians(lat2 - lat1), along = Math.toRadians(lon2 - lon1) * Math.cos(Math.toRadians((lat1 + lat2) / 2));
        return 6_371_000 * Math.sqrt(up * up + along * along);
    }

    void clear() {
        spots.clear();
        watched.clear();
    }

    private static String tidy(String s) { return s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' '); }

    List<String> lines() {
        List<String> out = new ArrayList<>();
        for (Spot s : spots) out.add("P\t" + s.lat + "\t" + s.lon + "\t" + String.join(",", s.networks));
        for (Map.Entry<String, Watched> e : watched.entrySet()) {
            Watched w = e.getValue();
            StringBuilder at = new StringBuilder();
            for (Map.Entry<Integer, Stay> s : w.at.entrySet()) {
                at.append(at.length() == 0 ? "" : ",").append(s.getKey()).append(':').append(s.getValue().times)
                        .append(':').append(s.getValue().ms).append(':').append(s.getValue().last);
            }
            out.add("W\t" + tidy(e.getKey()) + "\t" + tidy(w.name) + "\t" + w.since + "\t" + w.last + "\t" + w.ms + "\t" + w.road + "\t" + w.times + "\t" + at);
        }
        return out;
    }

    void read(String line) {
        String[] p = line.split("\t", -1);
        try {
            if (p.length >= 4 && p[0].equals("P")) {
                Spot s = new Spot();
                s.lat = Double.parseDouble(p[1]);
                s.lon = Double.parseDouble(p[2]);
                for (String n : p[3].split(",")) if (!n.isEmpty()) s.networks.add(n);
                spots.add(s);
            } else if (p.length >= 9 && p[0].equals("W")) {
                Watched w = new Watched();
                w.name = p[2];
                w.since = Long.parseLong(p[3]);
                w.last = Long.parseLong(p[4]);
                w.ms = Long.parseLong(p[5]);
                w.road = Long.parseLong(p[6]);
                w.times = Integer.parseInt(p[7]);
                for (String one : p[8].split(",")) {
                    String[] v = one.split(":");
                    if (v.length < 4) continue;
                    int spot = Integer.parseInt(v[0]);
                    if (spot < 0 || spot >= spots.size()) continue;
                    Stay s = new Stay();
                    s.times = Integer.parseInt(v[1]);
                    s.ms = Long.parseLong(v[2]);
                    s.last = Long.parseLong(v[3]);
                    w.at.put(spot, s);
                }
                watched.put(p[1], w);
            }
        } catch (NumberFormatException ignored) { }
    }
}
