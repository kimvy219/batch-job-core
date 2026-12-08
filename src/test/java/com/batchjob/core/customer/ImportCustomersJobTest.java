package com.batchjob.core.customer;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import com.batchjob.core.launch.JobLaunchService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.item.Chunk;
import org.springframework.batch.item.database.JdbcBatchItemWriter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
class ImportCustomersJobTest {

	@Autowired
	JobLaunchService launchService;

	@Autowired
	JdbcTemplate jdbcTemplate;

	@Autowired
	JdbcBatchItemWriter<Customer> customerWriter;

	@Autowired
	PlatformTransactionManager transactionManager;

	@BeforeEach
	void clean() {
		jdbcTemplate.update("DELETE FROM sample_customer");
	}

	@Test
	void importsValidCustomersAndSkipsInvalidOnes() {
		JobExecution execution = launchService.run(ImportCustomersJobConfig.JOB_NAME).orElseThrow();

		assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
		StepExecution step = execution.getStepExecutions().iterator().next();
		assertThat(step.getReadCount()).isEqualTo(8);
		assertThat(step.getWriteCount()).isEqualTo(6);
		assertThat(step.getProcessSkipCount()).isEqualTo(2);
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sample_customer", Integer.class)).isEqualTo(6);
		assertThat(jdbcTemplate.queryForObject("SELECT email FROM sample_customer WHERE code = 'C002'", String.class))
				.isEqualTo("bob@example.com");
	}

	@Test
	void rerunUpdatesExistingRowsInsteadOfFailing() {
		launchService.run(ImportCustomersJobConfig.JOB_NAME).orElseThrow();
		JobExecution second = launchService.run(ImportCustomersJobConfig.JOB_NAME).orElseThrow();

		assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sample_customer", Integer.class)).isEqualTo(6);
	}

	@Test
	void writingAnUnchangedRowIsNotAnError() {
		Customer customer = new Customer();
		customer.setCode("C001");
		customer.setName("Alice");
		customer.setEmail("alice@example.com");

		// one transaction keeps CURRENT_TIMESTAMP constant on H2, so the second upsert changes nothing
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			try {
				customerWriter.write(Chunk.of(customer));
				customerWriter.write(Chunk.of(customer));
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
		});

		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sample_customer", Integer.class)).isEqualTo(1);
	}

	@Test
	void missingInputFileFailsTheJob() {
		JobExecution execution = launchService.run(ImportCustomersJobConfig.JOB_NAME,
				Map.of(ImportCustomersJobConfig.INPUT_FILE_PARAMETER, "classpath:sample/does-not-exist.csv")).orElseThrow();

		assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
	}
}
