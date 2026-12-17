package local.proskurnin.preview;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.io.IOException;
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

    // Cache metadata once per scan. The comparator must not issue stat calls.
    private static final class Entry {
        final File file;
        final long modified, bytes;
        Entry(File file, long modified, long bytes) {
            this.file = file;
            this.modified = modified;
            this.bytes = bytes;
        }
    }

    static int posterSample(int width, int height) {
        if (width <= 0 || height <= 0) return 0;
        int sample = 1;
        while ((long) width > 768L * sample || (long) height > 1024L * sample) sample *= 2;
        return sample;
    }

    static long trimPosters(File dir, long free, long now) {
        if (Files.isSymbolicLink(dir.toPath())) return 0;
        File[] files = dir.listFiles();
        if (files == null) return 0;
        long total = 0, removed = 0;
        ArrayList<Entry> keep = new ArrayList<>();
        for (File file : files) {
            boolean poster = POSTER.matcher(file.getName()).matches();
            if (!poster && !TEMP.matcher(file.getName()).matches()) continue;
            BasicFileAttributes attributes;
            try {
                attributes = Files.readAttributes(file.toPath(), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            } catch (IOException e) {
                continue;
            }
            if (!attributes.isRegularFile()) continue;
            long bytes = attributes.size();
            long modified = attributes.lastModifiedTime().toMillis();
            if (poster && now - modified < 14 * DAY) {
                keep.add(new Entry(file, modified, bytes));
                total += bytes;
            } else if (file.delete()) removed += bytes;
        }
        long limit = posterLimit(free);
        if (total > limit) {
            keep.sort(Comparator.comparingLong(entry -> entry.modified));
            for (Entry entry : keep) {
                if (total <= limit) break;
                if (entry.file.delete()) {
                    removed += entry.bytes;
                    total -= entry.bytes;
                }
            }
        }
        return removed;
    }
}
