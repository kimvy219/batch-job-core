package com.batchjob.core.customer;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

/** One line of the customer CSV, and one row of {@code sample_customer}. */
@Getter
@Setter
@NoArgsConstructor
@ToString
public class Customer {

	private String code;
	private String name;
	private String email;
}
