package com.batchjob.core.history;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;

import com.batchjob.core.config.BatchCoreProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.core.ClockProvider;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockingTaskExecutor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Deletes Spring Batch metadata of finished job executions older than {@code batch-core.history.retention-days},
 * then the job instances left without executions. Running executions are never deleted.
 */
@Slf4j
@RequiredArgsConstructor
public class BatchHistoryCleanup {

	public static final String LOCK_NAME = "batch-core:history-cleanup";

	private final JdbcTemplate jdbcTemplate;
	private final TransactionTemplate transactionTemplate;
	private final LockingTaskExecutor lockingTaskExecutor;
	private final BatchCoreProperties properties;
	private final String tablePrefix;

	public void purgeExpired() {
		LocalDateTime cutoff = LocalDateTime.now().minusDays(properties.getHistory().getRetentionDays());
		LockConfiguration lock = new LockConfiguration(ClockProvider.now(), LOCK_NAME,
				Duration.ofHours(1), Duration.ofMinutes(1));
		lockingTaskExecutor.executeWithLock((Runnable) () -> purgeOlderThan(cutoff), lock);
	}

	public int purgeOlderThan(LocalDateTime cutoff) {
		Integer deleted = transactionTemplate.execute(status -> {
			String p = tablePrefix;
			String finished = "SELECT JOB_EXECUTION_ID FROM " + p + "JOB_EXECUTION"
					+ " WHERE CREATE_TIME < ? AND STATUS NOT IN ('STARTING', 'STARTED', 'STOPPING')";
			Timestamp before = Timestamp.valueOf(cutoff);
			jdbcTemplate.update("DELETE FROM " + p + "STEP_EXECUTION_CONTEXT WHERE STEP_EXECUTION_ID IN"
					+ " (SELECT STEP_EXECUTION_ID FROM " + p + "STEP_EXECUTION WHERE JOB_EXECUTION_ID IN (" + finished + "))",
					before);
			jdbcTemplate.update("DELETE FROM " + p + "STEP_EXECUTION WHERE JOB_EXECUTION_ID IN (" + finished + ")", before);
			jdbcTemplate.update("DELETE FROM " + p + "JOB_EXECUTION_CONTEXT WHERE JOB_EXECUTION_ID IN (" + finished + ")", before);
			jdbcTemplate.update("DELETE FROM " + p + "JOB_EXECUTION_PARAMS WHERE JOB_EXECUTION_ID IN (" + finished + ")", before);
			int executions = jdbcTemplate.update("DELETE FROM " + p + "JOB_EXECUTION"
					+ " WHERE CREATE_TIME < ? AND STATUS NOT IN ('STARTING', 'STARTED', 'STOPPING')", before);
			int instances = jdbcTemplate.update("DELETE FROM " + p + "JOB_INSTANCE WHERE JOB_INSTANCE_ID NOT IN"
					+ " (SELECT JOB_INSTANCE_ID FROM " + p + "JOB_EXECUTION)");
			log.info("Batch history cleanup: deleted {} job executions and {} job instances created before {}",
					executions, instances, cutoff);
			return executions;
		});
		return deleted != null ? deleted : 0;
	}
}
