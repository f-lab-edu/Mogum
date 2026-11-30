package com.mogum.account.repository;

import static com.mogum.support.PostgresTestConfiguration.POSTGRES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class OpenSignupAccountMigrationTest {
	@Test
	@DisplayName("V13은 옛 계정을 가입과 차단으로 옮기고 빈 다음 채움만 채우며 약관 동의는 비워 둔다")
	void migratesLegacyAccountsWithoutInventingTermsAgreement() {
		// given
		try (var database = new MigrationDatabase()) {
			var jdbc = database.jdbcTemplate;
			for (var status : new String[] {"APPLIED", "APPROVED", "REJECTED"}) {
				database.insertLegacyUser(status);
			}
			var identity = jdbc.queryForList("SELECT id, provider, subject, email, name, credit_balance, created_at "
				+ "FROM users ORDER BY id");
			var earliest = jdbc.queryForObject("SELECT now()", Timestamp.class).toInstant();

			// when
			database.flyway("13").migrate();

			// then
			var latest = jdbc.queryForObject("SELECT now()", Timestamp.class).toInstant();
			assertThat(jdbc.queryForList("SELECT status FROM users ORDER BY id", String.class))
				.containsExactly("ACTIVE", "ACTIVE", "BLOCKED");
			assertThat(jdbc.queryForList("SELECT id, provider, subject, email, name, credit_balance, created_at "
				+ "FROM users ORDER BY id")).isEqualTo(identity);
			assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns "
				+ "WHERE table_schema = ? AND table_name = 'users' AND column_name = 'approved_at'",
				Integer.class, database.schema)).isZero();
			assertThat(jdbc.queryForObject("SELECT credit_refill_at FROM users WHERE subject = 'APPROVED'",
				Timestamp.class).toInstant()).isEqualTo(Instant.parse("2026-12-01T19:00:00Z"));
			for (var row : jdbc.queryForList("SELECT * FROM users ORDER BY id")) {
				var updated = ((Timestamp)row.get("updated_at")).toInstant();
				assertThat(updated).isBetween(earliest, latest)
					.isAfter(((Timestamp)row.get("created_at")).toInstant());
				assertThat(row.get("terms_agreed_at")).isNull();
				assertThat(row.get("terms_version")).isNull();
				if (!row.get("subject").equals("APPROVED")) {
					var expected = updated.atZone(java.time.ZoneId.of("Asia/Seoul"))
						.minusHours(4).toLocalDate().plusDays(7).atTime(4, 0)
						.atZone(java.time.ZoneId.of("Asia/Seoul")).toInstant();
					assertThat(((Timestamp)row.get("credit_refill_at")).toInstant()).isEqualTo(expected);
				}
			}
		}
	}

	@Test
	@DisplayName("모르는 옛 계정 상태가 있으면 V13을 명시적 예외로 중단하고 행과 스키마를 보존한다")
	void rejectsUnknownStatusWithoutPartialMigration() {
		// given
		try (var database = new MigrationDatabase()) {
			database.jdbcTemplate.execute("ALTER TABLE users DROP CONSTRAINT users_status_check");
			database.insertLegacyUser("UNKNOWN");
			var before = database.jdbcTemplate.queryForList("SELECT * FROM users");
			var flyway = database.flyway("13");

			// when & then
			assertThatThrownBy(flyway::migrate).isInstanceOf(FlywayException.class)
				.hasStackTraceContaining("Unsupported legacy user status");
			assertThat(database.jdbcTemplate.queryForList("SELECT * FROM users")).isEqualTo(before);
			assertThat(flyway.info().current().getVersion().toString()).isEqualTo("12");
		}
	}

	@ParameterizedTest(name = "약관 위반 {0}")
	@ValueSource(strings = {"terms_agreed_at = now()", "terms_version = 'draft'",
		"terms_agreed_at = now(), terms_version = ''", "terms_agreed_at = now(), terms_version = '  '"})
	@DisplayName("약관 한 칸만 채우거나 버전을 빈 글로 넣으면 CHECK가 막는다")
	void rejectsIncompleteOrBlankTerms(String assignment) {
		// given
		try (var database = new MigrationDatabase()) {
			database.insertLegacyUser("APPLIED");
			database.flyway("13").migrate();
			// when & then
			assertThatThrownBy(() -> database.jdbcTemplate.update(
				"UPDATE users SET " + assignment + ", updated_at = now()"))
				.hasRootCauseInstanceOf(java.sql.SQLException.class)
				.hasMessageContaining("check constraint");
		}
	}

	@Test
	@DisplayName("V13 이후 다음 채움이 빈 계정을 넣으면 NOT NULL이 막는다")
	void rejectsMissingCreditRefillAt() {
		// given
		try (var database = new MigrationDatabase()) {
			database.flyway("13").migrate();
			// when & then
			assertThatThrownBy(() -> database.jdbcTemplate.update("""
				INSERT INTO users (provider, subject, email, name, status, credit_balance, created_at, updated_at)
				VALUES ('google', 'new', 'new@example.com', '이름', 'ACTIVE', 25, now(), now())
				"""))
				.hasMessageContaining("credit_refill_at").hasMessageContaining("not-null constraint");
		}
	}

	@ParameterizedTest(name = "옮기는 시각 {0} → 다음 채움 {1}")
	@CsvSource({"2026-11-30T18:59:59Z,2026-12-06T19:00:00Z",
		"2026-11-30T19:00:00Z,2026-12-07T19:00:00Z"})
	@DisplayName("V13의 실제 식은 서울 새벽 4시 양쪽에서 옮기는 날짜를 하루 다르게 센다")
	void calculatesRefillAcrossSeoulDayBoundary(String time, String expected) throws Exception {
		// given
		try (var database = new MigrationDatabase();
			var resource = getClass().getResourceAsStream("/db/migration/V13__open_signup_account.sql")) {
			database.insertLegacyUser("APPLIED");
			assertThat(resource).isNotNull();
			var sql = new String(resource.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
				.replace("now()", "TIMESTAMPTZ '" + time + "'");
			// when
			database.jdbcTemplate.execute(sql);
			// then
			assertThat(database.jdbcTemplate.queryForObject("SELECT credit_refill_at FROM users", Timestamp.class)
				.toInstant()).isEqualTo(Instant.parse(expected));
		}
	}

	private static final class MigrationDatabase implements AutoCloseable {
		private final JdbcTemplate adminJdbcTemplate = new JdbcTemplate(new DriverManagerDataSource(
			POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
		private final String schema = "account_migration_" + UUID.randomUUID().toString().replace("-", "");
		private final String url = POSTGRES.getJdbcUrl() + (POSTGRES.getJdbcUrl().contains("?") ? "&" : "?")
			+ "currentSchema=" + schema + ",public";
		private final JdbcTemplate jdbcTemplate = new JdbcTemplate(new DriverManagerDataSource(
			url, POSTGRES.getUsername(), POSTGRES.getPassword()));

		private MigrationDatabase() {
			adminJdbcTemplate.execute("CREATE EXTENSION IF NOT EXISTS vector WITH SCHEMA public");
			adminJdbcTemplate.execute("CREATE SCHEMA " + schema);
			flyway("12").migrate();
		}

		private void insertLegacyUser(String status) {
			// @checkstyle:off — 텍스트 블록의 공백 들여쓰기를 보존한다.
			jdbcTemplate.update("""
				INSERT INTO users (provider, subject, email, name, status, approved_at,
				    credit_balance, credit_refill_at, created_at, updated_at)
				VALUES ('google', ?, 'me@example.com', '이름', ?,
				    CASE WHEN ? = 'APPROVED' THEN TIMESTAMPTZ '2026-11-01T00:00:00Z' END, 17,
				    CASE WHEN ? = 'APPROVED' THEN TIMESTAMPTZ '2026-12-01T19:00:00Z' END,
				    '2026-10-01T00:00:00Z', '2026-10-01T00:00:00Z')
				""", status, status, status, status);
			// @checkstyle:on
		}

		private Flyway flyway(String target) {
			var configuration = Flyway.configure()
				.dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword())
				.defaultSchema(schema)
				.schemas(schema);
			if (target != null) {
				configuration.target(target);
			}

			return configuration.load();
		}

		@Override
		public void close() {
			adminJdbcTemplate.execute("DROP SCHEMA " + schema + " CASCADE");
		}
	}
}
