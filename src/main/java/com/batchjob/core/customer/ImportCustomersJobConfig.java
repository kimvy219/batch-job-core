package com.batchjob.core.customer;

import javax.sql.DataSource;

import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.database.JdbcBatchItemWriter;
import org.springframework.batch.item.database.builder.JdbcBatchItemWriterBuilder;
import org.springframework.batch.item.file.FlatFileItemReader;
import org.springframework.batch.item.file.FlatFileParseException;
import org.springframework.batch.item.file.builder.FlatFileItemReaderBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ResourceLoader;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Example job: reads customers from a CSV file, validates them and upserts them into {@code sample_customer}.
 * <p>
 * This is all a job needs on top of batch-core: a {@link Job} bean, plus its schedule under
 * {@code batch-core.jobs.importCustomersJob} in application.yml. Scheduling, locking, logging and history cleanup
 * come from the core.
 */
@Configuration
public class ImportCustomersJobConfig {

	public static final String JOB_NAME = "importCustomersJob";
	/** Job parameter: location of the CSV ({@code classpath:...} or {@code file:...}). */
	public static final String INPUT_FILE_PARAMETER = "inputFile";

	@Bean
	Job importCustomersJob(JobRepository jobRepository, Step importCustomersStep) {
		return new JobBuilder(JOB_NAME, jobRepository)
				.start(importCustomersStep)
				.build();
	}

	@Bean
	Step importCustomersStep(JobRepository jobRepository, PlatformTransactionManager transactionManager,
			FlatFileItemReader<Customer> customerReader, JdbcBatchItemWriter<Customer> customerWriter,
			@Value("${sample.import.chunk-size:100}") int chunkSize,
			@Value("${sample.import.skip-limit:10}") int skipLimit) {
		return new StepBuilder("importCustomersStep", jobRepository)
				.<Customer, Customer>chunk(chunkSize, transactionManager)
				.reader(customerReader)
				.processor(new CustomerItemProcessor())
				.writer(customerWriter)
				.faultTolerant()
				.skip(InvalidCustomerException.class)
				.skip(FlatFileParseException.class)
				.skipLimit(skipLimit)
				.build();
	}

	@Bean
	@StepScope
	FlatFileItemReader<Customer> customerReader(ResourceLoader resourceLoader,
			@Value("#{jobParameters['" + INPUT_FILE_PARAMETER + "']}") String inputFile) {
		if (inputFile == null || inputFile.isBlank()) {
			throw new IllegalArgumentException("Job parameter '" + INPUT_FILE_PARAMETER + "' is required");
		}
		return new FlatFileItemReaderBuilder<Customer>()
				.name("customerReader")
				.resource(resourceLoader.getResource(inputFile))
				.encoding("UTF-8")
				.linesToSkip(1)
				.delimited()
				.names("code", "name", "email")
				.targetType(Customer.class)
				.build();
	}

	@Bean
	JdbcBatchItemWriter<Customer> customerWriter(DataSource dataSource) {
		return new JdbcBatchItemWriterBuilder<Customer>()
				.dataSource(dataSource)
				.sql("INSERT INTO sample_customer (code, name, email) VALUES (:code, :name, :email)"
						+ " ON DUPLICATE KEY UPDATE name = VALUES(name), email = VALUES(email), updated_at = CURRENT_TIMESTAMP(3)")
				.beanMapped()
				// an upsert that leaves a row unchanged may report 0 rows; that is not a failure
				.assertUpdates(false)
				.build();
	}
}
