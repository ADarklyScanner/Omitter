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
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Hands a text file to the app the person picked. Android will not pass long text between apps any other way. */
public class ShareFile extends ContentProvider {
    private static File folder(Context context) { return new File(context.getCacheDir(), "shared"); }

    /** Writes the file, replacing whatever was shared before, and gives its address. */
    static Uri write(Context context, String name, String text) throws IOException {
        File folder = folder(context);
        folder.mkdirs();
        File[] old = folder.listFiles();
        if (old != null) for (File f : old) f.delete();
        try (FileOutputStream out = new FileOutputStream(new File(folder, name))) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
        return new Uri.Builder().scheme("content").authority(context.getPackageName() + ".share").appendPath(name).build();
    }

    private File file(Uri uri) {
        return new File(folder(getContext()), new File(String.valueOf(uri.getLastPathSegment())).getName());
    }

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) { return "text/plain"; }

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
