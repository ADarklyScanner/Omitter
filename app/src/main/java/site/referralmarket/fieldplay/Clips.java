package site.referralmarket.fieldplay;

import android.content.Context;
import android.media.MediaPlayer;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** A few seconds of sound around a noise, kept on the phone. Off unless switched on. */
final class Clips {
    static final float SECONDS_BEFORE = 1.5f, SECONDS_AFTER = 2.4f; // what a clip holds around its moment
    private static final int RATE = 44100, BEFORE = 16, AFTER = 26, KEEP = 40; // chunks of about 93 ms

    private final File folder;
    private final ArrayDeque<short[]> recent = new ArrayDeque<>();
    private final List<Taking> taking = new ArrayList<>(); // sounds close together each get their own
    private MediaPlayer player;
    volatile boolean on;

    private static final class Taking {
        final File target;
        final ByteArrayOutputStream sound = new ByteArrayOutputStream();
        int left = AFTER;
        Taking(File target) { this.target = target; }
    }

    Clips(Context context) {
        folder = new File(context.getFilesDir(), "clips");
        folder.mkdirs();
    }

    /** Called from the microphone thread. */
    synchronized void add(short[] chunk, int n) {
        if (!on) { recent.clear(); taking.clear(); return; }
        short[] copy = Arrays.copyOf(chunk, n);
        for (Taking t : taking) {
            write(t.sound, copy);
            if (--t.left <= 0) save(t.target, t.sound.toByteArray());
        }
        taking.removeIf(t -> t.left <= 0);
        recent.add(copy);
        if (recent.size() > BEFORE) recent.remove();
    }

    /** Where the sound of a moment is, if it was kept. */
    File of(long moment) {
        return new File(folder, new SimpleDateFormat("MM-dd HH.mm.ss", Locale.US).format(new Date(moment)) + ".wav");
    }

    synchronized void trigger(long moment) {
        File target = of(moment);
        if (!on || target.exists()) return;
        for (Taking t : taking) if (t.target.equals(target)) return;
        Taking next = new Taking(target);
        for (short[] chunk : recent) write(next.sound, chunk);
        taking.add(next);
    }

    private static void write(ByteArrayOutputStream out, short[] samples) {
        for (short s : samples) { out.write(s & 255); out.write((s >> 8) & 255); }
    }

    private void save(File target, byte[] data) {
        ByteBuffer head = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        head.put("RIFF".getBytes()).putInt(36 + data.length).put("WAVEfmt ".getBytes()).putInt(16)
                .putShort((short) 1).putShort((short) 1).putInt(RATE).putInt(RATE * 2)
                .putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(data.length);
        try (FileOutputStream out = new FileOutputStream(target)) {
            out.write(head.array());
            out.write(data);
        } catch (IOException ignored) { }
        File[] all = list();
        for (int i = KEEP; i < all.length; i++) all[i].delete();
    }

    /** Newest first. */
    File[] list() {
        File[] all = folder.listFiles();
        if (all == null) return new File[0];
        Arrays.sort(all, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return all;
    }

    void play(File file) {
        if (player != null) { player.release(); player = null; }
        try {
            player = new MediaPlayer();
            player.setDataSource(file.getPath());
            player.prepare();
            player.start();
        } catch (IOException | IllegalStateException ignored) { }
    }

    void clear() { for (File f : list()) f.delete(); }
}
