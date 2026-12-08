package com.batchjob.core.config;

import java.time.Duration;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

/**
 * Configuration of the batch core ({@code batch-core.*}).
 * <p>
 * Values are checked all together at startup by
 * {@link com.batchjob.core.catalog.JobConfigurationValidator}, so zones and crons are kept as strings here.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "batch-core")
public class BatchCoreProperties {

	private boolean enabled = true;

	private Scheduling scheduling = new Scheduling();

	private Lock lock = new Lock();

	private History history = new History();

	private Map<String, JobSchedule> jobs = new LinkedHashMap<>();

	@Getter
	@Setter
	public static class Scheduling {

		private boolean enabled = true;

		/** Threads of the scheduler, that is the number of jobs that can run at the same time in this instance. */
		private int poolSize = 4;

		/** Zone used for crons that do not set their own. Empty means the JVM default zone. */
		private String defaultZone;

		/** How long shutdown waits for running jobs before interrupting them. */
		private Duration shutdownTimeout = Duration.ofSeconds(30);
	}

	@Getter
	@Setter
	public static class Lock {

		private String tableName = "shedlock";

		private Duration defaultLockAtMostFor = Duration.ofMinutes(10);

		private Duration defaultLockAtLeastFor = Duration.ofSeconds(10);
	}

	@Getter
	@Setter
	public static class History {

		private boolean enabled = true;

		private int retentionDays = 90;

		private String cron = "0 30 2 * * *";

		private String zone;
	}

	@Getter
	@Setter
	public static class JobSchedule {

		private boolean enabled = true;

		private String cron;

		private String zone;

		private Duration lockAtMostFor;

		private Duration lockAtLeastFor;

		private Map<String, String> parameters = new LinkedHashMap<>();
	}

	// ---- resolution of effective values (call only after validation) ----

	public ZoneId resolveZone(String zone) {
		if (StringUtils.hasText(zone)) {
			return ZoneId.of(zone.trim());
		}
		if (StringUtils.hasText(scheduling.getDefaultZone())) {
			return ZoneId.of(scheduling.getDefaultZone().trim());
		}
		return ZoneId.systemDefault();
	}

	public Duration resolveLockAtMostFor(String jobName) {
		JobSchedule schedule = jobs.get(jobName);
		return schedule != null && schedule.getLockAtMostFor() != null
				? schedule.getLockAtMostFor()
				: lock.getDefaultLockAtMostFor();
	}

	public Duration resolveLockAtLeastFor(String jobName) {
		JobSchedule schedule = jobs.get(jobName);
		return schedule != null && schedule.getLockAtLeastFor() != null
				? schedule.getLockAtLeastFor()
				: lock.getDefaultLockAtLeastFor();
	}

	public Map<String, String> configuredParameters(String jobName) {
		JobSchedule schedule = jobs.get(jobName);
		return schedule != null ? schedule.getParameters() : Map.of();
	}
}
