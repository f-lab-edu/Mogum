package com.mogum.auth;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonAssert;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mogum.account.domain.UserFixtures;
import com.mogum.account.domain.UserStatus;
import com.mogum.support.IntegrationTest;
import com.mogum.support.TestSessions;

import jakarta.servlet.http.Cookie;

@IntegrationTest
class SecurityConfigurationActiveIntegrationTest extends SecurityScenario {
	@ParameterizedTest(name = "상태 {0}")
	@ValueSource(strings = {"NOT_JOINED", "BLOCKED", "ACTIVE"})
	@DisplayName("모든 상태에서 내 정보 가입 로그아웃을 사용할 수 있다")
	void permitsOnlyAccountActionsForEveryState(String status) {
		// given
		var client = csrfClient(accountSession(status));
		client.get()
			.uri("/api/me")
			.exchange()
			.expectStatus().isOk()
			.expectBody().jsonPath("$.data.status").isEqualTo(status);

		var join = client.post().uri("/api/account/join")
			.contentType(MediaType.APPLICATION_JSON).body("{\"termsAgreed\":true}").exchange()
			.returnResult(String.class);
		assertThat(join.getStatus().value()).isEqualTo(200);
		assertThat(join.getResponseBody())
			.contains("\"status\":\"" + (status.equals("NOT_JOINED") ? "ACTIVE" : status) + "\"");

		var next = join.getResponseCookies().getFirst("SESSION");
		if (next != null) {
			client = client.mutate().defaultCookie("SESSION", next.getValue()).build();
		}

		// when
		var response = client.post().uri("/api/auth/logout").exchange();

		// then
		response.expectStatus().isNoContent();
	}

	@ParameterizedTest(name = "상태 {0} 메서드 {1} 경로 {2}")
	@CsvSource({"NOT_JOINED,GET,/api/test-domain-error",
		"ACTIVE,GET,/api/test-domain-error",
		"BLOCKED,GET,/api/test-domain-error",
		"NOT_JOINED,POST,/api/test-request-validation",
		"ACTIVE,POST,/api/test-request-validation",
		"BLOCKED,POST,/api/test-request-validation",
		"NOT_JOINED,POST,/api/me",
		"ACTIVE,POST,/api/me",
		"BLOCKED,POST,/api/me",
		"NOT_JOINED,GET,/api/account/join",
		"ACTIVE,GET,/api/account/join",
		"BLOCKED,GET,/api/account/join",
		"NOT_JOINED,GET,/api/future",
		"ACTIVE,GET,/api/future",
		"BLOCKED,GET,/api/future",
		"NOT_JOINED,GET,/api/courses", "BLOCKED,GET,/api/courses", "ACTIVE,GET,/api/courses",
		"NOT_JOINED,POST,/api/account/withdraw", "BLOCKED,POST,/api/account/withdraw",
		"ACTIVE,POST,/api/account/withdraw"})
	@DisplayName("나머지 API와 허용 경로의 다른 메서드는 가입한 회원만 통과한다")
	void deniesOtherApiByDefault(String status, String method, String path) {
		// given
		var client = csrfClient(accountSession(status));
		var request = client.method(HttpMethod.valueOf(method)).uri(path);
		if (path.equals("/api/test-request-validation")) {
			request.contentType(MediaType.APPLICATION_JSON).body("{\"topic\":\"학습\",\"purpose\":\"공부\"}");
		}

		// when
		var response = request.exchange().returnResult(String.class);

		// then
		if (!status.equals("ACTIVE")) {
			assertThat(response.getStatus().value()).isEqualTo(403);
			JsonAssert.comparator(JsonCompareMode.STRICT).assertIsMatch(
				"{\"code\":\"ACCOUNT_NOT_ACTIVE\",\"message\":\"가입한 계정이 필요합니다\"}", response.getResponseBody());
		} else if (path.equals("/api/account/withdraw")) {
			assertThat(response.getStatus().value()).isEqualTo(204);
		} else if (path.equals("/api/test-request-validation") || path.equals("/api/courses")) {
			assertThat(response.getStatus().value()).isEqualTo(200);
		} else {
			assertError(response, path.equals("/api/test-domain-error") || path.equals("/api/future") ? 404 : 405,
				path.equals("/api/test-domain-error") || path.equals("/api/future")
					? "NOT_FOUND" : "METHOD_NOT_ALLOWED");
		}
	}

