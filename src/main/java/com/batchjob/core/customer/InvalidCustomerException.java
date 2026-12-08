package com.batchjob.core.customer;

/** A CSV line with invalid data. The step skips it (up to the skip limit) instead of failing. */
public class InvalidCustomerException extends RuntimeException {

	public InvalidCustomerException(String message) {
		super(message);
	}
}
