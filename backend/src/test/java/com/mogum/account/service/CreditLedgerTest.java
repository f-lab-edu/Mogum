package com.mogum.account.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.mogum.account.domain.CreditEntry;
import com.mogum.account.domain.CreditEntryType;
import com.mogum.account.domain.UserFixtures;
import com.mogum.account.repository.FakeCreditEntryRepository;
import com.mogum.account.repository.FakeUserRepository;
import com.mogum.common.api.ApiException;
import com.mogum.common.api.ErrorCode;
import com.mogum.config.CreditProperties;

class CreditLedgerTest {
	private final FakeUserRepository userRepository = new FakeUserRepository();
	private final FakeCreditEntryRepository creditEntryRepository = new FakeCreditEntryRepository();
	private final Clock clock = Clock.fixed(Instant.parse("2026-12-31T19:00:00Z"), ZoneOffset.UTC);
	private final CreditLedger creditLedger = new CreditLedger(userRepository, creditEntryRepository,
		new CreditProperties(25, 1, 1, 1, 1, 1, 1, 100), clock);

	@ParameterizedTest(name = "기존 사용량 {0}, 추가 {1}")
	@CsvSource({"97,2", "98,2"})
	@DisplayName("서비스 상한 바로 아래와 상한까지는 쓸 수 있다")
	void acceptsUsageWithinServiceLimit(int used, int amount) {
		// given
		var other = userRepository.save(UserFixtures.user("other@example.com"));
		creditEntryRepository.save(CreditEntry.consume(other, 70L, used));
		var user = userRepository.save(UserFixtures.active("me@example.com", 10, clock.instant()));
		// when
		creditLedger.consume(user.getId(), 71L, amount);
		// then
		assertThat(user.getCreditBalance()).isEqualTo(10 - amount);
		assertThat(creditEntryRepository.entries()).hasSize(2);
		assertThat(creditEntryRepository.entries().getLast().getAmount()).isEqualTo(-amount);
	}

	@Test
	@DisplayName("서비스 상한을 넘으면 다음 달 한국 날짜로 안내하고 잔액과 기록을 그대로 둔다")
	void rejectsServiceLimitWithoutChangingBalanceOrEntries() {
		// given
		var user = userRepository.save(UserFixtures.active("me@example.com", 10, clock.instant()));
		creditEntryRepository.save(CreditEntry.refill(user, 1000));
		creditEntryRepository.save(CreditEntry.consume(user, 70L, 99));
		// when & then
		assertThatThrownBy(() -> creditLedger.consume(user.getId(), 71L, 2))
			.isInstanceOfSatisfying(ApiException.class, exception -> {
				assertThat(exception.errorCode()).isEqualTo(ErrorCode.SERVICE_LIMIT_REACHED);
				assertThat(exception.errorCode().status().value()).isEqualTo(409);
				assertThat(exception.responseMessage())
					.isEqualTo("이번 달에는 더 만들 수 없어요. 2027-02-01부터 다시 만들 수 있어요");
				assertThat(exception.getMessage()).isEqualTo("SERVICE_LIMIT_REACHED");
			});
		assertThat(user.getCreditBalance()).isEqualTo(10);
		assertThat(creditEntryRepository.entries()).hasSize(2);
	}

