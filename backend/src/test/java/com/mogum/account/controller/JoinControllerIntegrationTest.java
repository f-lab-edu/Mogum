package com.mogum.account.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;
import org.springframework.test.json.JsonAssert;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mogum.account.domain.UserFixtures;
import com.mogum.account.domain.UserStatus;
import com.mogum.account.repository.UserRepository;
import com.mogum.auth.AccountPrincipal;
import com.mogum.config.CreditProperties;
import com.mogum.config.TermsProperties;
import com.mogum.support.IntegrationTest;
import com.mogum.support.TestClock;
import com.mogum.support.TestRequests;
import com.mogum.support.TestSessions;

import jakarta.servlet.http.Cookie;

@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class JoinControllerIntegrationTest {
	@Autowired
	TestRequests testRequests;
	@Autowired
	JdbcIndexedSessionRepository jdbcIndexedSessionRepository;
	@Autowired
	UserRepository userRepository;
	@Autowired
	JdbcTemplate jdbcTemplate;
	@Autowired
	CreditProperties creditProperties;
	@Autowired
	TermsProperties termsProperties;
	@Autowired
	TestClock testClock;
	private final AccountPrincipal.NotJoined notJoined = new AccountPrincipal.NotJoined(
		"google", "join-sub", "LEAKCHECK-join-email@example.com", "LEAKCHECK-join-name");

	@Test
	@DisplayName("가입은 첫 몫을 넣고 세션을 회전하여 사용자 ID와 주인 색인만 남긴다")
	void joinsAndConvertsIdentitySession() {
		// given
		var helper = new TestSessions(jdbcIndexedSessionRepository);
		var cookie = helper.createNotJoined(notJoined);
		var client = withCsrf(cookie);

		// when
		var response = client.post().uri("/api/account/join")
			.contentType(MediaType.APPLICATION_JSON).body("{\"termsAgreed\":true}").exchange()
			.returnResult(String.class);

		// then
		assertJoined(response);

		var next = response.getResponseCookies().getFirst("SESSION");
		assertThat(next).isNotNull();
		var nextCookie = new Cookie("SESSION", next.getValue());
		assertThat(helper.id(nextCookie)).isNotEqualTo(helper.id(cookie));
		assertThat(jdbcIndexedSessionRepository.findById(helper.id(cookie))).isNull();

		Session stored = jdbcIndexedSessionRepository.findById(helper.id(nextCookie));
		var user = userRepository.findByProviderAndSubject(notJoined.provider(), notJoined.subject()).orElseThrow();
		assertThat(stored.getAttributeNames())
			.containsExactly(FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME);
		assertThat((String)stored.getAttribute(FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME))
			.isEqualTo(user.getId().toString());
		assertThat(jdbcTemplate.queryForObject(
			"SELECT principal_name FROM spring_session WHERE session_id = ?", String.class, stored.getId()))
			.isEqualTo(user.getId().toString());
		assertThat(jdbcIndexedSessionRepository.findByPrincipalName(user.getId().toString()))
			.containsKey(stored.getId());

		testRequests.anonymous()
			.get()
			.uri("/api/me")
			.cookie("SESSION", next.getValue())
			.exchange()
			.expectStatus().isOk()
			.expectBody().json(expectedJoined(), JsonCompareMode.STRICT);

		assertThat(user.getTermsAgreedAt()).isEqualTo(testClock.instant());
		assertThat(user.getTermsVersion()).isEqualTo(termsProperties.version());
		assertThat(user.getCreditRefillAt()).isEqualTo(Instant.parse("2026-11-14T19:00:00Z"));
		assertSingleRefill();
	}

	@Test
	@DisplayName("순서대로 두 번 가입하면 같은 결과를 돌려주고 행과 기록을 더하지 않는다")
	void joinsTwiceWithoutChangingAccount() {
		// given
		var cookie = new TestSessions(jdbcIndexedSessionRepository).createNotJoined(notJoined);
		var first = withCsrf(cookie).post().uri("/api/account/join")
			.contentType(MediaType.APPLICATION_JSON).body("{\"termsAgreed\":true}").exchange()
			.returnResult(String.class);
		assertJoined(first);

		var next = first.getResponseCookies().getFirst("SESSION");
		var client = withCsrf(new Cookie("SESSION", next.getValue()));
		var before = jdbcTemplate.queryForMap("SELECT * FROM users");
		var entries = jdbcTemplate.queryForList("SELECT * FROM credit_entries");

		// when
		var response = client.post().uri("/api/account/join")
			.contentType(MediaType.APPLICATION_JSON).body("{\"termsAgreed\":true}").exchange()
			.returnResult(String.class);

		// then
		assertJoined(response);
		assertThat(jdbcTemplate.queryForMap("SELECT * FROM users")).isEqualTo(before);
		assertThat(jdbcTemplate.queryForList("SELECT * FROM credit_entries")).isEqualTo(entries);
		assertThat(response.getResponseCookies().getFirst("SESSION")).isNull();

		assertSingleRefill();
	}

	@ParameterizedTest(name = "기존 상태 {0}")
	@EnumSource(UserStatus.class)
	@DisplayName("이미 가입한 회원은 현재 상태를 성공으로 반환하고 DB와 세션을 보존한다")
	void preservesEveryExistingMemberState(UserStatus status) {
		// given
		var user = userRepository.save(UserFixtures.withStatus(UserFixtures.user("existing@example.com"), status));
		var cookie = new TestSessions(jdbcIndexedSessionRepository).create(user.getId());
		var before = jdbcTemplate.queryForMap("SELECT * FROM users");
		var client = withCsrf(cookie);

		// when
		var response = client.post().uri("/api/account/join")
			.contentType(MediaType.APPLICATION_JSON).body("{\"termsAgreed\":true}").exchange();

		// then
		String credit = status == UserStatus.ACTIVE
			? ",\"credit\":{\"balance\":100,\"nextRefillDate\":\"2026-12-08\"}" : "";
		response.expectStatus().isOk().expectBody().json("""
			{"data":{"status":"%s","email":"existing@example.com","name":"existing"%s}}
			""".formatted(status, credit), JsonCompareMode.STRICT);
		assertThat(jdbcTemplate.queryForMap("SELECT * FROM users")).isEqualTo(before);
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM credit_entries", Integer.class)).isZero();
		assertThat(jdbcIndexedSessionRepository.findById(new TestSessions(jdbcIndexedSessionRepository).id(cookie)))
			.isNotNull();
	}

	@Test
	@DisplayName("CSRF 없는 가입은 신원과 행을 바꾸지 않고 CSRF 오류로 막는다")
	void rejectsJoinWithoutCsrf() {
		// given
		var cookie = new TestSessions(jdbcIndexedSessionRepository).createNotJoined(notJoined);

		// when
		var response = testRequests.anonymous()
			.post()
			.uri("/api/account/join")
			.cookie("SESSION", cookie.getValue())
			.exchange();

		// then
		response.expectStatus().isForbidden().expectBody().json("""
			{"code":"CSRF_INVALID","message":"요청을 확인할 수 없습니다"}
			""", JsonCompareMode.STRICT);
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM users", Integer.class)).isZero();

		Session stored = jdbcIndexedSessionRepository.findById(
			new TestSessions(jdbcIndexedSessionRepository).id(cookie));
		assertThat((Object)stored.getAttribute(AccountPrincipal.NOT_JOINED_SESSION_ATTRIBUTE)).isEqualTo(notJoined);
	}

	@Test
	@DisplayName("가입은 기존 접근 줄 외 INFO 이상 로그와 이메일 이름 원문을 남기지 않는다")
	void logsOnlyAccessWithoutIdentity(CapturedOutput output) throws Exception {
		// given
		var client = withCsrf(new TestSessions(jdbcIndexedSessionRepository).createNotJoined(notJoined));
		int offset = output.getAll().length();

		// when
		var response = client.post().uri("/api/account/join")
			.contentType(MediaType.APPLICATION_JSON).body("{\"termsAgreed\":true,\"unknown\":\"LEAKCHECK-join-body\"}")
			.exchange().returnResult(String.class);

		// then
		assertJoined(response);
		String id = response.getResponseHeaders().getFirst("X-Request-Id");
		long deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos();

		while (!output.getAll().substring(offset).contains("path=/api/account/join status=200")
			&& System.nanoTime() < deadline) {
			Thread.sleep(10);
		}

		var logs = output.getAll().substring(offset);
		assertThat(logs).doesNotContain(notJoined.email(), notJoined.name(), notJoined.subject(),
			"LEAKCHECK-join-body");
		assertThat(logs.lines()
			.filter(line -> line.contains(" INFO ") || line.contains(" WARN ") || line.contains(" ERROR ")))
			.singleElement()
			.satisfies(line -> assertThat(line)
				.contains("requestId=" + id, "access method=POST path=/api/account/join status=200"));
	}

	@Test
	@DisplayName("채움 기록 저장이 실패하면 회원과 잔액도 롤백하고 신원 세션을 유지한다")
	void rollsBackAccountWhenRefillCannotBeSaved(CapturedOutput output) throws Exception {
		// given
		var helper = new TestSessions(jdbcIndexedSessionRepository);
		var cookie = helper.createNotJoined(notJoined);
		var client = withCsrf(cookie);
		jdbcTemplate.execute("ALTER TABLE credit_entries ADD CONSTRAINT join_test_refill_failure CHECK (amount = 0)");

		try {
			// when
			var response = client.post().uri("/api/account/join")
				.contentType(MediaType.APPLICATION_JSON).body("{\"termsAgreed\":true}").exchange()
				.returnResult(String.class);

			// then
			assertThat(response.getStatus().value()).isEqualTo(500);
			JsonAssert.comparator(JsonCompareMode.STRICT).assertIsMatch(
				"{\"code\":\"INTERNAL_ERROR\",\"message\":\"요청을 처리할 수 없습니다\"}", response.getResponseBody());
			assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM users", Integer.class)).isZero();
			assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM credit_entries", Integer.class)).isZero();
			assertThat(response.getResponseCookies().getFirst("SESSION")).isNull();

			Session stored = jdbcIndexedSessionRepository.findById(helper.id(cookie));
			assertThat(stored.getAttributeNames()).containsExactly(AccountPrincipal.NOT_JOINED_SESSION_ATTRIBUTE);
			assertThat((Object)stored.getAttribute(AccountPrincipal.NOT_JOINED_SESSION_ATTRIBUTE))
				.isEqualTo(notJoined);
			assertThat(output.getAll()).doesNotContain(notJoined.email(), notJoined.name(), notJoined.subject());
		} finally {
			jdbcTemplate.execute("ALTER TABLE credit_entries DROP CONSTRAINT join_test_refill_failure");
		}
	}

	@ParameterizedTest(name = "동의 본문 {0}")
	@ValueSource(strings = {"{}", "{\"termsAgreed\":false}", "{\"termsAgreed\":null}"})
	@DisplayName("동의가 없거나 참이 아니면 필수 칸 오류이고 사용자와 기록과 세션을 바꾸지 않는다")
	void requiresTermsAgreementBeforeJoining(String body) {
		// given
		var helper = new TestSessions(jdbcIndexedSessionRepository);
		var cookie = helper.createNotJoined(notJoined);
		var client = withCsrf(cookie);

		// when
		var response = client.post().uri("/api/account/join")
			.contentType(MediaType.APPLICATION_JSON).body(body).exchange();

		// then
		response.expectStatus().isBadRequest().expectBody().json("""
			{"code":"FIELD_INVALID","message":"입력을 확인해 주십시오",
			"fields":[{"field":"termsAgreed","reason":"REQUIRED"}]}
			""", JsonCompareMode.STRICT);
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM users", Integer.class)).isZero();
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM credit_entries", Integer.class)).isZero();
		Session stored = jdbcIndexedSessionRepository.findById(helper.id(cookie));
		assertThat(stored.getAttributeNames()).containsExactly(AccountPrincipal.NOT_JOINED_SESSION_ATTRIBUTE);
		assertThat((Object)stored.getAttribute(AccountPrincipal.NOT_JOINED_SESSION_ATTRIBUTE)).isEqualTo(notJoined);
	}

	@Test
	@DisplayName("옛 신청 주소는 가입한 회원도 사용할 수 없다")
	void removesOldAccountEndpoint() {
		// given
		var user = userRepository.save(UserFixtures.user("existing@example.com"));
		var client = testRequests.asUser(user.getId());

		// when
		var response = client.post().uri("/api/account/apply").exchange();

		// then
		response.expectStatus().isNotFound().expectBody().jsonPath("$.code").isEqualTo("NOT_FOUND");
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM users", Integer.class)).isEqualTo(1);
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM credit_entries", Integer.class)).isZero();
	}

	RestTestClient withCsrf(Cookie cookie) {
		var client = testRequests.anonymous().mutate().defaultCookie("SESSION", cookie.getValue()).build();
		var token = client.get().uri("/api/me").exchange().returnResult().getResponseCookies().getFirst("XSRF-TOKEN");
		return client.mutate()
			.defaultCookie("XSRF-TOKEN", token.getValue())
			.defaultHeader("X-XSRF-TOKEN", token.getValue())
			.build();
	}

	private String expectedJoined() {
		return "{\"data\":{\"status\":\"ACTIVE\",\"email\":\"" + notJoined.email() + "\",\"name\":\""
			+ notJoined.name() + "\",\"credit\":{\"balance\":" + creditProperties.weeklyAmount()
			+ ",\"nextRefillDate\":\"2026-11-15\"}}}";
	}

	private void assertJoined(EntityExchangeResult<String> response) {
		assertThat(response.getStatus().value()).isEqualTo(200);
		JsonAssert.comparator(JsonCompareMode.STRICT).assertIsMatch(expectedJoined(), response.getResponseBody());
	}

	private void assertSingleRefill() {
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM users", Integer.class)).isEqualTo(1);
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM credit_entries", Integer.class)).isEqualTo(1);
		assertThat(jdbcTemplate.queryForMap("SELECT type, amount FROM credit_entries"))
			.containsEntry("type", "REFILL")
			.containsEntry("amount", creditProperties.weeklyAmount());
		assertThat(jdbcTemplate.queryForObject("SELECT credit_balance FROM users", Integer.class))
			.isEqualTo(creditProperties.weeklyAmount());
		assertThat(jdbcTemplate.queryForObject(
			"SELECT u.credit_balance = sum(e.amount) FROM users u "
				+ "JOIN credit_entries e ON e.user_id = u.id GROUP BY u.id",
			Boolean.class)).isTrue();
	}
}
