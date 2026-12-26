package site.referralmarket.fieldplay;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Readings taken once a second, kept as one middle value a minute. */
final class Tally {
    static final String STILL = "still", MOVED = "moved", WALKING = "walking", RIDING = Motion.RIDING;
    private static final long MINUTE = 60_000;

    private final List<float[]> samples = new ArrayList<>();
    private final Map<String, Integer> did = new LinkedHashMap<>();
    private long began;

    static String header(List<String> names) {
        StringBuilder b = new StringBuilder("time\tactivity");
        for (String name : names) b.append('\t').append(name.replace('\t', ' ').replace('\n', ' '));
        return b.toString();
    }

    /** NaN where there is no reading. Gives back the last minute's line once a minute has passed, else null. */
    String add(long now, float[] values, String activity) {
        String line = !samples.isEmpty() && now - began >= MINUTE ? end() : null;
        if (samples.isEmpty()) began = now;
        samples.add(values.clone());
        did.put(activity, did.containsKey(activity) ? did.get(activity) + 1 : 1);
        return line;
    }

    /** The line for what has been gathered so far, or null if nothing has. */
    String end() {
        if (samples.isEmpty()) return null;
        String most = "";
        for (Map.Entry<String, Integer> e : did.entrySet()) if (most.isEmpty() || e.getValue() > did.get(most)) most = e.getKey();
        StringBuilder b = new StringBuilder().append(began).append('\t').append(most);
        float[] column = new float[samples.size()];
        for (int i = 0; i < samples.get(0).length; i++) {
            int n = 0;
            for (float[] sample : samples) if (i < sample.length && !Float.isNaN(sample[i])) column[n++] = sample[i];
            b.append('\t');
            if (n == 0) continue;
            Arrays.sort(column, 0, n);
            float middle = n % 2 == 1 ? column[n / 2] : (column[n / 2 - 1] + column[n / 2]) / 2;
            b.append(String.format(Locale.US, "%.3f", middle));
        }
        samples.clear();
        did.clear();
        return b.toString();
    }
}
