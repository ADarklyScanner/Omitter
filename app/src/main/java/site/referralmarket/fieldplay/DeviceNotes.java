package site.referralmarket.fieldplay;

import android.content.Context;
import android.os.SystemClock;

import java.util.Collection;

import site.referralmarket.liminalmap.Tags;

/** The devices heard during a recording, as they are written down. */
final class DeviceNotes {
    private DeviceNotes() { }

    /** What else is worth knowing of a device: its channel, and your name for it. */
    static String about(Context context, Watcher.Device d) {
        String channel = Rules.channel(d.mhz), label = Tags.label(context, d.kind, d.address, d.name);
        return (channel.isEmpty() ? "" : ", " + channel)
                + (label.isEmpty() ? "" : ", yours: " + label.replace('\t', ' ').replace('\n', ' '));
    }

    /** Each device once, with its strongest signal and when it was first and last heard. */
    static void keep(Context context, Collection<Watcher.Device> found, String session) {
        if (found.isEmpty()) return;
        long wall = System.currentTimeMillis() - SystemClock.elapsedRealtime();
        StringBuilder all = new StringBuilder();
        for (Watcher.Device d : found) {
            all.append("Heard ").append(d.kind).append(": ")
                    .append(d.name.isEmpty() ? "Unnamed" : d.name.replace('\t', ' ').replace('\n', ' '))
                    .append(' ').append(d.address).append(" (").append(d.best).append(" dBm)").append(about(context, d)).append('\t')
                    .append(wall + d.firstSeen).append('\t').append(wall + d.lastSeen).append('\t').append(d.times).append('\n');
        }
        Shelf.write(Shelf.devices(context.getFilesDir(), session), all.toString());
    }
}
