package com.batchjob.core.schedule;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ScheduledFuture;

import com.batchjob.core.catalog.JobCatalog;
import com.batchjob.core.config.BatchCoreProperties;
import com.batchjob.core.history.BatchHistoryCleanup;
import com.batchjob.core.launch.JobLaunchService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.support.CronTrigger;

/**
 * Registers a cron trigger per enabled job of {@code batch-core.jobs} (and one for the history cleanup) once the
 * application has started. Every instance schedules every job; the job lock makes sure only one of them runs it.
 */
@Slf4j
@RequiredArgsConstructor
public class JobScheduleRegistrar implements ApplicationRunner, DisposableBean {

	private final BatchCoreProperties properties;
	private final JobCatalog catalog;
	private final JobLaunchService launchService;
	private final BatchHistoryCleanup historyCleanup;
	private final TaskScheduler taskScheduler;

	private final List<ScheduledFuture<?>> scheduled = new ArrayList<>();

	@Override
	public void run(ApplicationArguments args) {
		if (!properties.getScheduling().isEnabled()) {
			log.info("Batch job scheduling is disabled (batch-core.scheduling.enabled=false)");
			return;
		}
		catalog.scheduledJobs().forEach((jobName, schedule) -> {
			ZoneId zone = properties.resolveZone(schedule.getZone());
			CronTrigger trigger = new CronTrigger(schedule.getCron().trim(), zone);
			scheduled.add(taskScheduler.schedule(() -> fire(jobName), trigger));
			log.info("Scheduled job {} with cron '{}' ({})", jobName, trigger.getExpression(), zone);
		});
		BatchCoreProperties.History history = properties.getHistory();
		if (history.isEnabled()) {
			ZoneId zone = properties.resolveZone(history.getZone());
			CronTrigger trigger = new CronTrigger(history.getCron().trim(), zone);
			scheduled.add(taskScheduler.schedule(this::purgeHistory, trigger));
			log.info("Scheduled batch history cleanup with cron '{}' ({}), retention {} days",
					trigger.getExpression(), zone, history.getRetentionDays());
		}
	}

	private void fire(String jobName) {
		try {
			launchService.run(jobName);
		} catch (RuntimeException e) {
			log.error("Scheduled run of job {} could not be started", jobName, e);
		}
	}

	private void purgeHistory() {
		try {
			historyCleanup.purgeExpired();
		} catch (RuntimeException e) {
			log.error("Batch history cleanup failed", e);
		}
	}

	@Override
	public void destroy() {
		scheduled.forEach(future -> future.cancel(false));
		scheduled.clear();
	}
}
