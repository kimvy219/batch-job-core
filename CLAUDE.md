# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Overview

Company-neutral Spring Batch application, one Maven module (groupId `com.batchjob`, no company names in packages, properties or tables). Shared code under `com.batchjob.core` provides cron scheduling per job, a MySQL cluster lock per job (ShedLock), job logging, stale-execution recovery, metadata cleanup and the Liquibase schema; `com.batchjob.core.customer` is an example job (CSV → `sample_customer`). It is not a reusable library. README.md has the user-facing description and configuration reference.

## Build and test

JDK 21 is required; set `JAVA_HOME` only if `java -version` shows something else. Use `mvnw.cmd` (the bash `mvnw` can fail to download Maven); in Git Bash call it as `./mvnw.cmd`.

```powershell
.\mvnw.cmd verify                                     # all tests
.\mvnw.cmd test "-Dtest=JobConfigurationValidatorTest"
```

Tests need no external services: H2 `MODE=MySQL` with the same Liquibase changelog as production. Tests set `batch-core.scheduling.enabled=false` and `batch-core.lock.default-lock-at-least-for=0s` and start jobs through `JobLaunchService.run`.

Two test setups share one classpath and must stay apart: the application tests use `application.yml` plus `application-test.yml`; the core integration test lives in `com.batchjob.it` (outside the application's component scan) and loads `batch-core-test.yml` instead. Never add `src/test/resources/application.yml` (it would hide the main one).

## Architecture (package `com.batchjob.core`)

- **Wiring:** `autoconfigure/BatchCoreAutoConfiguration` is a plain `@Configuration` found by `BatchJobApplication`'s component scan (no `META-INF` registration). It uses Boot's batch auto-configuration, so do not use `@EnableBatchProcessing` / `DefaultBatchConfiguration`. `application.yml` must keep `spring.batch.job.enabled=false` and `spring.batch.jdbc.initialize-schema=never`.
- **Config:** `BatchCoreProperties` (`batch-core.*`) keeps crons and zones as strings; `JobConfigurationValidator` checks everything together and `JobCatalog` (InitializingBean) throws `InvalidJobConfigurationException` listing all errors at startup. Jobs are keyed by `Job#getName()`, not bean name.
- **Run:** `JobLaunchService.run(name[, extraParams])` takes the lock `batch-job:<name>` via `LockingTaskExecutor`; inside the lock it marks executions of that job still running in the repository as FAILED (they can only belong to a dead instance), builds parameters (configured + extra + `run.time` + a random `run.uuid` that makes each run unique) and runs synchronously with Boot's `JobLauncher`. Returns empty if the lock is held. A failing job is a FAILED execution, not an exception.
- **Schedule:** `JobScheduleRegistrar` (ApplicationRunner) schedules a `CronTrigger` per enabled job on `batchCoreTaskScheduler`; every instance schedules every job and the lock decides who runs. Lock provider is `JdbcTemplateLockProvider.usingDbTime()` wrapped in `KeepAliveLockProvider`, so `lock-at-most-for` bounds crash recovery, not job duration.
- **Listeners:** `CoreListenerPostProcessor` adds `JobLoggingListener` to every `AbstractJob` bean (per-step counts logged in `afterJob`).
- **History:** `BatchHistoryCleanup` deletes finished executions older than the retention in FK order, then orphan instances; uses `spring.batch.jdbc.table-prefix`.
- **Schema:** `db/changelog/batch-core/batch-core-changelog.yaml` (included first by `db.changelog-master.yaml`): `001-spring-batch-tables.sql` (spring-batch-core 5.2 `schema-mysql.sql`, `IF NOT EXISTS`, distinct sequence-table constraint names for H2), `002-job-lock.sql` (`shedlock`), `003-h2-sequences.sql` (`dbms:h2` only: Spring Batch uses real sequences when it detects H2). New schema changes go in a new numbered file; never edit an applied changeset. Existing changeset ids (`author:id`) and changelog file paths must not change, even where they still say `batch-sample-job` or `batch-core`; Liquibase would run them again on existing databases.

## Conventions

- Avoid Java `record`s (team preference); use Lombok (`@Getter @Setter` for config classes, `@RequiredArgsConstructor` for services).
- No secrets in tracked files. The database password is `db.password` in the git-ignored root `application-secret.yml` (imported by `application.yml`; env var `DB_PASSWORD` also works), so run the app from the project root. Tests do not need the file. Never log or quote credentials.
- Shared beans are created in `BatchCoreAutoConfiguration`, not annotated `@Component`; job classes are `@Configuration` and found by component scan.
