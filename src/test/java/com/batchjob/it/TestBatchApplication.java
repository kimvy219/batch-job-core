package com.batchjob.it;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.batchjob.core.autoconfigure.BatchCoreAutoConfiguration;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;

/** Minimal application using batch-core, with one job that completes and one that fails. */
@SpringBootApplication
@Import(BatchCoreAutoConfiguration.class)
public class TestBatchApplication {

	/** Value of the {@code greeting} parameter seen by each run of helloJob. */
	public static final List<String> GREETINGS = new CopyOnWriteArrayList<>();

	@Bean
	Job helloJob(JobRepository jobRepository, PlatformTransactionManager transactionManager) {
		return new JobBuilder("helloJob", jobRepository)
				.start(new StepBuilder("helloStep", jobRepository)
						.tasklet((contribution, chunkContext) -> {
							GREETINGS.add(String.valueOf(chunkContext.getStepContext().getJobParameters().get("greeting")));
							return RepeatStatus.FINISHED;
						}, transactionManager)
						.build())
				.build();
	}

	@Bean
	Job failingJob(JobRepository jobRepository, PlatformTransactionManager transactionManager) {
		return new JobBuilder("failingJob", jobRepository)
				.start(new StepBuilder("failingStep", jobRepository)
						.tasklet((contribution, chunkContext) -> {
							throw new IllegalStateException("boom");
						}, transactionManager)
						.build())
				.build();
	}
}
