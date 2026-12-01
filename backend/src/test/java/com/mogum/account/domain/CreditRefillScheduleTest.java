package com.mogum.account.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CreditRefillScheduleTest {
	@ParameterizedTest(name = "기준 시각 {0} → 다음 채움 {1}")
	@CsvSource({"2026-11-30T18:59:59Z,2026-12-06T19:00:00Z",
		"2026-11-30T19:00:00Z,2026-12-07T19:00:00Z",
		"2026-12-31T19:00:00Z,2027-01-07T19:00:00Z"})
	@DisplayName("다음 채움은 서울 새벽 4시로 센 날짜에서 7일 뒤 새벽 4시다")
	void calculatesNextRefillAcrossSeoulBoundary(String time, String expected) {
		// given
		var instant = Instant.parse(time);
		// when
		var next = CreditRefillSchedule.nextRefillAt(instant);
		// then
		assertThat(next).isEqualTo(Instant.parse(expected));
	}
}
