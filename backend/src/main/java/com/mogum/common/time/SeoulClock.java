package com.mogum.common.time;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public final class SeoulClock {
	public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

	private final Clock clock;

	/** 화면과 안내 문구에 표시하는 서울 달력 날짜. 학습일의 새벽 4시 경계와 구별한다. */
	public static LocalDate calendarDate(Instant instant) {
		return instant.atZone(ZONE).toLocalDate();
	}

	/** 주어진 시각이 속한 달의 서울 1일 새벽 4시. */
	public static Instant startOfMonth(Instant instant) {
		return instant.atZone(ZONE).minusHours(4).toLocalDate().withDayOfMonth(1)
			.atTime(4, 0).atZone(ZONE).toInstant();
	}

	/** 같은 시각을 기준으로 다음 달의 서울 1일 새벽 4시를 구한다. */
	public static Instant startOfNextMonth(Instant instant) {
		return startOfMonth(instant).atZone(ZONE).plusMonths(1).toInstant();
	}

	public Instant now() {
		return clock.instant();
	}

	public LocalDate today() {
		return now().atZone(ZONE).minusHours(4).toLocalDate();
	}

	public Instant startOfToday() {
		return today().atTime(4, 0).atZone(ZONE).toInstant();
	}

	public Instant startOfTomorrow() {
		return today().plusDays(1).atTime(4, 0).atZone(ZONE).toInstant();
	}
}
