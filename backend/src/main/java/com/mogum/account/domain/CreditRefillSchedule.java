package com.mogum.account.domain;

import java.time.Instant;

import com.mogum.common.time.SeoulClock;

public final class CreditRefillSchedule {
	// @checkstyle:off — 포매터가 빈 선언과 블록을 한 줄로 유지한다.
	private CreditRefillSchedule() {}
	// @checkstyle:on

	/** 주어진 시각의 서울 날짜(새벽 4시 경계)에서 7일 뒤 새벽 4시. */
	public static Instant nextRefillAt(Instant instant) {
		return instant.atZone(SeoulClock.ZONE).minusHours(4).toLocalDate().plusDays(7)
			.atTime(4, 0).atZone(SeoulClock.ZONE).toInstant();
	}
}
