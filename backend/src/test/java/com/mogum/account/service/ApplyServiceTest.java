package com.mogum.account.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import com.mogum.account.domain.CreditEntryType;
import com.mogum.account.domain.UserFixtures;
import com.mogum.account.domain.UserStatus;
import com.mogum.account.repository.FakeCreditEntryRepository;
import com.mogum.account.repository.FakeUserRepository;
import com.mogum.auth.AccountPrincipal;
import com.mogum.config.CreditProperties;
import com.mogum.config.TermsProperties;

class ApplyServiceTest {
	private final Clock clock = Clock.fixed(Instant.parse("2026-11-30T18:59:00Z"), ZoneOffset.UTC);
	private final ApplicationContextRunner applicationContextRunner = new ApplicationContextRunner()
		.withInitializer(new ConfigDataApplicationContextInitializer())
		.withUserConfiguration(PropertiesConfiguration.class);

	@ParameterizedTest(name = "가입 시각 {0} → 다음 채움 {1}")
	@CsvSource({"2026-11-30T18:59:00Z,2026-12-06T19:00:00Z",
		"2026-11-30T19:00:00Z,2026-12-07T19:00:00Z"})
	@DisplayName("처음 오는 신원은 가입 상태와 한 주 몫 및 다음 채움과 약관 동의를 함께 만든다")
	void createsActiveUserAndInitialRefill(String time, String expected) {
		var clock = Clock.fixed(Instant.parse(time), ZoneOffset.UTC);
		applicationContextRunner.withPropertyValues("app.credit.weekly-amount=37", "app.terms.version=test-v2")
			.run(context -> {
				// given
				var credit = context.getBean(CreditProperties.class);
				var users = new FakeUserRepository();
				var entries = new FakeCreditEntryRepository();
				var service = new ApplyService(users, entries, credit, context.getBean(TermsProperties.class), clock);
				var identity = new AccountPrincipal.NotApplied("google", "new-sub", "new@example.com", "구글 이름");

				// when
				var result = service.apply(identity);

				// then
				assertThat(users.count()).isEqualTo(1);

				var user = users.findById(result.userId()).orElseThrow();
				assertThat(user.getProvider()).isEqualTo(identity.provider());
				assertThat(user.getSubject()).isEqualTo(identity.subject());
				assertThat(user.getEmail()).isEqualTo(identity.email());
				assertThat(user.getName()).isEqualTo(identity.name());
				assertThat(user.getStatus()).isEqualTo(UserStatus.ACTIVE);
				assertThat(user.getCreditBalance()).isEqualTo(credit.weeklyAmount()).isEqualTo(37);
				assertThat(user.getTermsAgreedAt()).isEqualTo(clock.instant());
				assertThat(user.getTermsVersion()).isEqualTo("test-v2");
				assertThat(user.getCreditRefillAt()).isEqualTo(Instant.parse(expected));
				assertThat(result).isEqualTo(new AccountPrincipal.Member(
					user.getId(), user.getEmail(), user.getName(), UserStatus.ACTIVE));

				assertThat(entries.entries()).singleElement().satisfies(entry -> {
					assertThat(entry.getId()).isPositive();
					assertThat(entry.getUser()).isSameAs(user);
					assertThat(entry.getType()).isEqualTo(CreditEntryType.REFILL);
					assertThat(entry.getAmount()).isEqualTo(credit.weeklyAmount()).isEqualTo(37);
				});
			});
	}

	@ParameterizedTest(name = "기존 상태 {0}")
	@EnumSource(UserStatus.class)
	@DisplayName("회원 ID로 다시 신청하면 현재 상태와 잔액과 신원을 보존한다")
	void preservesExistingMember(UserStatus status) {
		assertExistingAccountPreserved(status, false);
	}

	@ParameterizedTest(name = "기존 상태 {0}")
	@EnumSource(UserStatus.class)
	@DisplayName("옛 신청 전 세션으로 다시 신청해도 현재 회원과 채움 기록을 바꾸지 않는다")
	void preservesExistingIdentity(UserStatus status) {
		assertExistingAccountPreserved(status, true);
	}

	private void assertExistingAccountPreserved(UserStatus status, boolean identitySession) {
		applicationContextRunner.run(context -> {
			// given
			var users = new FakeUserRepository();
			var entries = new FakeCreditEntryRepository();
			var existing = users.save(
				UserFixtures.withStatus(UserFixtures.user("google", "stable-sub", "old@example.com"), status));
			var service = new ApplyService(users, entries, context.getBean(CreditProperties.class),
				context.getBean(TermsProperties.class), clock);

			AccountPrincipal principal = identitySession
				? new AccountPrincipal.NotApplied("google", "stable-sub", "changed@example.com", "바뀐 이름")
				: new AccountPrincipal.Member(existing.getId(), "stale@example.com", "오래된 이름", UserStatus.ACTIVE);
			int balance = existing.getCreditBalance();
			var agreedAt = existing.getTermsAgreedAt();
			var termsVersion = existing.getTermsVersion();
			var refillAt = existing.getCreditRefillAt();

			// when
			var result = service.apply(principal);

			// then
			assertThat(result)
				.isEqualTo(new AccountPrincipal.Member(existing.getId(), "old@example.com", "old", status));
			assertThat(users.count()).isEqualTo(1);
			assertThat(users.findById(existing.getId())).containsSame(existing);
			assertThat(existing.getStatus()).isEqualTo(status);
			assertThat(existing.getEmail()).isEqualTo("old@example.com");
			assertThat(existing.getName()).isEqualTo("old");
			assertThat(existing.getCreditBalance()).isEqualTo(balance);
			assertThat(existing.getTermsAgreedAt()).isEqualTo(agreedAt);
			assertThat(existing.getTermsVersion()).isEqualTo(termsVersion);
			assertThat(existing.getCreditRefillAt()).isEqualTo(refillAt);

			assertThat(entries.entries()).isEmpty();
		});
	}

	@Configuration(proxyBeanMethods = false)
	@EnableConfigurationProperties({CreditProperties.class, TermsProperties.class})
	// @checkstyle:off — 포매터가 빈 선언과 블록을 한 줄로 유지한다.
	static class PropertiesConfiguration {}
	// @checkstyle:on
}
