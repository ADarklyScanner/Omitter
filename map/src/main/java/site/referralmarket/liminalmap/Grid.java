package site.referralmarket.liminalmap;

import java.util.Arrays;

/** Numbers kept for small cubes of space, only where there is something to keep. */
final class Grid {
    private final double size;
    private int[] keys = new int[1 << 14];
    private float[] values = new float[1 << 14];
    private int used;

    Grid(double size) { this.size = size; Arrays.fill(keys, -1); }

    /** -1 when it is too far out to keep. */
    int key(double x, double y, double z) {
        int i = (int) Math.floor(x / size) + 512, j = (int) Math.floor(y / size) + 512, k = (int) Math.floor(z / size) + 512;
        return (i | j | k) < 0 || i > 1023 || j > 1023 || k > 1023 ? -1 : i << 20 | j << 10 | k;
    }

    private int slot(int key) {
        int h = key * 0x9E3779B1;
        int s = (h ^ h >>> 15) & keys.length - 1;
        while (keys[s] != -1 && keys[s] != key) s = s + 1 & keys.length - 1;
        return s;
    }

    float get(int key) {
        if (key == -1) return 0;
        int s = slot(key);
        return keys[s] == key ? values[s] : 0;
    }

    void add(int key, float v) {
        if (key == -1) return;
        int s = slot(key);
        if (keys[s] == -1) {
            keys[s] = key;
            if (++used * 2 > keys.length) { grow(); s = slot(key); }
        }
        values[s] += v;
    }

    private void grow() {
        int[] oldKeys = keys;
        float[] oldValues = values;
        keys = new int[oldKeys.length * 2];
        values = new float[keys.length];
        Arrays.fill(keys, -1);
        for (int i = 0; i < oldKeys.length; i++) {
            if (oldKeys[i] == -1) continue;
            int s = slot(oldKeys[i]);
            keys[s] = oldKeys[i];
            values[s] = oldValues[i];
        }
    }

    interface Each { void at(double x, double y, double z, float value, int key); }

    void each(Each e) {
        for (int i = 0; i < keys.length; i++) {
            if (keys[i] == -1) continue;
            int k = keys[i];
            e.at(((k >> 20) - 512 + 0.5) * size, ((k >> 10 & 1023) - 512 + 0.5) * size, ((k & 1023) - 512 + 0.5) * size, values[i], k);
        }
    }
}
