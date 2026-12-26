package site.referralmarket.fieldplay;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads what GitHub says about the newest release. No Android in it, so every build checks it. */
final class Updates {
    static final String LATEST = "https://api.github.com/repos/ADarklyScanner/Omitter/releases/latest";

    static final class Release {
        String tag = "", notes = "", apk = ""; // apk is empty while the download is still being made
        int build; // the number Android compares, or 0 when the release doesn't say
    }

    private static final Pattern TAG = Pattern.compile("\"tag_name\"\\s*:\\s*\"([^\"]*)\"");
    private static final Pattern BODY = Pattern.compile("\"body\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*+)\"");
    // only the app's own releases: nothing from anywhere else is ever downloaded
    private static final Pattern APK = Pattern.compile(
            "\"browser_download_url\"\\s*:\\s*\"(https://github\\.com/ADarklyScanner/Omitter/releases/download/[^\"]*\\.apk)\"");
    private static final Pattern BUILD = Pattern.compile("(?m)^Build (\\d{1,9})\\s*$");
    private static final Pattern NUMBER = Pattern.compile("v(\\d{1,9})");

    private Updates() { }

    /** Null when this isn't a release at all. */
    static Release parse(String json) {
        Matcher tag = TAG.matcher(json);
        if (!tag.find()) return null;
        Release r = new Release();
        r.tag = tag.group(1);
        Matcher body = BODY.matcher(json);
        String notes = body.find() ? body.group(1).replace("\\r", "").replace("\\n", "\n").replace("\\\"", "\"").replace("\\\\", "\\") : "";
        Matcher build = BUILD.matcher(notes);
        while (build.find()) r.build = Integer.parseInt(build.group(1));
        r.notes = BUILD.matcher(notes).replaceAll("").replace("**", "").trim();
        Matcher apk = APK.matcher(json);
        if (apk.find()) r.apk = apk.group(1);
        return r;
    }

    /** Whether it would go on over the copy whose build number is installed. Older releases are numbered by their tag. */
    static boolean newer(Release r, long installed) {
        if (r.build > 0) return r.build > installed;
        Matcher m = NUMBER.matcher(r.tag);
        return m.matches() && Integer.parseInt(m.group(1)) > installed;
    }
}
