package local.proskurnin.preview;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Process;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Reads foreground transitions locally. Package history is never sent or logged. */
final class TaskHistory {
    static final int LIMIT = 12;
    private static final long WEEK = 7L * 24 * 60 * 60 * 1000;

    static Intent launchIntent(Context c, String pkg) {
        PackageManager pm = c.getPackageManager();
        Intent launch = pm.getLaunchIntentForPackage(pkg);
        if (launch == null) launch = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (launch != null) launch.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return launch;
    }

    static final class Entry {
        final String pkg, label;
        final AppArtwork artwork;
        Entry(String pkg, String label, AppArtwork artwork) {
            this.pkg = pkg;
            this.label = label;
            this.artwork = artwork;
        }
    }

    final List<Entry> apps = new ArrayList<>();
    boolean system;
    // Null when system history is unavailable; local launches cannot identify the foreground app.
    String sourcePackage;

    private static String readEvents(Context c, long end, boolean routed, LinkedHashSet<String> packages) {
        AppOpsManager ops = c.getSystemService(AppOpsManager.class);
        if (ops == null || ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(), c.getPackageName()) != AppOpsManager.MODE_ALLOWED) return null;
        UsageStatsManager stats = c.getSystemService(UsageStatsManager.class);
        UsageEvents events = stats == null ? null : stats.queryEvents(end - WEEK, end);
        if (events == null) return null;
        UsageEvents.Event event = new UsageEvents.Event();
        String latest = "";
        String beforeRouter = null;
        while (!Thread.currentThread().isInterrupted() && events.hasNextEvent()) {
            events.getNextEvent(event);
            if (event.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                String next = event.getPackageName();
                if (routed && "local.proskurnin.homerouter".equals(next)
                        && event.getTimeStamp() >= end - 2000 && !next.equals(latest)) beforeRouter = latest;
                latest = next;
                packages.remove(latest);
                packages.add(latest);
            }
        }
        return beforeRouter == null ? latest : beforeRouter;
    }

    static TaskHistory load(Context c, long end, boolean routed) {
        TaskHistory result = new TaskHistory();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        String source = null;
        try { source = readEvents(c, end, routed, seen); } catch (SecurityException ignored) { }
        result.system = source != null;
        List<String> packages;
        if (result.system) {
            packages = new ArrayList<>(seen);
            Collections.reverse(packages);
        } else {
            packages = TaskSwitcher.localHistory(c.getSharedPreferences("preview", 0));
        }
        PackageManager pm = c.getPackageManager();
        Set<String> excluded = new HashSet<>(Arrays.asList(c.getPackageName(), "android",
                "com.android.systemui", "local.proskurnin.homerouter", "local.proskurnin.remote"));
        for (Intent systemIntent : new Intent[]{
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                new Intent(android.provider.Settings.ACTION_SETTINGS),
                new Intent(android.provider.Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS),
                new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.fromParts("package", c.getPackageName(), null))}) {
            for (ResolveInfo r : pm.queryIntentActivities(systemIntent, 0)) excluded.add(r.activityInfo.packageName);
        }
        for (String pkg : packages) {
            if (Thread.currentThread().isInterrupted()) break;
            if (excluded.contains(pkg)) continue;
            try {
                // Both histories outlive a force-stop. Recheck Android's per-user
                // flag each time, so cancellation and a later relaunch work too.
                if ((pm.getApplicationInfo(pkg, 0).flags & ApplicationInfo.FLAG_STOPPED) != 0) continue;
                Intent intent = launchIntent(c, pkg);
                if (intent == null) continue;
                ActivityInfo activity = pm.getActivityInfo(intent.getComponent(), 0);
                String label = activity.applicationInfo.loadLabel(pm).toString();
                result.apps.add(new Entry(pkg, label, MainActivity.artworkLoader.load(c, activity)));
            } catch (PackageManager.NameNotFoundException | SecurityException removed) { continue; }
            if (result.apps.size() == LIMIT) break;
        }
        result.sourcePackage = source;
        return result;
    }
}
