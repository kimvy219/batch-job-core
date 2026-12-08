package com.batchjob.core.customer;

import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.batch.item.ItemProcessor;
import org.springframework.util.StringUtils;

/** Normalizes a customer (trim, upper-case code, lower-case email) and rejects invalid ones. */
public class CustomerItemProcessor implements ItemProcessor<Customer, Customer> {

	private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

	@Override
	public Customer process(Customer item) {
		String code = trim(item.getCode());
		String name = trim(item.getName());
		String email = trim(item.getEmail());
		if (!StringUtils.hasText(code)) {
			throw new InvalidCustomerException("Customer without code: " + item);
		}
		if (!StringUtils.hasText(name)) {
			throw new InvalidCustomerException("Customer " + code + " has no name");
		}
		if (email == null || !EMAIL.matcher(email).matches()) {
			throw new InvalidCustomerException("Customer " + code + " has an invalid email: " + email);
		}
		Customer result = new Customer();
		result.setCode(code.toUpperCase(Locale.ROOT));
		result.setName(name);
		result.setEmail(email.toLowerCase(Locale.ROOT));
		return result;
	}

	private static String trim(String value) {
		return value == null ? null : value.trim();
	}
}
