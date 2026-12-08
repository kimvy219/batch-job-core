package com.batchjob.core.launch;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.batchjob.core.catalog.JobCatalog;
import com.batchjob.core.config.BatchCoreProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.core.ClockProvider;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockingTaskExecutor;
import net.javacrumbs.shedlock.core.LockingTaskExecutor.TaskResult;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobRepository;

/**
 * Runs a job under its cluster lock, so a job runs on at most one instance at a time.
 * <p>
 * Every run is a new job instance: the configured parameters ({@code batch-core.jobs.<name>.parameters}), the
 * caller's extra parameters, the {@value #RUN_TIME_PARAMETER} and a unique {@value #RUN_UUID_PARAMETER}. The run is synchronous: the method returns
 * when the job has finished, whatever its status.
 * <p>
 * While holding the lock, executions of the same job still marked as running in the repository can only belong to
 * an instance that died; they are marked FAILED before the new run starts.
 */
@Slf4j
@RequiredArgsConstructor
public class JobLaunchService {

	public static final String RUN_TIME_PARAMETER = "run.time";
	public static final String RUN_UUID_PARAMETER = "run.uuid";
	public static final String LOCK_PREFIX = "batch-job:";
	static final String ABANDONED_DESCRIPTION =
			"Marked FAILED by batch-core: still running in the repository when a new run took the job lock (its instance stopped)";

	private final JobCatalog catalog;
	private final JobLauncher jobLauncher;
	private final JobExplorer jobExplorer;
	private final JobRepository jobRepository;
	private final LockingTaskExecutor lockingTaskExecutor;
	private final BatchCoreProperties properties;

	public static String lockName(String jobName) {
		return LOCK_PREFIX + jobName;
	}

	public Optional<JobExecution> run(String jobName) {
		return run(jobName, Map.of());
	}

	public Optional<JobExecution> run(String jobName, Map<String, String> extraParameters) {
		Job job = catalog.getJob(jobName);
		LockConfiguration lock = new LockConfiguration(ClockProvider.now(), lockName(jobName),
				properties.resolveLockAtMostFor(jobName), properties.resolveLockAtLeastFor(jobName));
		TaskResult<JobExecution> result;
		try {
			result = lockingTaskExecutor.executeWithLock(() -> launchLocked(job, extraParameters), lock);
		} catch (RuntimeException | Error e) {
			throw e;
		} catch (Throwable e) {
			throw new JobLaunchException("Could not run job " + jobName, e);
		}
		if (!result.wasExecuted()) {
			log.info("Job {} not started: it is already running (lock '{}' is held)", jobName, lock.getName());
			return Optional.empty();
		}
		return Optional.ofNullable(result.getResult());
	}

	private JobExecution launchLocked(Job job, Map<String, String> extraParameters) {
		abandonStaleExecutions(job.getName());
		JobParameters parameters = buildParameters(job.getName(), extraParameters);
		try {
			return jobLauncher.run(job, parameters);
		} catch (Exception e) {
			throw new JobLaunchException("Could not start job " + job.getName() + " with " + parameters, e);
		}
	}

	private JobParameters buildParameters(String jobName, Map<String, String> extraParameters) {
		Map<String, String> merged = new LinkedHashMap<>(properties.configuredParameters(jobName));
		merged.putAll(extraParameters);
		JobParametersBuilder builder = new JobParametersBuilder();
		merged.forEach(builder::addString);
		builder.addLocalDateTime(RUN_TIME_PARAMETER, LocalDateTime.now());
		// two runs can read the same clock value; this keeps every run a new job instance
		builder.addString(RUN_UUID_PARAMETER, UUID.randomUUID().toString());
		return builder.toJobParameters();
	}

	private void abandonStaleExecutions(String jobName) {
		for (JobExecution stale : jobExplorer.findRunningJobExecutions(jobName)) {
			LocalDateTime now = LocalDateTime.now();
			for (StepExecution step : stale.getStepExecutions()) {
				if (step.getStatus().isRunning()) {
					step.setStatus(BatchStatus.FAILED);
					step.setExitStatus(ExitStatus.FAILED.addExitDescription(ABANDONED_DESCRIPTION));
					step.setEndTime(now);
					jobRepository.update(step);
				}
			}
			stale.setStatus(BatchStatus.FAILED);
			stale.setExitStatus(ExitStatus.FAILED.addExitDescription(ABANDONED_DESCRIPTION));
			stale.setEndTime(now);
			jobRepository.update(stale);
			log.warn("Job {}: execution {} (started {}) was still marked running; marked FAILED",
					jobName, stale.getId(), stale.getStartTime());
		}
	}
}
