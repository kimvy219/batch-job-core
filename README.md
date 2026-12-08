# batch-job-core

Core for batch jobs on **Java 21, Spring Boot 3.5, Spring Batch 5 and MySQL**.
One Spring Boot application. A job is only business logic (a Spring Batch `Job` bean: reader / processor / writer or
tasklet); the shared code provides:

| Feature | How |
|---|---|
| Cron scheduling | `batch-core.jobs.<jobName>.cron` in YAML, one trigger per job |
| Runs on one instance only | Cluster lock per job in MySQL (ShedLock table `shedlock`), extended automatically while the job runs |
| Run history, restart data | Spring Batch metadata tables (`BATCH_*`) in MySQL, created by Liquibase |
| Recovery after a crash | Executions left `STARTED` by a dead instance are marked `FAILED` by the next run |
| Logging | Start / end of every job with per-step read, write, skip, commit counts and duration |
| History cleanup | Finished executions older than `retention-days` are deleted on a cron |
| Config check at startup | All errors (unknown job, bad cron, bad zone, lock durations) reported in one exception |

## Layout

```
src/main/java/com/batchjob/core/
  BatchJobApplication   the application
  customer/             example job: imports customers from CSV into MySQL
  autoconfigure/        wiring of the shared code (a plain @Configuration)
  catalog/ config/ history/ launch/ listener/ schedule/
```

It is not a library: add jobs to this project.

## Requirements

- Java 21, Maven 3.9 (wrapper included: `mvnw.cmd` / `mvnw`)
- MySQL 8 (tests use H2 in MySQL mode, no database needed)

```powershell
$env:JAVA_HOME = 'C:\path\to\jdk-21'
.\mvnw.cmd verify
```

## Creating a new job

1. **Package** – add a package under `com.batchjob.core` (like `customer/`), so component scan finds it.

2. **Job bean** – plain Spring Batch, in a `@Configuration` class. Do **not** use `@EnableBatchProcessing` or extend
   `DefaultBatchConfiguration` (they turn off Spring Boot's batch auto-configuration).

   ```java
   @Bean
   Job myJob(JobRepository jobRepository, Step myStep) {
       return new JobBuilder("myJob", jobRepository).start(myStep).build();
   }
   ```

3. **Schedule** in `application.yml`:

   ```yaml
   batch-core:
     jobs:
       myJob:
         cron: "0 0 2 * * *"        # second minute hour day month weekday
         zone: Asia/Ho_Chi_Minh     # optional
         parameters:                # optional, String job parameters for every run
           inputDir: /data/in
   ```

4. **Database schema** – add a numbered file under `db/changelog/changes/` and include it in
   `db.changelog-master.yaml`:

   ```yaml
     - include:
         file: db/changelog/changes/101-my-table.sql
   ```

5. **Run it on demand** (tests, an admin endpoint, a CLI runner) through `JobLaunchService`, which takes the same lock:

   ```java
   Optional<JobExecution> execution = jobLaunchService.run("myJob", Map.of("inputDir", "/tmp/in"));
   // empty => the job is already running on this or another instance
   ```

See the `customer` package for a complete chunk-oriented job (CSV reader, validating processor, JDBC upsert writer,
skip policy) and its test.

## Configuration reference

| Property | Default | Meaning |
|---|---|---|
| `batch-core.enabled` | `true` | Switch the core off |
| `batch-core.scheduling.enabled` | `true` | Register cron triggers (set `false` in tests) |
| `batch-core.scheduling.pool-size` | `4` | Jobs that can run at the same time in one instance |
| `batch-core.scheduling.default-zone` | JVM zone | Zone for crons without their own |
| `batch-core.scheduling.shutdown-timeout` | `30s` | Wait for running jobs on shutdown |
| `batch-core.lock.table-name` | `shedlock` | Lock table |
| `batch-core.lock.default-lock-at-most-for` | `10m` | How long a crashed instance can block a job (the lock is extended while the job runs, so this does not limit job duration) |
| `batch-core.lock.default-lock-at-least-for` | `10s` | Minimum lock time, so another instance firing a moment later does not run the job again |
| `batch-core.jobs.<name>.enabled` | `true` | `false` keeps the config but removes the trigger |
| `batch-core.jobs.<name>.cron` | – | Required when enabled |
| `batch-core.jobs.<name>.zone` | default zone | |
| `batch-core.jobs.<name>.lock-at-most-for` / `lock-at-least-for` | lock defaults | Per-job override |
| `batch-core.jobs.<name>.parameters.*` | – | String job parameters |
| `batch-core.history.enabled` | `true` | Delete old metadata |
| `batch-core.history.retention-days` | `90` | |
| `batch-core.history.cron` / `zone` | `0 30 2 * * *` | |

`application.yml` must keep `spring.batch.job.enabled=false` and `spring.batch.jdbc.initialize-schema=never`. Without the
first, Spring Boot runs jobs at startup without the cluster lock; the second leaves the schema to Liquibase.

Every run gets a `run.time` parameter and a random `run.uuid`, so each run is a new job instance. A failed run is not restarted
automatically; the next cron run starts fresh.

## Running against MySQL

The datasource URL and username are in `src/main/resources/application.yml`. The password is not: put it in
`application-secret.yml` in the project root (git-ignored, never packaged into the jar), or set the environment
variable `DB_PASSWORD`.

```yaml
db:
  password: your-password
```

Start the application from the project root so that file is found; without a password the database login fails.

```powershell
.\mvnw.cmd package -DskipTests
java -jar target\batch-job-core-0.1.0-SNAPSHOT.jar
```

To use the MySQL of `docker-compose.yml` instead, run `docker compose up -d` and set
`SPRING_DATASOURCE_USERNAME` and `SPRING_DATASOURCE_PASSWORD` to `batch` before starting.

`CUSTOMER_FILE` sets the input file (default the bundled sample CSV). The example job runs every 5 minutes; results
are in `BATCH_JOB_EXECUTION`, `BATCH_STEP_EXECUTION` and `sample_customer`.
