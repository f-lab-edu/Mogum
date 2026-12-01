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

class CreditPropertiesTest {
	@Test
	@DisplayName("서비스 월 상한은 application 설정에서 임시 값 10000을 읽는다")
	void readsTemporaryServiceMonthlyLimit() {
		// when
		applicationContextRunner.run(context -> {
			// then
			assertThat(context).hasNotFailed();
			assertThat(context.getBean(CreditProperties.class).serviceMonthlyLimit()).isEqualTo(10000);
		});
	}

	@Test
	@DisplayName("서비스 월 상한 설정을 바꾸면 바인딩 값도 바뀐다")
	void bindsConfiguredServiceMonthlyLimit() {
		// given
		var configured = applicationContextRunner.withPropertyValues("app.credit.service-monthly-limit=37");
		// when
		configured.run(context -> {
			// then
			assertThat(context).hasNotFailed();
			assertThat(context.getBean(CreditProperties.class).serviceMonthlyLimit()).isEqualTo(37);
		});
	}

	@ParameterizedTest(name = "월 상한 {0}")
	@ValueSource(ints = {0, -1})
	@DisplayName("서비스 월 상한이 0이나 음수면 기동을 거부한다")
	void rejectsNonPositiveServiceMonthlyLimit(int limit) {
		// given
		var configured = applicationContextRunner.withPropertyValues("app.credit.service-monthly-limit=" + limit);
		// when
		configured.run(context -> {
			// then
			assertThat(context).hasFailed();
		});
	}

	@Test
	@DisplayName("종류별 크레딧은 각각의 설정 키에서 임시 값 1을 읽는다")
	void readsTemporaryJobAmounts() {
		// when
		applicationContextRunner.run(context -> {
			// then
			var credit = context.getBean(CreditProperties.class);
			assertThat(credit.newCourse()).isEqualTo(1);
			assertThat(credit.newRoadmap()).isEqualTo(1);
			assertThat(credit.planRoadmapCourse()).isEqualTo(1);
			assertThat(credit.replanCourse()).isEqualTo(1);
			assertThat(credit.replanRoadmap()).isEqualTo(1);
			assertThat(credit.material()).isEqualTo(1);
		});
	}

	@Test
	@DisplayName("종류별 크레딧은 서로 다른 설정 값을 각각 바인딩한다")
	void bindsEachJobAmount() {
		// given
		var configured = applicationContextRunner.withPropertyValues(
			"app.credit.new-course=2", "app.credit.new-roadmap=3",
			"app.credit.plan-roadmap-course=4", "app.credit.replan-course=5", "app.credit.replan-roadmap=6",
			"app.credit.material=7");

		// when
		configured.run(context -> {
			// then
			var credit = context.getBean(CreditProperties.class);
			assertThat(credit.newCourse()).isEqualTo(2);
			assertThat(credit.newRoadmap()).isEqualTo(3);
			assertThat(credit.planRoadmapCourse()).isEqualTo(4);
			assertThat(credit.replanCourse()).isEqualTo(5);
			assertThat(credit.replanRoadmap()).isEqualTo(6);
			assertThat(credit.material()).isEqualTo(7);
		});
	}

	private final ApplicationContextRunner applicationContextRunner = new ApplicationContextRunner()
		.withInitializer(new ConfigDataApplicationContextInitializer())
		.withUserConfiguration(PropertiesConfiguration.class);

	@Test
	@DisplayName("한 주 몫은 application 설정의 단일 키에서 임시 값 25를 읽는다")
	void readsWeeklyAmountFromApplicationConfiguration() {
		// when
		applicationContextRunner.run(context -> {
			// then
			assertThat(context).hasNotFailed();
			assertThat(context.getBean(CreditProperties.class).weeklyAmount())
				.isEqualTo(context.getEnvironment().getRequiredProperty("app.credit.weekly-amount", Integer.class))
				.isEqualTo(25);
		});
	}

	@Test
	@DisplayName("한 주 몫 설정을 바꾸면 바인딩 값도 바뀐다")
	void bindsConfiguredWeeklyAmount() {
		// given
		var configured = applicationContextRunner.withPropertyValues("app.credit.weekly-amount=37");

		// when
		configured.run(context -> {
			// then
			assertThat(context.getBean(CreditProperties.class).weeklyAmount()).isEqualTo(37);
		});
	}

	@Configuration(proxyBeanMethods = false)
	@EnableConfigurationProperties(CreditProperties.class)
	// @checkstyle:off — 포매터가 빈 선언과 블록을 한 줄로 유지한다.
	static class PropertiesConfiguration {}
	// @checkstyle:on
}
