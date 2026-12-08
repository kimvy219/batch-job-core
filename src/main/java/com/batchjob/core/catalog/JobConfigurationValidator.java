package com.batchjob.core.catalog;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import com.batchjob.core.config.BatchCoreProperties;
import com.batchjob.core.config.BatchCoreProperties.JobSchedule;
import com.batchjob.core.launch.JobLaunchService;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.util.StringUtils;

/**
 * Checks the whole {@code batch-core} configuration against the job beans and returns every problem found,
 * so a broken configuration is reported in one go instead of one error per restart.
 */
public final class JobConfigurationValidator {

	/** Length of the {@code name} column of the lock table. */
	public static final int MAX_LOCK_NAME_LENGTH = 64;

	private JobConfigurationValidator() {
	}

	public static List<String> validate(BatchCoreProperties properties, Collection<String> jobNames) {
		List<String> errors = new ArrayList<>();
		Set<String> known = new TreeSet<>();
		Set<String> duplicates = new TreeSet<>();
		for (String name : jobNames) {
			if (!known.add(name)) {
				duplicates.add(name);
			}
		}
		duplicates.forEach(name -> errors.add("More than one Job bean is named '" + name + "'"));

		for (String name : known) {
			int lockNameLength = JobLaunchService.lockName(name).length();
			if (lockNameLength > MAX_LOCK_NAME_LENGTH) {
				errors.add("Job name '" + name + "' is too long: its lock name has " + lockNameLength
						+ " characters, the lock table allows " + MAX_LOCK_NAME_LENGTH);
			}
		}

		validateZone(properties.getScheduling().getDefaultZone(), "batch-core.scheduling.default-zone", errors);
		if (properties.getScheduling().getPoolSize() < 1) {
			errors.add("batch-core.scheduling.pool-size must be at least 1");
		}
		validateLockDurations(properties.getLock().getDefaultLockAtMostFor(),
				properties.getLock().getDefaultLockAtLeastFor(), "batch-core.lock.default-", errors);

		for (Map.Entry<String, JobSchedule> entry : properties.getJobs().entrySet()) {
			String name = entry.getKey();
			JobSchedule schedule = entry.getValue();
			String prefix = "batch-core.jobs." + name + ".";
			if (!known.contains(name)) {
				errors.add(prefix + ": no Job bean named '" + name + "' (known jobs: " + known + ")");
			}
			if (schedule.isEnabled()) {
				validateCron(schedule.getCron(), prefix + "cron", errors);
			}
			validateZone(schedule.getZone(), prefix + "zone", errors);
			Duration atMost = schedule.getLockAtMostFor() != null
					? schedule.getLockAtMostFor() : properties.getLock().getDefaultLockAtMostFor();
			Duration atLeast = schedule.getLockAtLeastFor() != null
					? schedule.getLockAtLeastFor() : properties.getLock().getDefaultLockAtLeastFor();
			validateLockDurations(atMost, atLeast, prefix, errors);
		}

		BatchCoreProperties.History history = properties.getHistory();
		if (history.isEnabled()) {
			validateCron(history.getCron(), "batch-core.history.cron", errors);
			validateZone(history.getZone(), "batch-core.history.zone", errors);
			if (history.getRetentionDays() < 1) {
				errors.add("batch-core.history.retention-days must be at least 1");
			}
		}
		return errors;
	}

	private static void validateCron(String cron, String key, List<String> errors) {
		if (!StringUtils.hasText(cron)) {
			errors.add(key + " is required");
		} else if (!CronExpression.isValidExpression(cron.trim())) {
			errors.add(key + " '" + cron + "' is not a valid cron (expected 6 fields: second minute hour day month weekday)");
		}
	}

	private static void validateZone(String zone, String key, List<String> errors) {
		if (!StringUtils.hasText(zone)) {
			return;
		}
		try {
			ZoneId.of(zone.trim());
		} catch (DateTimeException e) {
			errors.add(key + " '" + zone + "' is not a valid time zone");
		}
	}

	private static void validateLockDurations(Duration atMost, Duration atLeast, String prefix, List<String> errors) {
		if (atMost == null || atMost.isZero() || atMost.isNegative()) {
			errors.add(prefix + "lock-at-most-for must be positive");
			return;
		}
		if (atLeast == null || atLeast.isNegative()) {
			errors.add(prefix + "lock-at-least-for must not be negative");
			return;
		}
		if (atLeast.compareTo(atMost) > 0) {
			errors.add(prefix + "lock-at-least-for (" + atLeast + ") must not exceed lock-at-most-for (" + atMost + ")");
		}
	}
}
