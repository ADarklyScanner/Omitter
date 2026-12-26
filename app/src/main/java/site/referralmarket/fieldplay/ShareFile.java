package site.referralmarket.fieldplay;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/** Hands one file to another app: what the person chose to share, or a downloaded update to the installer. */
public class ShareFile extends ContentProvider {
    private static File folder(Context context) { return new File(context.getCacheDir(), "shared"); }

    /** Where to write the next file to share. Whatever was shared before goes. */
    static File place(Context context, String name) {
        File folder = folder(context);
        folder.mkdirs();
        File[] old = folder.listFiles();
        if (old != null) for (File f : old) f.delete();
        return new File(folder, name);
    }

    static Uri address(Context context, String name) {
        return new Uri.Builder().scheme("content").authority(context.getPackageName() + ".share").appendPath(name).build();
    }

    private File file(Uri uri) {
        return new File(folder(getContext()), new File(String.valueOf(uri.getLastPathSegment())).getName());
    }

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) {
        String name = String.valueOf(uri.getLastPathSegment());
        if (name.endsWith(".apk")) return "application/vnd.android.package-archive";
        return name.endsWith(".txt") ? "text/plain" : "application/zip";
    }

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
