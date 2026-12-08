package com.batchjob.core.catalog;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.batchjob.core.config.BatchCoreProperties;
import com.batchjob.core.config.BatchCoreProperties.JobSchedule;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.Job;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.ObjectProvider;

/**
 * All {@link Job} beans of the application, by {@code Job#getName()}, with their schedule.
 * Validates the configuration when the context starts and fails startup with
 * {@link InvalidJobConfigurationException} if anything is wrong.
 */
@Slf4j
@RequiredArgsConstructor
public class JobCatalog implements InitializingBean {

	private final ObjectProvider<Job> jobProvider;
	private final BatchCoreProperties properties;

	@Getter
    private Map<String, Job> jobs = Map.of();

	@Override
	public void afterPropertiesSet() {
		List<Job> beans = jobProvider.orderedStream().toList();
		List<String> errors = JobConfigurationValidator.validate(properties,
				beans.stream().map(Job::getName).toList());
		if (!errors.isEmpty()) {
			throw new InvalidJobConfigurationException(errors);
		}
		Map<String, Job> byName = new LinkedHashMap<>();
		beans.forEach(job -> byName.put(job.getName(), job));
		this.jobs = Collections.unmodifiableMap(byName);
		log.info("Batch jobs: {} (scheduled: {})", jobs.keySet(), scheduledJobs().keySet());
	}

	public Job getJob(String jobName) {
		Job job = jobs.get(jobName);
		if (job == null) {
			throw new JobNotFoundException(jobName);
		}
		return job;
	}

    /** Enabled schedules, in configuration order. */
	public Map<String, JobSchedule> scheduledJobs() {
		Map<String, JobSchedule> scheduled = new LinkedHashMap<>();
		properties.getJobs().forEach((name, schedule) -> {
			if (schedule.isEnabled()) {
				scheduled.put(name, schedule);
			}
		});
		return scheduled;
	}
}
