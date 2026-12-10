package top.redsystems.garage;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** Periodic network check; Android chooses a battery-friendly execution window. */
public final class OtaJobService extends JobService {
    @Override public boolean onStartJob(JobParameters params) {
        OtaUpdater.check(getApplicationContext(), null, true, () -> jobFinished(params, false));
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) { return true; }
}
