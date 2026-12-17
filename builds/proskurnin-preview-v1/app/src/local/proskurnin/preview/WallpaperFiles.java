package local.proskurnin.preview;

import java.io.*;
import java.nio.file.Files;
import java.security.*;
import java.util.*;
import java.util.zip.*;

/** Only the twelve named frames and their metadata belong to a series. */
final class WallpaperFiles {
    private static final int[] FRAME_NUMBERS = {15,16,1,2,4,5,6,8,9,11,13,14};
    static final int MIB = 1024 * 1024;

    static File directory(File root, WallpaperSeries series) {
        File downloaded = new File(new File(root, "downloads"), series.id);
        if (downloaded.isDirectory()) return downloaded;
        File named = new File(root, series.id);
        if (series == WallpaperSeries.BIG_SUR && !named.isDirectory()) return root;
        return named;
    }

    static long frameBytes(File dir) {
        long total=0;
        if(dir!=null) for(int h=0;h<24;h+=2)
            total+=new File(dir,BackgroundConfig.twoHourFrame(h)).length();
        return total;
    }

    // Count all layouts, even if an earlier manual copy is shadowed by a download.
    static long used(File root, WallpaperSeries series) {
        if(root==null)return 0;
        return frameBytes(new File(new File(root,"downloads"),series.id))+
                frameBytes(new File(root,series.id))+(series==WallpaperSeries.BIG_SUR?frameBytes(root):0);
    }

    static long total(File root) {
        long sum=0;
        for(WallpaperSeries series:WallpaperSeries.values())sum+=used(root,series);
        return sum;
    }

    static boolean fits(long occupied,long addition,int limit) {
        return occupied>=0 && addition>=0 && occupied<=limit*(long)MIB-addition;
    }

    static boolean complete(File dir) {
        if (dir == null) return false;
        long total = 0;
        for (int hour = 0; hour < 24; hour += 2) {
            File frame = new File(dir, BackgroundConfig.twoHourFrame(hour));
            long size = frame.length();
            if (!frame.isFile() || size < 100 || size > 8 * MIB) return false;
            total += size;
        }
        return total <= 40 * MIB;
    }

    static boolean hasFrames(File dir) {
        if (dir == null) return false;
        for (int hour = 0; hour < 24; hour += 2)
            if (new File(dir, BackgroundConfig.twoHourFrame(hour)).isFile()) return true;
        return false;
    }

    static void removeFrames(File dir) throws IOException {
        for (int hour = 0; hour < 24; hour += 2)
            Files.deleteIfExists(new File(dir, BackgroundConfig.twoHourFrame(hour)).toPath());
        for (String name : new String[]{"CREDITS.txt", "manifest.json"})
            Files.deleteIfExists(new File(dir, name).toPath());
    }

    static void checkCancelled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }

    interface Progress { void update(String text); }
    interface Encoder { void write(InputStream jpeg, File target) throws IOException; }

    static void copyArchive(InputStream input, File archive, WallpaperSeries series, Progress progress) throws IOException {
        MessageDigest digest;
        try { digest = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
        byte[] buffer = new byte[65536];
        long total = 0;
        int last = -1;
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(archive))) {
            int read;
            while ((read = input.read(buffer)) != -1) {
                checkCancelled();
                total += read;
                if (total > series.bytes) throw new IOException("Размер архива у источника изменился.");
                digest.update(buffer, 0, read);
                out.write(buffer, 0, read);
                int percent = (int)(total * 100 / series.bytes);
                if (percent != last) progress.update("Загрузка · " + percent + "%");
                last = percent;
            }
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest()) hex.append(String.format(Locale.ROOT, "%02x", b & 255));
        if (total != series.bytes || !series.sha256.contentEquals(hex))
            throw new IOException("Архив неполный или изменился у источника.");
    }

    static void unpack(File archive, File stage, WallpaperSeries series, Encoder encoder, Progress progress) throws IOException {
        int count = 0;
        try (ZipFile outer = new ZipFile(archive)) {
            ZipEntry theme = outer.getEntry(series.prefix + ".ddw");
            if (theme == null) throw new IOException("В архиве нет выбранной серии.");
            try (ZipInputStream images = new ZipInputStream(new BufferedInputStream(outer.getInputStream(theme), 65536))) {
                for (ZipEntry image; (image = images.getNextEntry()) != null;) {
                    checkCancelled();
                    for (int i = 0; i < FRAME_NUMBERS.length; i++) {
                        if (!image.getName().equals(series.prefix + "_" + FRAME_NUMBERS[i] + ".jpeg")) continue;
                        File frame = new File(stage, BackgroundConfig.twoHourFrame(2*i));
                        if (frame.exists()) throw new IOException("Повтор кадра.");
                        progress.update("Подготовка кадра " + (count+1) + " из 12");
                        encoder.write(images, frame);
                        count++;
                        break;
                    }
                }
            }
        }
        if (count != 12 || !complete(stage)) throw new IOException("Не удалось подготовить все 12 кадров.");
    }
}
