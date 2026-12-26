package site.referralmarket.liminalmap;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Two phones hand each other their recordings and maps over one connection. Each says what it has already had from
 * the other, then sends the rest of what is its own. Nothing of the receiver's own is ever written over, and what
 * came from the other phone is never sent back. No Android in it, so every build checks it.
 */
final class Parcel {
    private static final String MARK = "OMT1";
    private static final Pattern FITS = Pattern.compile("(sessions|minutes|devices)/\\d{1,19}\\.tsv|maps/\\d{1,19}\\.gz");
    private static final String[] FOLDERS = {"sessions", "minutes", "devices", "maps"};
    private static final long MOST_EACH = 30_000_000, MOST = 300_000_000;
    private static final int LIST = 200_000;

    interface Progress { void sent(int files, int of); }

    /** What a swap brought over. */
    static final class Done {
        int recordings, maps, sent;
    }

    private Parcel() { }

    private static Map<String, File> own(File root, Map<String, Long> had) {
        Map<String, File> own = new TreeMap<>();
        for (String folder : FOLDERS) {
            File[] all = new File(root, folder).listFiles();
            if (all == null) continue;
            for (File f : all) {
                String path = folder + "/" + f.getName();
                if (f.isFile() && FITS.matcher(path).matches() && !had.containsKey(path) && f.length() <= MOST_EACH) own.put(path, f);
            }
        }
        return own;
    }

    /**
     * had: what has come from the other phone before, with each one's size; it is added to as files arrive.
     * names: what this phone calls its maps. called gets the other phone's names for the maps it sends.
     */
    static Done swap(File root, InputStream from, OutputStream to, Map<String, Long> had, Map<String, String> names,
                     Map<String, String> called, Progress progress) throws IOException {
        Done done = new Done();
        DataInputStream in = new DataInputStream(from);
        DataOutputStream out = new DataOutputStream(to);
        Map<String, Long> theyHave = new HashMap<>();
        Map<String, Long> ourList;
        synchronized (had) { ourList = new TreeMap<>(had); }
        Map<String, File> mine = own(root, ourList);
        CountDownLatch listed = new CountDownLatch(1);
        IOException[] failed = {null};
        // sending has its own thread, or two phones both sending at once would each wait for the other to read
        Thread sender = new Thread(() -> {
            try {
                out.writeUTF(MARK);
                out.writeInt(ourList.size());
                for (Map.Entry<String, Long> e : ourList.entrySet()) {
                    out.writeUTF(e.getKey());
                    out.writeLong(e.getValue());
                }
                out.flush();
                if (!listed.await(60, TimeUnit.SECONDS)) throw new IOException("the other phone said nothing");
                int count = 0;
                for (Map.Entry<String, File> e : mine.entrySet()) if (!same(theyHave.get(e.getKey()), e.getValue())) count++;
                for (Map.Entry<String, File> e : mine.entrySet()) {
                    File f = e.getValue();
                    if (same(theyHave.get(e.getKey()), f)) continue;
                    long length = f.length(); // a recording being made grows: send what it is now, the rest next time
                    out.writeBoolean(true);
                    out.writeUTF(e.getKey());
                    String name = names.get(e.getKey());
                    out.writeUTF(name == null ? "" : name);
                    out.writeLong(length);
                    try (InputStream file = new FileInputStream(f)) {
                        byte[] some = new byte[16384];
                        for (long left = length; left > 0; ) {
                            int n = file.read(some, 0, (int) Math.min(some.length, left));
                            if (n < 0) throw new IOException("a file got shorter while it was being sent");
                            out.write(some, 0, n);
                            left -= n;
                        }
                    }
                    done.sent++;
                    progress.sent(done.sent, count);
                }
                out.writeBoolean(false);
                out.flush();
            } catch (IOException e) {
                failed[0] = e;
            } catch (InterruptedException ignored) {
                failed[0] = new IOException("stopped");
            }
        });
        sender.start();
        try {
            if (!MARK.equals(in.readUTF())) throw new IOException("that isn't Omitter");
            int n = in.readInt();
            if (n < 0 || n > LIST) throw new IOException("garbled");
            for (int i = 0; i < n; i++) theyHave.put(in.readUTF(), in.readLong());
            listed.countDown();
            long total = 0;
            while (in.readBoolean()) {
                String path = in.readUTF(), name = in.readUTF();
                long length = in.readLong();
                if (length < 0 || length > MOST_EACH || (total += length) > MOST) throw new IOException("too big");
                boolean fits = FITS.matcher(path).matches();
                File to2 = fits ? new File(root, path) : null;
                boolean take;
                synchronized (had) { take = fits && (!to2.exists() || had.containsKey(path)); }
                File part = null;
                if (take) {
                    to2.getParentFile().mkdirs();
                    part = new File(to2.getParentFile(), "incoming.part");
                }
                try (OutputStream file = take ? new FileOutputStream(part) : null) {
                    byte[] some = new byte[16384];
                    for (long left = length; left > 0; ) {
                        int got = in.read(some, 0, (int) Math.min(some.length, left));
                        if (got < 0) throw new IOException("cut off");
                        if (file != null) file.write(some, 0, got);
                        left -= got;
                    }
                }
                if (!take) continue;
                boolean fresh = !to2.exists();
                if (!part.renameTo(to2)) throw new IOException("could not write");
                synchronized (had) { had.put(path, length); }
                if (fresh && path.startsWith("sessions/")) done.recordings++;
                if (path.startsWith("maps/")) {
                    if (fresh) done.maps++;
                    called.put(to2.getName(), name);
                }
            }
            sender.join(600_000);
        } catch (InterruptedException ignored) {
            throw new IOException("stopped");
        } finally {
            listed.countDown();
        }
        if (failed[0] != null) throw failed[0];
        return done;
    }

    private static boolean same(Long theirs, File mine) { return theirs != null && theirs == mine.length(); }
}
