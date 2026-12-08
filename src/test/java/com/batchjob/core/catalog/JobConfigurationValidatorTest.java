package com.batchjob.core.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;

import com.batchjob.core.config.BatchCoreProperties;
import com.batchjob.core.config.BatchCoreProperties.JobSchedule;
import org.junit.jupiter.api.Test;

class JobConfigurationValidatorTest {

	@Test
	void validConfigurationHasNoErrors() {
		BatchCoreProperties properties = new BatchCoreProperties();
		properties.getJobs().put("helloJob", schedule("0 0 1 * * *"));

		assertThat(JobConfigurationValidator.validate(properties, List.of("helloJob", "otherJob"))).isEmpty();
	}

	@Test
	void reportsEveryErrorAtOnce() {
		BatchCoreProperties properties = new BatchCoreProperties();
		properties.getScheduling().setDefaultZone("Mars/Base");
		properties.getScheduling().setPoolSize(0);
		properties.getJobs().put("unknownJob", schedule("0 0 1 * * *"));
		JobSchedule badCron = schedule("every day");
		badCron.setZone("Nowhere/City");
		properties.getJobs().put("helloJob", badCron);
		JobSchedule noCron = schedule(null);
		noCron.setLockAtMostFor(Duration.ofSeconds(5));
		noCron.setLockAtLeastFor(Duration.ofSeconds(30));
		properties.getJobs().put("otherJob", noCron);
		properties.getHistory().setRetentionDays(0);

		List<String> errors = JobConfigurationValidator.validate(properties,
				List.of("helloJob", "otherJob", "otherJob", "x".repeat(60)));

		assertThat(errors).hasSize(10);
		assertThat(errors).anySatisfy(e -> assertThat(e).contains("More than one Job bean is named 'otherJob'"));
		assertThat(errors).anySatisfy(e -> assertThat(e).contains("is too long"));
		assertThat(errors).anySatisfy(e -> assertThat(e).contains("default-zone 'Mars/Base'"));
		assertThat(errors).anySatisfy(e -> assertThat(e).contains("pool-size"));
		assertThat(errors).anySatisfy(e -> assertThat(e).contains("batch-core.jobs.unknownJob.: no Job bean named 'unknownJob'"));
		assertThat(errors).anySatisfy(e -> assertThat(e).contains("batch-core.jobs.helloJob.cron 'every day'"));
		assertThat(errors).anySatisfy(e -> assertThat(e).contains("batch-core.jobs.helloJob.zone 'Nowhere/City'"));
		assertThat(errors).anySatisfy(e -> assertThat(e).contains("batch-core.jobs.otherJob.cron is required"));
		assertThat(errors).anySatisfy(e -> assertThat(e).contains("lock-at-least-for (PT30S) must not exceed"));
		assertThat(errors).anySatisfy(e -> assertThat(e).contains("retention-days"));
	}

	@Test
	void disabledJobNeedsNoCron() {
		BatchCoreProperties properties = new BatchCoreProperties();
		JobSchedule disabled = schedule(null);
		disabled.setEnabled(false);
		properties.getJobs().put("helloJob", disabled);

		assertThat(JobConfigurationValidator.validate(properties, List.of("helloJob"))).isEmpty();
	}

	private static JobSchedule schedule(String cron) {
		JobSchedule schedule = new JobSchedule();
		schedule.setCron(cron);
		return schedule;
	}
}
