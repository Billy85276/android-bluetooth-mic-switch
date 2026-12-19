package com.btmicfix;

import android.app.job.JobParameters;
import android.app.job.JobService;
import java.io.IOException;
import org.json.JSONException;

/** Once a day: look for a new version and announce it. Never downloads or installs on its own. */
public final class UpdateJob extends JobService {
    @Override public boolean onStartJob(JobParameters job) {
        new Thread(() -> {
            boolean retry = false;
            try {
                Updates.fetch(this);
                Updates.announce(this);
            } catch (IOException offline) {
                retry = true;
            } catch (JSONException | RuntimeException broken) {
                // Wait for the next day; checking by hand reports the failure.
            }
            jobFinished(job, retry);
        }, "update-job").start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters job) { return true; }
}
