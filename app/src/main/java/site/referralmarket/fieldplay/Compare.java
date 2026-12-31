package site.referralmarket.fieldplay;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;

/** Sets one recording beside the summary another phone shared, to see what both noticed at the same moment. */
public class Compare extends Activity {
    static final String SESSION = "session";
    private static final int MOST = 8_000_000;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) return; // the picker or the answer is already up
        String name = new File(String.valueOf(getIntent().getStringExtra(SESSION))).getName();
        File session = new File(new File(getFilesDir(), "sessions"), name);
        File alongside = Saved.alongside(this, session);
        if (alongside != null) { // already sent over the link, so there is nothing to pick
            ask(Shelf.digest(getFilesDir(), session).compare(Shelf.digest(getFilesDir(), alongside).export()), "OK", null);
            return;
        }
        ask("Pick the summary the other phone shared", "Pick it", () -> {
            try {
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("text/*"), 1);
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, "This phone has no file picker", Toast.LENGTH_LONG).show();
                finish();
            }
        });
    }

    private void ask(String words, String yes, Runnable then) {
        AlertDialog.Builder b = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(R.string.s_compare_phones).setMessage(words)
                .setOnCancelListener(d -> finish());
        if (then == null) b.setPositiveButton(yes, (d, w) -> finish());
        else b.setPositiveButton(yes, (d, w) -> then.run()).setNegativeButton(R.string.s_cancel, (d, w) -> finish());
        b.show();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null || data.getData() == null) {
            finish();
            return;
        }
        String said = null;
        try (InputStream in = getContentResolver().openInputStream(data.getData())) {
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] some = new byte[65536];
            for (int n; (n = in.read(some)) > 0 && all.size() < MOST; ) all.write(some, 0, n);
            String name = new File(String.valueOf(getIntent().getStringExtra(SESSION))).getName();
            File session = new File(new File(getFilesDir(), "sessions"), name);
            said = Shelf.digest(getFilesDir(), session).compare(all.toString("UTF-8"));
        } catch (IOException | RuntimeException ignored) { }
        ask(said == null ? "That isn't an Omitter summary." : said, "OK", null);
    }
}
