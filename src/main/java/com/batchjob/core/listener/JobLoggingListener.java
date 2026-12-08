package com.batchjob.core.listener;

import java.time.Duration;
import java.time.LocalDateTime;

import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobExecutionListener;
import org.springframework.batch.core.StepExecution;

/**
 * Logs the start and the result of every job: status, duration, and per step the read / write / filter / skip /
 * commit / rollback counts. Added to every job by {@link CoreListenerPostProcessor}.
 */
@Slf4j
public class JobLoggingListener implements JobExecutionListener {

	@Override
	public void beforeJob(JobExecution execution) {
		log.info("Job {} started: execution {}, parameters {}",
				execution.getJobInstance().getJobName(), execution.getId(), execution.getJobParameters());
	}

	@Override
	public void afterJob(JobExecution execution) {
		String jobName = execution.getJobInstance().getJobName();
		boolean completed = execution.getStatus() == BatchStatus.COMPLETED;
		for (StepExecution step : execution.getStepExecutions()) {
			String line = String.format(
					"Job %s step %s: %s, read=%d, written=%d, filtered=%d, skipped=%d (read=%d, process=%d, write=%d),"
							+ " commits=%d, rollbacks=%d, took %s",
					jobName, step.getStepName(), step.getStatus(), step.getReadCount(), step.getWriteCount(),
					step.getFilterCount(), step.getSkipCount(), step.getReadSkipCount(), step.getProcessSkipCount(),
					step.getWriteSkipCount(), step.getCommitCount(), step.getRollbackCount(),
					format(duration(step.getStartTime(), step.getEndTime())));
			if (step.getStatus() == BatchStatus.COMPLETED) {
				log.info(line);
			} else {
				log.warn(line);
			}
		}
		String summary = String.format("Job %s finished: execution %d, status %s, exit %s, took %s",
				jobName, execution.getId(), execution.getStatus(), execution.getExitStatus().getExitCode(),
				format(duration(execution.getStartTime(), execution.getEndTime())));
		if (completed) {
			log.info(summary);
		} else {
			log.warn(summary);
			execution.getAllFailureExceptions()
					.forEach(failure -> log.error("Job {} failure", jobName, failure));
		}
	}

	private static Duration duration(LocalDateTime start, LocalDateTime end) {
		if (start == null) {
			return Duration.ZERO;
		}
		return Duration.between(start, end != null ? end : LocalDateTime.now());
	}

	private static String format(Duration duration) {
		long seconds = duration.toSeconds();
		if (seconds < 60) {
			return duration.toMillis() + " ms";
		}
		return String.format("%dh %02dm %02ds", duration.toHours(), duration.toMinutesPart(), duration.toSecondsPart());
	}
}
