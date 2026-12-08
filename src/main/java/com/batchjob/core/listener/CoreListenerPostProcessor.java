package com.batchjob.core.listener;

import org.springframework.batch.core.job.AbstractJob;
import org.springframework.beans.factory.config.BeanPostProcessor;

/**
 * Adds the core listeners to every job bean, so job authors get logging without registering anything.
 */
public class CoreListenerPostProcessor implements BeanPostProcessor {

	private final JobLoggingListener jobLoggingListener = new JobLoggingListener();

	@Override
	public Object postProcessAfterInitialization(Object bean, String beanName) {
		if (bean instanceof AbstractJob job) {
			job.registerJobExecutionListener(jobLoggingListener);
		}
		return bean;
	}
}
