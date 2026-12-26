package site.referralmarket.liminalmap;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** The saved maps, for the one file that has everything in it. */
public final class MapFiles {
    private MapFiles() { }

    /**
     * Adds every saved map, newest first, with devices' names and addresses swapped for numbers; a device you named
     * yourself keeps your name for it. The names given to the maps stay behind. "Open a map file" reads the first one.
     */
    public static void addTo(Context context, ZipOutputStream zip) throws IOException {
        SimpleDateFormat when = new SimpleDateFormat("yyyy-MM-dd HHmmss", Locale.US);
        int n = 0;
        for (File f : Maps.all(context)) {
            zip.putNextEntry(new ZipEntry("maps/" + ++n + " " + when.format(new Date(f.lastModified())) + " map.txt"));
            Lines.nameless(new FileInputStream(f), zip, (kind, address, name) -> Tags.label(context, kind, address, name));
            zip.closeEntry();
        }
    }
}
