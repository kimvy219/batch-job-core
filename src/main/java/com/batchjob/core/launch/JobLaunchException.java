package com.batchjob.core.launch;

/**
 * A job could not be started (invalid parameters, repository problem, lock problem).
 * A job that starts and then fails is not an exception: its {@code JobExecution} has status FAILED.
 */
public class JobLaunchException extends RuntimeException {

	public JobLaunchException(String message, Throwable cause) {
		super(message, cause);
	}
}
