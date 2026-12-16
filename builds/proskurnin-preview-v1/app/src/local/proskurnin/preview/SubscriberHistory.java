package local.proskurnin.preview;

import java.util.LinkedHashSet;

/** The first successful poll establishes a baseline, even for an empty channel. */
final class SubscriberHistory {
    private final LinkedHashSet<String> seen = new LinkedHashSet<>();
    private long baseline;
    SubscriberHistory(long since, String ids) {
        baseline = since;
        for (String id : ids.split(",")) if (id.matches("[0-9a-f]{64}")) seen.add(id);
    }
    boolean accept(String id, long at, long now) {
        if (!id.matches("[0-9a-f]{64}") || at <= baseline || at > now || now-at > 86400) return false;
        if (baseline == 0 || !seen.add(id)) return false;
        if (seen.size() > 256) seen.remove(seen.iterator().next());
        return true;
    }
    long finish(long now) {
        baseline = baseline == 0 ? now : Math.max(baseline,now-86400);
        return baseline;
    }
    String ids() { return String.join(",",seen); }
}
