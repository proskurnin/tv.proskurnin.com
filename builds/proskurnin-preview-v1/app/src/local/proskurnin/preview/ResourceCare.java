package local.proskurnin.preview;

import android.content.Context;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import java.io.File;
import java.io.IOException;

/** Triggered by launcher lifecycle events. No alarm, wake lock or persistent worker. */
final class ResourceCare {
    private static boolean busy;
    private static long next;

    static synchronized void schedule(Context context) {
        long now = SystemClock.elapsedRealtime();
        if (busy || now < next) return;
        busy = true;
        next = now + 3600000;
        Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                File cache = app.getCacheDir();
                long removed;
                synchronized (MovieClient.class) {
                    removed = ResourcePolicy.trimPosters(new File(cache, "movie-posters"),
                            cache.getUsableSpace(), System.currentTimeMillis());
                }
                DreamCache dream = new DreamCache(app);
                synchronized (DreamCache.class) {
                    if (!DreamCache.working.get()) new File(dream.dir, "download.part").delete();
                }
                Log.i("ProskurninResources", "posterBytesFreed=" + removed
                        + " offlineVideoBytes=" + dream.bytes() + " clips=" + dream.ready().length);
                File root = LocalBackground.root(app);
                if (root != null) WallpaperDownload.cleanScratch(root);
            } catch (IOException | RuntimeException e) {
                Log.w("ProskurninResources", "Maintenance deferred: " + e.getClass().getSimpleName());
            } finally {
                synchronized (ResourceCare.class) { busy = false; }
            }
        }, "launcher-maintenance").start();
    }
}
