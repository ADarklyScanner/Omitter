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
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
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
        try (FileOutputStream out = new FileOutputStream(file, true)) {
            out.write((new SimpleDateFormat("yyyy-MM-dd ", Locale.US).format(new Date()) + line + "\n")
                    .getBytes(StandardCharsets.UTF_8));
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    boolean clear() { return !file.exists() || file.delete(); }

    /** The newest lines, or null if there is nothing to share. */
    String tail(int max) {
        if (!file.exists()) return null;
        ArrayDeque<String> lines = new ArrayDeque<>();
        try (BufferedReader in = new BufferedReader(new FileReader(file))) {
            for (String line; (line = in.readLine()) != null; ) {
                lines.add(line);
                if (lines.size() > max) lines.remove();
            }
        } catch (IOException e) {
            return null;
        }
        return String.join("\n", lines);
    }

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
