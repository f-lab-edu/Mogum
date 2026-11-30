package com.mogum.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.terms")
public record TermsProperties(String version) {
	public TermsProperties {
		if (version == null || version.isBlank()) {
			throw new IllegalArgumentException("terms version must not be blank");
		}
	}
}
