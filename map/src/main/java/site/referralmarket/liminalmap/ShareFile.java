package site.referralmarket.liminalmap;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Hands a map to the app the person picked. */
public class ShareFile extends ContentProvider {
    private static File folder(Context context) { return new File(context.getCacheDir(), "shared"); }

    /** Hands over one picture, in place of whatever was shared before. */
    static Uri write(Context context, String name, byte[] picture) throws IOException {
        try (FileOutputStream out = new FileOutputStream(new File(empty(context), name))) { out.write(picture); }
        return address(context, name);
    }

    private static File empty(Context context) {
        File folder = folder(context);
        folder.mkdirs();
        File[] old = folder.listFiles();
        if (old != null) for (File f : old) f.delete();
        return folder;
    }

    private static Uri address(Context context, String name) {
        return new Uri.Builder().scheme("content").authority(context.getPackageName() + ".map").appendPath(name).build();
    }

    /** Packs the map, as it looks and as it was walked, in place of whatever was shared before. */
    static Uri write(Context context, String name, File map, byte[] picture) throws IOException {
        try (FileOutputStream out = new FileOutputStream(new File(empty(context), name))) { pack(map, picture, out, false); }
        return address(context, name);
    }

    /** names keeps what devices are called, for a backup that stays with its owner. */
    static void pack(File map, byte[] picture, OutputStream out, boolean names) throws IOException {
        ZipOutputStream zip = new ZipOutputStream(out);
        zip.putNextEntry(new ZipEntry("map.png"));
        zip.write(picture);
        zip.closeEntry();
        zip.putNextEntry(new ZipEntry("map.txt"));
        if (names) Lines.copy(new FileInputStream(map), zip); else Lines.nameless(new FileInputStream(map), zip);
        zip.closeEntry();
        zip.finish();
    }

    private File file(Uri uri) {
        return new File(folder(getContext()), new File(String.valueOf(uri.getLastPathSegment())).getName());
    }

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) { return String.valueOf(uri.getLastPathSegment()).endsWith(".png") ? "image/png" : "application/zip"; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] wanted, String where, String[] with, String order) {
        String[] columns = wanted != null ? wanted : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        Object[] row = new Object[columns.length];
        for (int i = 0; i < columns.length; i++) {
            if (columns[i].equals(OpenableColumns.DISPLAY_NAME)) row[i] = file(uri).getName();
            if (columns[i].equals(OpenableColumns.SIZE)) row[i] = file(uri).length();
        }
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        cursor.addRow(row);
        return cursor;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String where, String[] with) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String where, String[] with) { return 0; }
}
