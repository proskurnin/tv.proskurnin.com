package local.proskurnin.preview;

import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.os.CancellationSignal;
import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.lang.reflect.Method;
import java.util.Arrays;

/** Run with app_process only in a disposable emulator and a fresh scratch directory. */
public final class PosterBenchAndroid {
    public static void main(String[] args) throws Exception {
        final File root = new File(args[0]);
        if (!root.mkdir()) throw new IllegalArgumentException("fresh directory required");
        Context ctx = new ContextWrapper(null) {
            @Override public File getCacheDir() { return root; }
        };
        File dir = new File(root, "movie-posters");
        if (!dir.mkdir()) throw new AssertionError();
        Method poster = Class.forName("local.proskurnin.preview.MovieClient")
                .getDeclaredMethod("poster", Context.class, String.class, CancellationSignal.class);
        for (int width : new int[]{342, 2048}) {
            int height = width * 3 / 2;
            File file = new File(dir, "test.jpg");
            Bitmap src = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            try (FileOutputStream out = new FileOutputStream(file)) {
                if (!src.compress(Bitmap.CompressFormat.JPEG, 90, out)) throw new AssertionError();
            }
            src.recycle();
            Bitmap result = (Bitmap) poster.invoke(null, ctx, "/test.jpg", new CancellationSignal());
            System.out.println("JPEG " + width + " -> " + result.getWidth() + "x" + result.getHeight()
                    + " " + result.getConfig() + " bytes=" + result.getAllocationByteCount());
            result.recycle();
            if (!file.delete()) throw new AssertionError();
        }
        Method trim = Class.forName("local.proskurnin.preview.ResourcePolicy")
                .getDeclaredMethod("trimPosters", File.class, long.class, long.class);
        long now = System.currentTimeMillis();
        long[] nanos = new long[21];
        for (int k = -6; k < nanos.length; k++) {
            for (int i = 0; i < 240; i++) {
                File file = new File(dir, "p" + i + ".jpg");
                if (file.exists()) continue;
                try (RandomAccessFile out = new RandomAccessFile(file, "rw")) { out.setLength(90000); }
                if (!file.setLastModified(now - (i * 137 % 240) * 1000L)) throw new AssertionError();
            }
            long start = System.nanoTime();
            long removed = (Long) trim.invoke(null, dir, 800L << 20, now);
            if (k >= 0) nanos[k] = System.nanoTime() - start;
            if (removed != 630000) throw new AssertionError("unexpected eviction count");
        }
        Arrays.sort(nanos);
        System.out.println("trim median us=" + nanos[10] / 1000 + " p95 us=" + nanos[19] / 1000);
        for (File f : dir.listFiles()) if (!f.delete()) throw new AssertionError();
        if (!dir.delete() || !root.delete()) throw new AssertionError();
    }
}
