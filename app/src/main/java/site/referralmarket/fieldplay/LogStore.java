package site.referralmarket.fieldplay;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

/** The text log, and a note of any crash so it can be shared. */
final class LogStore {
    private final File file, crash;

    LogStore(Context context) {
        file = new File(context.getFilesDir(), "log.txt");
        crash = new File(context.getFilesDir(), "crash.txt");
    }

    static String time() { return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()); }

    boolean add(String line) {
        if (file.length() > LIMIT) halve(file);
        try (FileOutputStream out = new FileOutputStream(file, true)) {
            out.write((new SimpleDateFormat("yyyy-MM-dd ", Locale.US).format(new Date()) + line + "\n")
                    .getBytes(StandardCharsets.UTF_8));
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static final long LIMIT = 4_000_000;

    /** The log is a running note, so when it gets long the older half goes. */
    static void halve(File file) {
        try {
            byte[] all = Files.readAllBytes(file.toPath());
            int from = all.length / 2;
            while (from < all.length && all[from - 1] != '\n') from++;
            Files.write(file.toPath(), Arrays.copyOfRange(all, from, all.length));
        } catch (IOException ignored) { }
    }

    boolean clear() { return !file.exists() || file.delete(); }

    /** Writes down what broke before Android closes the app. */
    void watchForCrashes(String version) {
        Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            StringWriter text = new StringWriter();
            error.printStackTrace(new PrintWriter(text));
            try (PrintWriter out = new PrintWriter(crash)) {
                out.print(time() + "  CRASH in version " + version + "\n" + text);
            } catch (IOException ignored) { }
            if (before != null) before.uncaughtException(thread, error);
        });
    }

    /** Moves a crash note from last time into the log. */
    boolean collectCrash() {
        if (!crash.exists()) return false;
        try (BufferedReader in = new BufferedReader(new FileReader(crash))) {
            for (String line; (line = in.readLine()) != null; ) add(line);
        } catch (IOException ignored) { }
        return crash.delete();
    }
}
