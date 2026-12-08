package com.batchjob.core.catalog;

/**
 * No {@code Job} bean has the requested name.
 */
public class JobNotFoundException extends RuntimeException {

	public JobNotFoundException(String jobName) {
		super("No batch job named '" + jobName + "'");
	}
}
