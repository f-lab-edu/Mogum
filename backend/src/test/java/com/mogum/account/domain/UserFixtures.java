package com.mogum.account.domain;

import java.time.Instant;

import org.springframework.test.util.ReflectionTestUtils;

public final class UserFixtures {
	// @checkstyle:off — 포매터가 빈 선언과 블록을 한 줄로 유지한다.
	private UserFixtures() {}
	// @checkstyle:on

	public static User user(String email) {
		return user("google", email, email);
	}

	public static User user(String provider, String subject, String email) {
		return User.join(provider, subject, email, email.split("@", 2)[0], 100,
			Instant.parse("2026-12-07T19:00:00Z"), Instant.parse("2026-11-08T00:00:00Z"), "draft");
	}

	public static User active(String email) {
		return user(email);
	}

	public static User active(String provider, String subject, String email) {
		return user(provider, subject, email);
	}

	public static User active(String email, int balance, Instant refillAt) {
		return User.join("google", email, email, email.split("@", 2)[0], balance, refillAt,
			Instant.parse("2026-11-08T00:00:00Z"), "draft");
	}

	public static User withId(User user, long id) {
		ReflectionTestUtils.setField(user, "id", id);
		return user;
	}

	public static User withStatus(User user, UserStatus status) {
		ReflectionTestUtils.setField(user, "status", status);

		return user;
	}

	// 회원 정보 변경 기능 없이 JPA dirty checking과 flush를 검증할 때만 쓴다.
	public static User withEmail(User user, String email) {
		ReflectionTestUtils.setField(user, "email", email);
		return user;
	}
}
