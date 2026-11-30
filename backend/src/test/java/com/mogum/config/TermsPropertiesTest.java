package com.mogum.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class TermsPropertiesTest {
	private final ApplicationContextRunner applicationContextRunner = new ApplicationContextRunner()
		.withInitializer(new ConfigDataApplicationContextInitializer())
		.withUserConfiguration(PropertiesConfiguration.class);

	@Test
	@DisplayName("약관 버전은 application 설정의 임시 값 draft를 읽는다")
	void readsDraftVersionFromApplicationConfiguration() {
		// when
		applicationContextRunner.run(context -> {
			// then
			assertThat(context).hasNotFailed();
			assertThat(context.getBean(TermsProperties.class).version()).isEqualTo("draft");
		});
	}

	@Test
	@DisplayName("약관 버전은 서버 설정의 값을 그대로 바인딩한다")
	void bindsConfiguredVersion() {
		// given
		var configured = applicationContextRunner.withPropertyValues("app.terms.version=2026-12-01");
		// when
		configured.run(context -> {
			// then
			assertThat(context).hasNotFailed();
			assertThat(context.getBean(TermsProperties.class).version()).isEqualTo("2026-12-01");
		});
	}

	@ParameterizedTest(name = "빈 약관 버전 [{0}]")
	@ValueSource(strings = {"", " ", "\t\n"})
	@DisplayName("약관 버전이 비거나 공백이면 기동을 거부한다")
	void rejectsBlankVersion(String version) {
		// given
		var configured = applicationContextRunner.withPropertyValues("app.terms.version=" + version);
		// when
		configured.run(context -> {
			// then
			assertThat(context).hasFailed();
		});
	}

	@Test
	@DisplayName("약관 버전 설정이 없어도 기동을 거부한다")
	void rejectsMissingVersion() {
		// given
		var unconfigured = new ApplicationContextRunner().withUserConfiguration(PropertiesConfiguration.class);
		// when
		unconfigured.run(context -> {
			// then
			assertThat(context).hasFailed();
		});
	}

	@Configuration(proxyBeanMethods = false)
	@EnableConfigurationProperties(TermsProperties.class)
	// @checkstyle:off — 포매터가 빈 선언과 블록을 한 줄로 유지한다.
	static class PropertiesConfiguration {}
	// @checkstyle:on
}
