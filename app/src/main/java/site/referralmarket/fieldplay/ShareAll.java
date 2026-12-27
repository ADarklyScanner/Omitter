package site.referralmarket.fieldplay;

import android.app.Activity;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import site.referralmarket.liminalmap.MapFiles;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * The one thing to send when something needs looking at: the phone report, the log, sessions, readings and every map
 * in one file. It has no screen of its own; both the main screen and the map open it.
 */
public class ShareAll extends Activity {
    static final String PICTURE = "picture"; // a file with the map as it was on screen
    static final String DRAWING = "drawing", MODEL = "model"; // and the same map as an SVG and an OBJ
    private static final String[] FILES = {"log.txt", "changes.tsv", "finds.tsv", "crash.txt", "closelook.txt"};
    private static final String[] FOLDERS = {"sessions", "minutes", "devices", "summaries", "moments", "moments-own"};

    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) { finish(); return; }
        Toast.makeText(this, "Packing everything", Toast.LENGTH_SHORT).show();
        Context context = getApplicationContext();
        String picture = getIntent().getStringExtra(PICTURE), drawing = getIntent().getStringExtra(DRAWING), model = getIntent().getStringExtra(MODEL);
        String name = "Omitter everything " + new SimpleDateFormat("yyyy-MM-dd HHmm", Locale.US).format(new Date()) + ".zip";
        new Thread(() -> {
            boolean done = false;
            try (OutputStream out = new FileOutputStream(ShareFile.place(context, name))) {
                pack(context, picture == null ? null : new File(picture), drawing == null ? null : new File(drawing),
                        model == null ? null : new File(model), out);
                done = true;
            } catch (IOException | RuntimeException ignored) { }
            boolean packed = done;
            handler.post(() -> {
                if (isDestroyed()) return;
                if (packed) send(ShareFile.address(this, name));
                else Toast.makeText(this, "Couldn't pack it all", Toast.LENGTH_LONG).show();
                finish();
            });
        }).start();
    }

    private void send(Uri file) {
        Intent send = new Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, file)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri("Omitter", file));
        startActivity(Intent.createChooser(send, "Share everything"));
    }

    /**
     * Devices' names and addresses are swapped for numbers throughout. Sound clips are recordings of the room and the
     * list of every device ever heard is nobody else's business, so neither goes in.
     */
    private static void pack(Context context, File picture, File drawing, File model, OutputStream out) throws IOException {
        File root = context.getFilesDir();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            text(zip, "report.txt", PhoneReport.build(context));
            text(zip, "tests.txt", site.referralmarket.liminalmap.Checks.report(context));
            for (String file : FILES) add(zip, new File(root, file), file);
            for (String folder : FOLDERS) {
                File[] all = new File(root, folder).listFiles();
                if (all != null) for (File f : all) add(zip, f, folder + "/" + f.getName());
            }
            text(zip, "from-other-phone.txt", String.join("\n", context.getSharedPreferences("theirs", Context.MODE_PRIVATE).getAll().keySet()));
            if (picture != null && picture.isFile()) {
                zip.putNextEntry(new ZipEntry("map.png"));
                try (InputStream in = new FileInputStream(picture)) {
                    byte[] some = new byte[65536];
                    for (int n; (n = in.read(some)) > 0; ) zip.write(some, 0, n);
                }
                zip.closeEntry();
            }
            if (drawing != null) add(zip, drawing, "map.svg");
            if (model != null) add(zip, model, "map.obj");
            MapFiles.addTo(context, zip);
        }
    }

    private static void add(ZipOutputStream zip, File file, String name) throws IOException {
        if (file.isFile()) text(zip, name, new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
    }

    private static void text(ZipOutputStream zip, String name, String text) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(Rules.nameless(text).getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
