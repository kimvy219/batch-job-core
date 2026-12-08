package com.batchjob.core.catalog;

import java.util.List;

import lombok.Getter;

/**
 * Thrown at startup when the {@code batch-core} configuration does not match the job beans. Lists every error.
 */
@Getter
public class InvalidJobConfigurationException extends RuntimeException {

	private final List<String> errors;

	public InvalidJobConfigurationException(List<String> errors) {
		super("Invalid batch job configuration:\n - " + String.join("\n - ", errors));
		this.errors = List.copyOf(errors);
	}
}
