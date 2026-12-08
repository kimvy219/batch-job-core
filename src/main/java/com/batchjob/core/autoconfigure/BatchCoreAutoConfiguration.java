package com.batchjob.core.autoconfigure;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

import javax.sql.DataSource;

import com.batchjob.core.catalog.JobCatalog;
import com.batchjob.core.config.BatchCoreProperties;
import com.batchjob.core.history.BatchHistoryCleanup;
import com.batchjob.core.launch.JobLaunchService;
import com.batchjob.core.listener.CoreListenerPostProcessor;
import com.batchjob.core.schedule.JobScheduleRegistrar;
import net.javacrumbs.shedlock.core.DefaultLockingTaskExecutor;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.LockingTaskExecutor;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.support.KeepAliveLockProvider;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Wires the batch core on top of Spring Boot's batch auto-configuration. Found by the component scan of
 * {@code com.batchjob.core.BatchJobApplication}. Do not use {@code @EnableBatchProcessing} or extend
 * {@code DefaultBatchConfiguration}, which switch Boot's batch auto-configuration off.
 */
@Configuration
@ConditionalOnProperty(prefix = "batch-core", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(BatchCoreProperties.class)
public class BatchCoreAutoConfiguration {

	@Bean
	static CoreListenerPostProcessor batchCoreListenerPostProcessor() {
		return new CoreListenerPostProcessor();
	}

	@Bean(name = "batchCoreTaskScheduler")
	ThreadPoolTaskScheduler batchCoreTaskScheduler(BatchCoreProperties properties) {
		ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
		scheduler.setPoolSize(properties.getScheduling().getPoolSize());
		scheduler.setThreadNamePrefix("batch-job-");
		scheduler.setWaitForTasksToCompleteOnShutdown(true);
		scheduler.setAwaitTerminationMillis(properties.getScheduling().getShutdownTimeout().toMillis());
		scheduler.setErrorHandler(t -> org.slf4j.LoggerFactory.getLogger(JobScheduleRegistrar.class)
				.error("Unexpected error in a scheduled batch task", t));
		return scheduler;
	}

	@Bean(name = "batchCoreLockKeepAliveExecutor", destroyMethod = "shutdownNow")
	ScheduledExecutorService batchCoreLockKeepAliveExecutor() {
		return Executors.newSingleThreadScheduledExecutor(runnable -> {
			Thread thread = new Thread(runnable, "batch-lock-keepalive");
			thread.setDaemon(true);
			return thread;
		});
	}

	/** Cluster lock on the database (ShedLock), extended automatically while the job runs. */
	@Bean
	@ConditionalOnMissingBean
	LockProvider batchCoreLockProvider(DataSource dataSource, BatchCoreProperties properties,
			ScheduledExecutorService batchCoreLockKeepAliveExecutor) {
		JdbcTemplateLockProvider jdbcProvider = new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
				.withJdbcTemplate(new JdbcTemplate(dataSource))
				.withTableName(properties.getLock().getTableName())
				.usingDbTime()
				.build());
		return new KeepAliveLockProvider(jdbcProvider, batchCoreLockKeepAliveExecutor);
	}

	@Bean
	@ConditionalOnMissingBean
	LockingTaskExecutor batchCoreLockingTaskExecutor(LockProvider lockProvider) {
		return new DefaultLockingTaskExecutor(lockProvider);
	}

	@Bean
	JobCatalog jobCatalog(ObjectProvider<Job> jobs, BatchCoreProperties properties) {
		return new JobCatalog(jobs, properties);
	}

	@Bean
	JobLaunchService jobLaunchService(JobCatalog catalog, JobLauncher jobLauncher, JobExplorer jobExplorer,
			JobRepository jobRepository, LockingTaskExecutor lockingTaskExecutor, BatchCoreProperties properties) {
		return new JobLaunchService(catalog, jobLauncher, jobExplorer, jobRepository, lockingTaskExecutor, properties);
	}

	@Bean
	BatchHistoryCleanup batchHistoryCleanup(DataSource dataSource, PlatformTransactionManager transactionManager,
			LockingTaskExecutor lockingTaskExecutor, BatchCoreProperties properties, Environment environment) {
		return new BatchHistoryCleanup(new JdbcTemplate(dataSource), new TransactionTemplate(transactionManager),
				lockingTaskExecutor, properties, environment.getProperty("spring.batch.jdbc.table-prefix", "BATCH_"));
	}

	@Bean
	JobScheduleRegistrar jobScheduleRegistrar(BatchCoreProperties properties, JobCatalog catalog,
			JobLaunchService jobLaunchService, BatchHistoryCleanup batchHistoryCleanup,
			ThreadPoolTaskScheduler batchCoreTaskScheduler) {
		return new JobScheduleRegistrar(properties, catalog, jobLaunchService, batchHistoryCleanup, batchCoreTaskScheduler);
	}
}
