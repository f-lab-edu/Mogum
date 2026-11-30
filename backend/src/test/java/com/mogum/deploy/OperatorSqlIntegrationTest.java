package com.mogum.deploy;

import static com.mogum.support.PostgresTestConfiguration.POSTGRES;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;
import org.testcontainers.containers.Container;
import org.testcontainers.images.builder.Transferable;

import com.mogum.account.domain.CreditEntry;
import com.mogum.account.domain.User;
import com.mogum.account.domain.UserFixtures;
import com.mogum.account.domain.UserStatus;
import com.mogum.account.repository.CreditEntryRepository;
import com.mogum.account.repository.UserRepository;
import com.mogum.support.IntegrationTest;
import com.mogum.support.TestSessions;

@IntegrationTest
class OperatorSqlIntegrationTest {
	private static final Path SQL = Path.of("../deploy/sql");

	@Autowired
	private UserRepository userRepository;
	@Autowired
	private CreditEntryRepository creditEntryRepository;
	@Autowired
	private JdbcTemplate jdbcTemplate;
	@Autowired
	private JdbcIndexedSessionRepository jdbcIndexedSessionRepository;

	@ParameterizedTest(name = "대상 상태 {0}")
	@EnumSource(value = UserStatus.class, names = {"BLOCKED"})
	@DisplayName("계정 삭제는 본인의 기록과 모든 세션 및 FK 속성을 지우고 다른 사람은 보존한다")
	void deletesOnlyRequestedAccountAndItsSessions(UserStatus status) throws Exception {
		// given
		var user = saveUser(status, "me@example.com");
		var other = saveUser(UserStatus.BLOCKED, "other@example.com");

		var sessions = new TestSessions(jdbcIndexedSessionRepository);
		var first = sessions.id(sessions.create(user.getId()));
		var second = sessions.id(sessions.create(user.getId()));
		var remaining = sessions.id(sessions.create(other.getId()));

		var otherUser = jdbcTemplate.queryForMap("SELECT * FROM users WHERE id = ?", other.getId());
		var otherCredits = jdbcTemplate.queryForList("SELECT * FROM credit_entries WHERE user_id = ?", other.getId());
		var otherSessions = jdbcTemplate.queryForList(
			"SELECT * FROM spring_session WHERE principal_name = ?", other.getId().toString());
		var attributesBefore = count("spring_session_attributes");

		// when
		var output = execute("delete-account.sql", user.getId(), null);

		// then
		assertThat(output).contains("DELETE 1", "DELETE 2", "COMMIT");
		assertThat(userRepository.findById(user.getId())).isEmpty();
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM credit_entries WHERE user_id = ?", Integer.class,
			user.getId())).isZero();

		assertThat(jdbcIndexedSessionRepository.findById(first)).isNull();
		assertThat(jdbcIndexedSessionRepository.findById(second)).isNull();
		assertThat(jdbcIndexedSessionRepository.findById(remaining)).isNotNull();
		assertThat(count("spring_session_attributes")).isEqualTo(attributesBefore - 2);

		assertThat(jdbcTemplate.queryForMap("SELECT * FROM users WHERE id = ?", other.getId())).isEqualTo(otherUser);
		assertThat(jdbcTemplate.queryForList("SELECT * FROM credit_entries WHERE user_id = ?", other.getId()))
			.isEqualTo(otherCredits);
		assertThat(jdbcTemplate.queryForList(
			"SELECT * FROM spring_session WHERE principal_name = ?", other.getId().toString()))
			.isEqualTo(otherSessions);
	}

	@Test
	@DisplayName("가입한 계정은 크레딧 기록과 세션 속성까지 아무것도 지우지 않는다")
	void preservesActiveAccountOnDeletion() throws Exception {
		// given
		var user = saveUser(UserStatus.ACTIVE, "me@example.com");
		new TestSessions(jdbcIndexedSessionRepository).create(user.getId());
		var before = jdbcTemplate.queryForList("SELECT * FROM users");
		var credits = jdbcTemplate.queryForList("SELECT * FROM credit_entries");
		var sessions = jdbcTemplate.queryForList("SELECT * FROM spring_session");
		var attributes = jdbcTemplate.queryForList("SELECT * FROM spring_session_attributes");

		// when
		var output = execute("delete-account.sql", user.getId(), null);

		// then
		assertThat(output.lines().filter(line -> line.startsWith("DELETE")).toList())
			.containsExactly("DELETE 0", "DELETE 0", "DELETE 0");
		assertThat(jdbcTemplate.queryForList("SELECT * FROM users")).isEqualTo(before);
		assertThat(jdbcTemplate.queryForList("SELECT * FROM credit_entries")).isEqualTo(credits);
		assertThat(jdbcTemplate.queryForList("SELECT * FROM spring_session")).isEqualTo(sessions);
		assertThat(jdbcTemplate.queryForList("SELECT * FROM spring_session_attributes"))
			.usingRecursiveComparison()
			.isEqualTo(attributes);
	}

	@Test
	@DisplayName("계정 삭제의 마지막 쓰기가 실패하면 앞서 지운 크레딧 기록과 세션 속성도 롤백된다")
	void rollsBackEntireDeletionOnFailure() throws Exception {
		// given
		var user = saveUser(UserStatus.BLOCKED, "me@example.com");

		var sessions = new TestSessions(jdbcIndexedSessionRepository);
		var sessionId = sessions.id(sessions.create(user.getId()));
		var before = jdbcTemplate.queryForList("SELECT * FROM users");
		var credits = jdbcTemplate.queryForList("SELECT * FROM credit_entries");
		var attributes = jdbcTemplate.queryForList("SELECT * FROM spring_session_attributes");

		// 마지막 DELETE 실패를 주입한다. 앱 스키마와 컨텍스트는 시험 뒤 원상복구한다.
		jdbcTemplate.execute("""
			CREATE FUNCTION fail_operator_delete() RETURNS trigger LANGUAGE plpgsql AS $$
			BEGIN RAISE EXCEPTION 'operator deletion test failure'; END $$
			""");
		try {
			jdbcTemplate.execute("""
				CREATE TRIGGER fail_operator_delete BEFORE DELETE ON users
				FOR EACH ROW EXECUTE FUNCTION fail_operator_delete()
				""");

			// when
			var result = run("delete-account.sql", user.getId(), null);

			// then
			assertThat(result.getExitCode()).isNotZero();
			assertThat(result.getStderr()).contains("operator deletion test failure");
			assertThat(result.getStdout()).contains("DELETE 1").doesNotContain("COMMIT");
			assertThat(jdbcTemplate.queryForList("SELECT * FROM users")).isEqualTo(before);
			assertThat(jdbcTemplate.queryForList("SELECT * FROM credit_entries")).isEqualTo(credits);
			assertThat(jdbcIndexedSessionRepository.findById(sessionId)).isNotNull();
			assertThat(jdbcTemplate.queryForList("SELECT * FROM spring_session_attributes"))
				.usingRecursiveComparison()
				.isEqualTo(attributes);
		} finally {
			jdbcTemplate.execute("DROP TRIGGER IF EXISTS fail_operator_delete ON users");
			jdbcTemplate.execute("DROP FUNCTION fail_operator_delete()");
		}
	}

	private User saveUser(UserStatus status, String email) {
		var user = userRepository.save(UserFixtures.withStatus(UserFixtures.user(email), status));
		creditEntryRepository.save(CreditEntry.refill(user, user.getCreditBalance()));
		return user;
	}

	private int count(String table) {
		return jdbcTemplate.queryForObject("SELECT count(*) FROM " + table, Integer.class);
	}

	private String execute(String file, long userId, String fixedNow) throws Exception {
		var result = run(file, userId, fixedNow);
		assertThat(result.getExitCode()).as(result.getStderr()).isZero();
		return result.getStdout();
	}

	private Container.ExecResult run(String file, long userId, String fixedNow) throws Exception {
		var sql = Files.readString(SQL.resolve(file));

		// 사람과 같은 파일과 psql -v 치환을 쓴다. 경계 시험에서만 now()를 고정 시각으로 바꾼다.
		if (fixedNow != null) {
			sql = sql.replace("now()", "TIMESTAMPTZ '" + fixedNow + "'");
		}

		String remote = "/tmp/mogum-operator.sql";
		POSTGRES.copyFileToContainer(Transferable.of(sql.getBytes(StandardCharsets.UTF_8)), remote);
		return POSTGRES.execInContainer("psql", "-X", "-A", "-t", "-F", "|",
			"-v", "ON_ERROR_STOP=1", "-v", "user_id=" + userId,
			"-U", POSTGRES.getUsername(), "-d", POSTGRES.getDatabaseName(), "-f", remote);
	}
}