	@Test
	@DisplayName("잔액과 서비스 상한이 모두 부족하면 크레딧 부족을 먼저 안내한다")
	void checksPersonalBalanceBeforeServiceLimit() {
		// given
		var user = userRepository.save(UserFixtures.active("me@example.com", 0, clock.instant()));
		creditEntryRepository.save(CreditEntry.consume(user, 70L, 100));
		// when & then
		assertThatThrownBy(() -> creditLedger.consume(user.getId(), 71L, 1))
			.isInstanceOfSatisfying(ApiException.class,
				exception -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.CREDIT_INSUFFICIENT));
	}

	@Test
	@DisplayName("잔액만큼 쓰면 잔액은 0이고 작업의 음수 씀 기록을 남긴다")
	void consumesBalanceAndRecordsJob() {
		// given
		var user = userRepository.save(
			UserFixtures.active("me@example.com", 12, Instant.parse("2026-12-07T19:00:00Z")));
		creditEntryRepository.save(CreditEntry.refill(user, 12));

		// when
		creditLedger.consume(user.getId(), 71L, 12);

		// then
		assertThat(user.getCreditBalance()).isZero();
		assertThat(creditEntryRepository.entries()).last().satisfies(entry -> {
			assertThat(entry.getUser()).isSameAs(user);
			assertThat(entry.getJobId()).isEqualTo(71L);
			assertThat(entry.getType()).isEqualTo(CreditEntryType.CONSUME);
			assertThat(entry.getAmount()).isEqualTo(-12);
		});
		assertThat(creditEntryRepository.entries().stream().mapToInt(CreditEntry::getAmount).sum()).isZero();
	}

	@ParameterizedTest(name = "채움 시각 {0}, 서울 날짜 {1}")
	@CsvSource({"2026-12-07T19:00:00Z,2026-12-08", "2026-12-31T19:00:00Z,2027-01-01"})
	@DisplayName("잔액이 부족하면 변경 없이 한국 새벽 4시의 채움 날짜를 문구에 넣는다")
	void rejectsInsufficientCreditWithSeoulRefillDate(String refillAt, String date) {
		// given
		var user = userRepository.save(
			UserFixtures.active("me@example.com", 3, Instant.parse(refillAt)));
		creditEntryRepository.save(CreditEntry.refill(user, 3));

		// when & then
		assertThatThrownBy(() -> creditLedger.consume(user.getId(), 71L, 4))
			.isInstanceOfSatisfying(ApiException.class, exception -> {
				assertThat(exception.errorCode()).isEqualTo(ErrorCode.CREDIT_INSUFFICIENT);
				assertThat(exception.responseMessage()).isEqualTo("크레딧이 부족합니다. " + date + "에 다시 채워집니다");
			});
		assertThat(user.getCreditBalance()).isEqualTo(3);
		assertThat(creditEntryRepository.entries()).hasSize(1);
	}

	@Test
	@DisplayName("마지막 채움 뒤 작업의 마지막 씀 크기를 복구한다")
	void restoresLatestConsumeAfterRefill() {
		// given
		var user = userRepository.save(
			UserFixtures.active("me@example.com", 10, Instant.parse("2026-12-07T19:00:00Z")));
		creditEntryRepository.save(CreditEntry.refill(user, 10));

		creditLedger.consume(user.getId(), 71L, 2);
		creditLedger.restoreIfOwed(user.getId(), 71L);

		creditLedger.consume(user.getId(), 71L, 3);

		// when
		creditLedger.restoreIfOwed(user.getId(), 71L);

		// then
		assertThat(user.getCreditBalance()).isEqualTo(10);
		assertThat(creditEntryRepository.entries()).last().satisfies(entry -> {
			assertThat(entry.getJobId()).isEqualTo(71L);
			assertThat(entry.getType()).isEqualTo(CreditEntryType.RESTORE);
			assertThat(entry.getAmount()).isEqualTo(3);
		});
	}

	@Test
	@DisplayName("이미 복구한 작업은 다시 복구하지 않는다")
	void skipsAlreadyRestoredJob() {
		// given
		var user = userRepository.save(
			UserFixtures.active("me@example.com", 10, Instant.parse("2026-12-07T19:00:00Z")));
		creditEntryRepository.save(CreditEntry.refill(user, 10));

		creditLedger.consume(user.getId(), 71L, 3);
		creditLedger.restoreIfOwed(user.getId(), 71L);

		// when
		creditLedger.restoreIfOwed(user.getId(), 71L);

		// then
		assertThat(user.getCreditBalance()).isEqualTo(10);
		assertThat(creditEntryRepository.entries()).hasSize(3);
	}

	@Test
	@DisplayName("마지막 채움 앞의 씀은 복구하지 않는다")
	void skipsConsumeBeforeLatestRefill() {
		// given
		var user = userRepository.save(
			UserFixtures.active("me@example.com", 10, Instant.parse("2026-12-07T19:00:00Z")));
		creditEntryRepository.save(CreditEntry.refill(user, 10));

		creditLedger.consume(user.getId(), 71L, 3);
		creditEntryRepository.save(CreditEntry.refill(user, 0));

		// when
		creditLedger.restoreIfOwed(user.getId(), 71L);

		// then
		assertThat(user.getCreditBalance()).isEqualTo(7);
		assertThat(creditEntryRepository.entries()).hasSize(3);
	}

	@Test
	@DisplayName("사용자와 작업에 해당하는 기록이 없으면 다른 작업이나 사용자의 씀을 복구하지 않는다")
	void scopesRestoreToUserAndJob() {
		// given
		var user = userRepository.save(
			UserFixtures.active("me@example.com", 10, Instant.parse("2026-12-07T19:00:00Z")));
		var other = userRepository.save(
			UserFixtures.active("other@example.com", 10, Instant.parse("2026-12-07T19:00:00Z")));
		creditEntryRepository.save(CreditEntry.refill(user, 10));
		creditEntryRepository.save(CreditEntry.refill(other, 10));

		creditLedger.consume(user.getId(), 72L, 3);
		creditLedger.consume(other.getId(), 71L, 2);

		// when
		creditLedger.restoreIfOwed(user.getId(), 71L);

		// then
		assertThat(user.getCreditBalance()).isEqualTo(7);
		assertThat(other.getCreditBalance()).isEqualTo(8);
		assertThat(creditEntryRepository.entries()).hasSize(4);
	}

	@ParameterizedTest(name = "크기 {0}")
	@ValueSource(ints = {0, -1, Integer.MIN_VALUE})
	@DisplayName("양수가 아닌 씀 크기는 잔액과 기록을 바꾸기 전에 거절한다")
	void rejectsNonPositiveConsume(int amount) {
		// given
		var user = userRepository.save(
			UserFixtures.active("me@example.com", 10, Instant.parse("2026-12-07T19:00:00Z")));

		// when & then
		assertThatThrownBy(() -> creditLedger.consume(user.getId(), 71L, amount))
			.isInstanceOf(IllegalArgumentException.class);
		assertThat(user.getCreditBalance()).isEqualTo(10);
		assertThat(creditEntryRepository.entries()).isEmpty();
	}
}
