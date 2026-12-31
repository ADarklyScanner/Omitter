package site.referralmarket.fieldplay;

import java.io.FileNotFoundException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

/** What went wrong, in words worth showing. No Android in it, so every build checks it. */
public final class Why {
    private Why() { }

    public static String of(Throwable e) {
        String said = e.getMessage() == null ? "" : e.getMessage();
        if (said.contains("ENOSPC") || said.contains("No space left")) return "the phone's storage is full";
        if (e instanceof UnknownHostException) return "there is no internet connection";
        if (e instanceof SocketTimeoutException) return "the connection took too long";
        if (e instanceof SecurityException || said.contains("EACCES")) return "Android didn't allow it";
        if (e instanceof FileNotFoundException) return "the file couldn't be opened";
        return said.isEmpty() ? e.getClass().getSimpleName() : said;
    }
}
