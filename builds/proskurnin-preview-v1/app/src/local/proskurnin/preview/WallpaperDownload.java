package local.proskurnin.preview;

import android.graphics.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;

final class WallpaperDownload {
    // Shares the install lock. Only the staging tree can contain abandoned work.
    static synchronized void cleanScratch(File root) throws IOException {
        File scratch = new File(root, "downloads/.transfer");
        File stage = new File(scratch, "frames");
        if (!scratch.isDirectory() || !scratch.getCanonicalFile().equals(scratch.getAbsoluteFile())
                || Files.isSymbolicLink(stage.toPath())) return;
        WallpaperFiles.removeFrames(stage);
        Files.deleteIfExists(new File(scratch, "source.zip").toPath());
        Files.deleteIfExists(stage.toPath());
        Files.deleteIfExists(scratch.toPath());
    }

    // Worker entry points are serialized across activity recreation.
    static synchronized void install(File root, WallpaperSeries series, int limit, WallpaperFiles.Progress progress) throws IOException {
        if (WallpaperFiles.complete(WallpaperFiles.directory(root, series))) return;
        File downloads = new File(root, "downloads");
        File destination = new File(downloads, series.id);
        File scratch = new File(downloads, ".transfer");
        File archive = new File(scratch, "source.zip");
        File stage = new File(scratch, "frames");
        Files.createDirectories(stage.toPath());
        try {
            WallpaperFiles.checkCancelled();
            WallpaperFiles.removeFrames(stage);
            Files.deleteIfExists(archive.toPath());
            if (destination.exists()) throw new IOException("Удалите неполную копию и повторите загрузку.");
            if (scratch.getUsableSpace() < series.bytes + 45L * WallpaperFiles.MIB)
                throw new IOException("Недостаточно места. Для загрузки нужно около "
                        + (series.bytes / WallpaperFiles.MIB + 46) + " МиБ.");
            if (!WallpaperFiles.fits(WallpaperFiles.total(root),1,limit))
                throw new IOException("Лимит фотосерий исчерпан. Увеличьте лимит или удалите серию.");
            fetch(series, archive, progress);
            WallpaperFiles.unpack(archive, stage, series, WallpaperDownload::encode, progress);
            if (!WallpaperFiles.fits(WallpaperFiles.total(root),WallpaperFiles.frameBytes(stage),limit))
                throw new IOException("Серия не поместилась в лимит. Увеличьте его или удалите другую серию.");
            Files.write(new File(stage, "CREDITS.txt").toPath(),
                    (series.title + "\n" + WallpaperSeries.SOURCE + "\nhttps://windows.24hourwallpaper.com/\n").getBytes(StandardCharsets.UTF_8));
            WallpaperFiles.checkCancelled();
            Files.move(stage.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE);
        } finally {
            WallpaperFiles.removeFrames(stage);
            Files.deleteIfExists(stage.toPath());
            Files.deleteIfExists(archive.toPath());
            Files.deleteIfExists(scratch.toPath());
        }
    }

    private static void fetch(WallpaperSeries series, File archive, WallpaperFiles.Progress progress) throws IOException {
        String[] sources = {"https://github.com/zeromhz/jetson/releases/download/dd2019/",
                            "https://d1v8wdnxjotcdx.cloudfront.net/free/windows/"};
        for (int i = 0; i < sources.length; i++) {
            WallpaperFiles.checkCancelled();
            HttpURLConnection connection = (HttpURLConnection)new URL(sources[i] + series.file).openConnection();
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(15000);
            try {
                if (connection.getResponseCode() != 200) throw new IOException("Источник временно недоступен.");
                try (InputStream in = connection.getInputStream()) {
                    WallpaperFiles.copyArchive(in, archive, series, progress);
                }
                return;
            } catch (IOException e) {
                WallpaperFiles.checkCancelled();
                if (i == sources.length - 1) throw new IOException("Проверьте подключение или повторите загрузку позже.", e);
                progress.update("Подключение к зеркалу автора…");
            } finally {
                connection.disconnect();
            }
        }
    }

    private static void encode(InputStream jpeg, File target) throws IOException {
        // The five pinned archives have 5120px-wide JPEGs. Decode one at half resolution.
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 2;
        Bitmap input = BitmapFactory.decodeStream(jpeg, null, options);
        if (input == null) throw new IOException("Не удалось прочитать фотографию.");
        try {
            Bitmap output = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888);
            try {
                int w = input.getWidth(), h = input.getHeight();
                int cropW = Math.min(w, h * 16 / 9), cropH = Math.min(h, w * 9 / 16);
                int left = (w-cropW)/2, top = (h-cropH)/2;
                new Canvas(output).drawBitmap(input, new Rect(left, top, left+cropW, top+cropH),
                        new Rect(0, 0, 1920, 1080), new Paint(Paint.FILTER_BITMAP_FLAG));
                try (OutputStream out = new BufferedOutputStream(new FileOutputStream(target))) {
                    if (!output.compress(Bitmap.CompressFormat.JPEG, 90, out)) throw new IOException("Не удалось сохранить кадр.");
                }
            } finally { output.recycle(); }
        } finally { input.recycle(); }
    }

    static synchronized void remove(File root, WallpaperSeries series) throws IOException {
        WallpaperFiles.checkCancelled();
        File downloaded = new File(new File(root, "downloads"), series.id);
        WallpaperFiles.removeFrames(downloaded);
        if (downloaded.exists()) Files.delete(downloaded.toPath());
        WallpaperFiles.removeFrames(new File(root, series.id));
        if (series == WallpaperSeries.BIG_SUR && WallpaperFiles.hasFrames(root)) WallpaperFiles.removeFrames(root);
    }
}
