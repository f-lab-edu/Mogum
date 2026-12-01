package com.mogum.account.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class UserTest {
	@Test
	@DisplayName("채움은 잔액과 다음 시각을 함께 바꾼다")
	void refillsCreditsAndMovesNextDate() {
		// given
		var user = UserFixtures.active("me@example.com", 40, java.time.Instant.parse("2026-11-07T19:00:00Z"));
		var next = java.time.Instant.parse("2026-11-14T19:00:00Z");

		// when
		user.refillCredits(25, next);

		// then
		assertThat(user.getCreditBalance()).isEqualTo(25);
		assertThat(user.getCreditRefillAt()).isEqualTo(next);
	}

	@Test
	@DisplayName("가입은 신원과 크레딧 및 약관 동의를 보존하고 ACTIVE로 시작한다")
	void createsActiveUserWithProvidedIdentityCreditAndTerms() {
		// given
		var now = Instant.parse("2026-11-30T18:59:00Z");
		var refillAt = Instant.parse("2026-12-06T19:00:00Z");

		// when
		var user = User.join("google", "sub-1", "me@example.com", "가입자", 123, refillAt, now, "v1");

		// then
		assertThat(user.getId()).isNull();
		assertThat(user.getCreatedAt()).isNull();
		assertThat(user.getUpdatedAt()).isNull();
		assertThat(user.getProvider()).isEqualTo("google");
		assertThat(user.getSubject()).isEqualTo("sub-1");
		assertThat(user.getEmail()).isEqualTo("me@example.com");
		assertThat(user.getName()).isEqualTo("가입자");
		assertThat(user.getCreditBalance()).isEqualTo(123);
		assertThat(user.getStatus()).isEqualTo(UserStatus.ACTIVE);
		assertThat(user.getTermsAgreedAt()).isEqualTo(now);
		assertThat(user.getTermsVersion()).isEqualTo("v1");
		assertThat(user.getCreditRefillAt()).isEqualTo(refillAt);
	}
}
