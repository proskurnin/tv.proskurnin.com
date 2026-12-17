package local.proskurnin.preview;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.regex.Pattern;

/** Own reproducible cache only. The caller serializes this with poster writes. */
final class ResourcePolicy {
    static final long MIB = 1L << 20;
    static final long DAY = 86400000L;
    private static final Pattern POSTER = Pattern.compile("[a-zA-Z0-9_-]+[.]jpg");
    private static final Pattern TEMP = Pattern.compile("poster-[0-9]+[.]tmp");

    static long posterLimit(long free) {
        if (free < 256 * MIB) return 0;
        if (free < 512 * MIB) return 4 * MIB;
        return 20 * MIB;
    }

    static long trimPosters(File dir, long free, long now) {
        if (Files.isSymbolicLink(dir.toPath())) return 0;
        File[] files = dir.listFiles();
        if (files == null) return 0;
        long total = 0, removed = 0;
        ArrayList<File> keep = new ArrayList<>();
        for (File file : files) {
            if (!file.isFile() || Files.isSymbolicLink(file.toPath())) continue;
            boolean poster = POSTER.matcher(file.getName()).matches();
            if (!poster && !TEMP.matcher(file.getName()).matches()) continue;
            long bytes = file.length();
            if (poster && now - file.lastModified() < 14 * DAY) {
                keep.add(file);
                total += bytes;
            } else if (file.delete()) removed += bytes;
        }
        long limit = posterLimit(free);
        if (total > limit) {
            keep.sort(Comparator.comparingLong(File::lastModified));
            for (File file : keep) {
                if (total <= limit) break;
                long bytes = file.length();
                if (file.delete()) {
                    removed += bytes;
                    total -= bytes;
                }
            }
        }
        return removed;
    }
}
