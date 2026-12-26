package site.referralmarket.fieldplay;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class UpdatesTest {
    private static final String APK = "https://github.com/ADarklyScanner/Omitter/releases/download/v45/Omitter.apk";

    private static String release(String tag, String body, String apk) {
        return "{\"tag_name\":\"" + tag + "\",\"assets\":[" + (apk == null ? "" : "{\"browser_download_url\":\"" + apk + "\"}")
                + "],\"body\":\"" + body + "\"}";
    }

    @Test public void theBuildNumberDecides() {
        Updates.Release r = Updates.parse(release("v1.0", "- **Done.** It says \\\"hello\\\".\\r\\n\\nBuild 50\\n", APK));
        assertEquals(50, r.build);
        assertEquals(APK, r.apk);
        assertEquals("- Done. It says \"hello\".", r.notes);
        assertTrue(Updates.newer(r, 49));
        assertFalse(Updates.newer(r, 50));
    }

    @Test public void releasesFromBeforeGoByTheirTag() {
        Updates.Release r = Updates.parse(release("v43", "- notes", null));
        assertTrue(Updates.newer(r, 42));
        assertFalse(Updates.newer(r, 44));
        assertEquals("", r.apk);
    }

    @Test public void onlyTheAppsOwnDownloadsAreTaken() {
        assertEquals("", Updates.parse(release("v99", "", "https://example.com/Omitter.apk")).apk);
        assertNull(Updates.parse("{\"message\":\"rate limit\"}"));
    }
}