	@ParameterizedTest(name = "상태 {0}")
	@ValueSource(strings = {"NOT_JOINED", "BLOCKED", "ACTIVE"})
	@DisplayName("계정 권한 검사보다 CSRF 검사가 먼저여서 토큰 없는 변경은 CSRF 오류다")
	void checksCsrfBeforeAccountAuthorization(String status) {
		// given
		var cookie = accountSession(status);

		// when
		var response = client(cookie).post().uri("/api/test-request-validation").exchange().returnResult(String.class);

		// then
		assertError(response, 403, "CSRF_INVALID");
	}

	@ParameterizedTest(name = "비인증 메서드 {0}")
	@ValueSource(strings = {"GET", "POST"})
	@DisplayName("비로그인은 계정 권한 검사와 CSRF보다 먼저 기존 인증 오류로 응답한다")
	void keepsUnauthorizedPrecedence(String method) {
		// when
		var response = testRequests.anonymous()
			.method(HttpMethod.valueOf(method))
			.uri("/api/account/join")
			.exchange()
			.returnResult(String.class);

		// then
		assertError(response, 401, "UNAUTHORIZED");
	}

	@ParameterizedTest(name = "차단 상태 {0}")
	@ValueSource(strings = {"BLOCKED"})
	@DisplayName("같은 세션도 운영자가 차단을 풀면 다음 API 요청부터 권한이 바뀐다")
	void reloadsUnblockedStatusForExistingSession(String status) {
		// given
		var cookie = accountSession(status);
		var client = client(cookie);
		client.get().uri("/api/test-domain-error").exchange().expectStatus().isForbidden();
		jdbcTemplate.update(
			"UPDATE users SET status = 'ACTIVE', updated_at = now()");

		// when
		var response = client.get().uri("/api/test-domain-error").exchange().returnResult(String.class);

		// then
		assertError(response, 404, "NOT_FOUND");
	}

	@ParameterizedTest(name = "나의 상태 {0}")
	@ValueSource(strings = {"NOT_JOINED", "BLOCKED", "ACTIVE"})
	@DisplayName("실제 내 정보는 가입한 회원에게만 크레딧을 싣고 약관 정보를 싣지 않는다")
	void returnsCreditOnlyForActiveMember(String status) {
		// given
		var client = client(accountSession(status));
		String credit = status.equals("ACTIVE")
			? ",\"credit\":{\"balance\":100,\"nextRefillDate\":\"2026-12-08\"}" : "";
		String email = status.equals("NOT_JOINED") ? "new@example.com" : "active@example.com";
		String name = status.equals("NOT_JOINED") ? "새 이름" : "active";

		// when
		var response = client.get().uri("/api/me").exchange();

		// then
		response.expectStatus().isOk().expectBody().json("""
			{"data":{"status":"%s","email":"%s","name":"%s"%s}}
			""".formatted(status, email, name, credit), JsonCompareMode.STRICT);
	}

	@Test
	@DisplayName("가입한 세션도 운영자가 차단하면 바로 다음 코스 목록 요청이 거절된다")
	void reloadsBlockedStatusForExistingSession() {
		// given
		var client = client(accountSession("ACTIVE"));
		client.get().uri("/api/courses").exchange().expectStatus().isOk();
		jdbcTemplate.update("UPDATE users SET status = 'BLOCKED', updated_at = now()");

		// when
		var response = client.get().uri("/api/courses").exchange().returnResult(String.class);

		// then
		assertThat(response.getStatus().value()).isEqualTo(403);
		JsonAssert.comparator(JsonCompareMode.STRICT).assertIsMatch(
			"{\"code\":\"ACCOUNT_NOT_ACTIVE\",\"message\":\"가입한 계정이 필요합니다\"}", response.getResponseBody());
	}

	private Cookie accountSession(String status) {
		var helper = new TestSessions(jdbcIndexedSessionRepository);
		if (status.equals("NOT_JOINED")) {
			return helper.createNotJoined(
				new AccountPrincipal.NotJoined("google", "new", "new@example.com", "새 이름"));
		}

		var user = userRepository.save(
			UserFixtures.withStatus(UserFixtures.user("active@example.com"), UserStatus.valueOf(status)));
		return helper.create(user.getId());
	}

	private RestTestClient csrfClient(Cookie cookie) {
		var client = client(cookie);
		var token = client.get().uri("/api/me").exchange().returnResult().getResponseCookies().getFirst("XSRF-TOKEN");
		return client.mutate()
			.defaultCookie("XSRF-TOKEN", token.getValue())
			.defaultHeader("X-XSRF-TOKEN", token.getValue())
			.build();
	}
}
