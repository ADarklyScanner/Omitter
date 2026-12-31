package site.referralmarket.fieldplay;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Which devices keep you company. One place is told from another by the Wi-Fi in reach, and a device heard
 * close by in several of them, or both at a place and on the road, is one that goes where you go.
 * No Android in it, so every build checks it.
 */
final class Company {
    private static final int ENOUGH = 4; // networks before a place can be told apart
    private static final int PLACE_SIZE = 40, PLACES = 60, DEVICES = 3000;

    private static final class Seen {
        final Set<Integer> places = new TreeSet<>();
        boolean rode;
    }

    private final List<Set<String>> places = new ArrayList<>();
    private final Map<String, Seen> devices = new LinkedHashMap<>();

    /** The number of the place where these networks are in reach, a new one if none fits; -1 if too few to say. */
    int place(Set<String> networks) {
        if (networks.size() < ENOUGH) return -1;
        int best = -1;
        double most = 0;
        for (int i = 0; i < places.size(); i++) {
            int both = 0;
            for (String n : places.get(i)) if (networks.contains(n)) both++;
            double share = both / (double) Math.min(places.get(i).size(), networks.size());
            if (share > most) { most = share; best = i; }
        }
        if (most >= 0.25) {
            Set<String> known = places.get(best);
            for (String n : networks) if (known.size() < PLACE_SIZE) known.add(n);
            return best;
        }
        if (places.size() >= PLACES) return -1;
        places.add(new TreeSet<>(networks));
        return places.size() - 1;
    }

    /** A device heard close by: at a numbered place, or on the road. */
    void heard(String device, int place, boolean riding) {
        if (place < 0 && !riding) return;
        Seen s = devices.get(device);
        if (s == null) {
            if (devices.size() >= DEVICES) devices.values().removeIf(old -> old.places.size() < 2 && !old.rode);
            if (devices.size() >= DEVICES) return;
            devices.put(device, s = new Seen());
        }
        if (riding) s.rode = true;
        else s.places.add(place);
    }

    int places(String device) {
        Seen s = devices.get(device);
        return s == null ? 0 : s.places.size();
    }

    boolean goesWithYou(String device) {
        Seen s = devices.get(device);
        return s != null && (s.places.size() >= 3 || s.rode && s.places.size() >= 1);
    }

    void clear() {
        places.clear();
        devices.clear();
    }

    List<String> lines() {
        List<String> out = new ArrayList<>();
        for (Set<String> p : places) out.add("P\t" + String.join(",", p));
        for (Map.Entry<String, Seen> e : devices.entrySet()) {
            StringBuilder at = new StringBuilder();
            for (int p : e.getValue().places) at.append(at.length() == 0 ? "" : ",").append(p);
            out.add("D\t" + e.getKey().replace('\t', ' ').replace('\n', ' ') + "\t" + at + "\t" + (e.getValue().rode ? 1 : 0));
        }
        return out;
    }

    void read(String line) {
        String[] p = line.split("\t", -1);
        if (p.length >= 2 && p[0].equals("P")) {
            Set<String> place = new TreeSet<>();
            for (String n : p[1].split(",")) if (!n.isEmpty()) place.add(n);
            places.add(place);
        } else if (p.length >= 4 && p[0].equals("D")) {
            Seen s = new Seen();
            for (String n : p[2].split(",")) {
                try { if (!n.isEmpty()) s.places.add(Integer.parseInt(n)); } catch (NumberFormatException ignored) { }
            }
            s.rode = p[3].equals("1");
            devices.put(p[1], s);
        }
    }
}
