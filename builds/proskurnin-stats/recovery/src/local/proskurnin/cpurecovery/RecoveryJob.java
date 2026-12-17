package local.proskurnin.cpurecovery;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.util.Log;

public final class RecoveryJob extends JobService {
    static final int FIRST = 1, PERIODIC = 2;
    private volatile JobParameters running;

    static boolean schedule(Context c) {
        ComponentName job = new ComponentName(c, RecoveryJob.class);
        JobScheduler jobs = c.getSystemService(JobScheduler.class);
        int periodic = jobs.schedule(new JobInfo.Builder(PERIODIC, job)
                .setPeriodic(15 * 60_000L).setPersisted(true).build());
        int first = jobs.schedule(new JobInfo.Builder(FIRST, job)
                .setMinimumLatency(5000L).setOverrideDeadline(15000L)
                .setBackoffCriteria(30000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL).build());
        return first == JobScheduler.RESULT_SUCCESS && periodic == JobScheduler.RESULT_SUCCESS;
    }

    @Override public boolean onStartJob(JobParameters params) {
        if (!LocalStats.supported() || !getSharedPreferences("setup", 0).getBoolean("enabled", false)) return false;
        if (running != null) return false;
        running = params;
        new Thread(() -> {
            boolean ok = false;
            try { ok = LocalStats.check(this, new TvKey(false), false); }
            catch (Exception ex) { Log.w("ProskurninCpu", ex.getClass().getSimpleName()); }
            Log.i("ProskurninCpu", ok ? "sample ready" : "sample unavailable");
            if (running == params) {
                running = null;
                jobFinished(params, !ok && params.getJobId() == FIRST);
            }
        }, "cpu-check").start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        if (running == params) running = null;
        return params.getJobId() == FIRST;
    }
}
