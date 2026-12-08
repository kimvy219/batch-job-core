package com.batchjob.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;

import com.batchjob.core.catalog.JobNotFoundException;
import com.batchjob.core.history.BatchHistoryCleanup;
import com.batchjob.core.launch.JobLaunchService;
import net.javacrumbs.shedlock.core.ClockProvider;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.SimpleLock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;

// own config file, so the application's application.yml (and its MySQL) is never loaded here
@SpringBootTest(classes = TestBatchApplication.class, args = {"--spring.config.name=batch-core-test",
		"--spring.datasource.url=jdbc:h2:mem:batchcore;MODE=MySQL;DB_CLOSE_DELAY=-1"})
@ExtendWith(OutputCaptureExtension.class)
class BatchCoreIntegrationTest {

	@Autowired
	JobLaunchService launchService;

	@Autowired
	JobExplorer jobExplorer;

	@Autowired
	JobRepository jobRepository;

	@Autowired
	LockProvider lockProvider;

	@Autowired
	BatchHistoryCleanup historyCleanup;

	@Autowired
	JdbcTemplate jdbcTemplate;

	@BeforeEach
	void reset() {
		TestBatchApplication.GREETINGS.clear();
	}

	@Test
	void runsJobWithConfiguredParametersAndLogsTheResult(CapturedOutput output) {
		JobExecution execution = launchService.run("helloJob").orElseThrow();

		assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
		assertThat(execution.getJobParameters().getString("greeting")).isEqualTo("hello");
		assertThat(execution.getJobParameters().getLocalDateTime(JobLaunchService.RUN_TIME_PARAMETER)).isNotNull();
		assertThat(TestBatchApplication.GREETINGS).containsExactly("hello");
		assertThat(output).contains("Job helloJob started").contains("Job helloJob step helloStep: COMPLETED")
				.contains("Job helloJob finished: execution " + execution.getId() + ", status COMPLETED");
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM shedlock WHERE name = ?", Integer.class,
				JobLaunchService.lockName("helloJob"))).isEqualTo(1);
	}

	@Test
	void everyRunIsANewInstanceAndExtraParametersOverrideConfiguredOnes() {
		JobExecution first = launchService.run("helloJob").orElseThrow();
		JobExecution second = launchService.run("helloJob", Map.of("greeting", "xin chao")).orElseThrow();

		assertThat(second.getJobInstance().getId()).isNotEqualTo(first.getJobInstance().getId());
		assertThat(TestBatchApplication.GREETINGS).containsExactly("hello", "xin chao");
	}

	@Test
	void backToBackRunsNeverCollide() {
		// fast enough that several runs read the same clock value
		for (int i = 0; i < 300; i++) {
			assertThat(launchService.run("helloJob")).isPresent();
		}
	}

	@Test
	void failingJobReturnsFailedExecution(CapturedOutput output) {
		JobExecution execution = launchService.run("failingJob").orElseThrow();

		assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
		assertThat(output).contains("Job failingJob finished").contains("status FAILED").contains("boom");
	}

	@Test
	void doesNotRunWhileTheLockIsHeldElsewhere() {
		Optional<SimpleLock> lock = lockProvider.lock(new LockConfiguration(ClockProvider.now(),
				JobLaunchService.lockName("helloJob"), Duration.ofMinutes(1), Duration.ZERO));
		assertThat(lock).isPresent();
		try {
			assertThat(launchService.run("helloJob")).isEmpty();
			assertThat(TestBatchApplication.GREETINGS).isEmpty();
		} finally {
			lock.get().unlock();
		}
		assertThat(launchService.run("helloJob")).isPresent();
	}

	@Test
	void marksExecutionsLeftRunningByADeadInstanceAsFailed() throws Exception {
		JobExecution stale = jobRepository.createJobExecution("helloJob",
				new JobParametersBuilder().addString("greeting", "stale").toJobParameters());
		stale.setStatus(BatchStatus.STARTED);
		stale.setStartTime(LocalDateTime.now().minusHours(2));
		jobRepository.update(stale);
		StepExecution staleStep = stale.createStepExecution("helloStep");
		staleStep.setStatus(BatchStatus.STARTED);
		jobRepository.add(staleStep);

		JobExecution execution = launchService.run("helloJob").orElseThrow();

		assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
		JobExecution reloaded = jobExplorer.getJobExecution(stale.getId());
		assertThat(reloaded.getStatus()).isEqualTo(BatchStatus.FAILED);
		assertThat(reloaded.getEndTime()).isNotNull();
		assertThat(reloaded.getExitStatus().getExitDescription()).contains("Marked FAILED by batch-core");
		assertThat(reloaded.getStepExecutions()).singleElement()
				.satisfies(step -> assertThat(step.getStatus()).isEqualTo(BatchStatus.FAILED));
		assertThat(jobExplorer.findRunningJobExecutions("helloJob")).isEmpty();
	}

	@Test
	void historyCleanupDeletesOnlyOldFinishedExecutions() {
		JobExecution old = launchService.run("helloJob").orElseThrow();
		JobExecution recent = launchService.run("helloJob").orElseThrow();
		jdbcTemplate.update("UPDATE BATCH_JOB_EXECUTION SET CREATE_TIME = ? WHERE JOB_EXECUTION_ID = ?",
				LocalDateTime.now().minusDays(200), old.getId());

		int deleted = historyCleanup.purgeOlderThan(LocalDateTime.now().minusDays(90));

		assertThat(deleted).isGreaterThanOrEqualTo(1);
		assertThat(jobExplorer.getJobExecution(old.getId())).isNull();
		assertThat(jobExplorer.getJobInstance(old.getJobInstance().getId())).isNull();
		assertThat(jobExplorer.getJobExecution(recent.getId())).isNotNull();
	}

	@Test
	void unknownJobIsRejected() {
		assertThatThrownBy(() -> launchService.run("noSuchJob")).isInstanceOf(JobNotFoundException.class);
	}
}
