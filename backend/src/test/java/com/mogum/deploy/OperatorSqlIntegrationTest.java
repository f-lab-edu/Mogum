package com.mogum.deploy;

import static com.mogum.support.PostgresTestConfiguration.POSTGRES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.Container;
import org.testcontainers.images.builder.Transferable;

import com.mogum.account.domain.CreditEntry;
import com.mogum.account.domain.User;
import com.mogum.account.domain.UserFixtures;
import com.mogum.account.domain.UserStatus;
import com.mogum.account.repository.CreditEntryRepository;
import com.mogum.account.repository.UserRepository;
import com.mogum.card.domain.Rating;
import com.mogum.card.service.CardCommandService;
import com.mogum.card.service.LessonCardWriter;
import com.mogum.card.service.LessonCardWriter.NewCard;
import com.mogum.card.service.LessonCardWriter.NewConcept;
import com.mogum.common.time.SeoulClock;
import com.mogum.course.domain.CourseFixtures;
import com.mogum.course.domain.CourseStatus;
import com.mogum.course.domain.LessonFixtures;
import com.mogum.course.domain.Material;
import com.mogum.course.domain.RoadmapFixtures;
import com.mogum.course.repository.CourseRepository;
import com.mogum.course.repository.LessonRepository;
import com.mogum.course.repository.MaterialRepository;
import com.mogum.course.repository.RoadmapRepository;
import com.mogum.course.service.LessonCommandService;
import com.mogum.generation.call.LlmCallWriter;
import com.mogum.generation.call.domain.LlmCallOutcome;
import com.mogum.generation.call.domain.LlmCallType;
import com.mogum.job.domain.GenerationJobFixtures;
import com.mogum.job.domain.JobErrorType;
import com.mogum.job.domain.JobStatus;
import com.mogum.job.repository.GenerationJobRepository;
import com.mogum.support.IntegrationTest;
import com.mogum.support.TestClock;
import com.mogum.support.TestSessions;

@IntegrationTest
class OperatorSqlIntegrationTest {
	private static final Path SQL = Path.of("../deploy/sql");
	private static final List<String> TABLES = List.of("generation_jobs", "reviews", "card_concepts", "cards",
		"materials", "lessons", "courses", "roadmaps", "concepts", "credit_entries", "users");

	@Autowired
	private UserRepository userRepository;
	@Autowired
	private CreditEntryRepository creditEntryRepository;
	@Autowired
	private JdbcTemplate jdbcTemplate;
	@Autowired
	private JdbcIndexedSessionRepository jdbcIndexedSessionRepository;

	@Autowired
	private CourseRepository courseRepository;
	@Autowired
	private RoadmapRepository roadmapRepository;
	@Autowired
	private LessonRepository lessonRepository;
	@Autowired
	private MaterialRepository materialRepository;
	@Autowired
	private GenerationJobRepository generationJobRepository;
	@Autowired
	private LessonCardWriter lessonCardWriter;
	@Autowired
	private LessonCommandService lessonCommandService;
	@Autowired
	private CardCommandService cardCommandService;
	@Autowired
	private LlmCallWriter llmCallWriter;
	@Autowired
	private PlatformTransactionManager platformTransactionManager;
	@Autowired
	private TestClock testClock;
	@Autowired
	private DataSource dataSource;

	@Test
	@DisplayName("차단은 상태와 수정 시각만 바꾸고 받은 작업과 세션은 보존한다")
	void blocksActiveAccountWithoutDeletingJobsOrSessions() throws Exception {
		// given
		var user = content(UserStatus.ACTIVE, "me@example.com");
		new TestSessions(jdbcIndexedSessionRepository).create(user.getId());
		var before = jdbcTemplate.queryForMap("SELECT * FROM users WHERE id = ?", user.getId());
		var jobs = jdbcTemplate.queryForList("SELECT * FROM generation_jobs ORDER BY id");
		var credits = jdbcTemplate.queryForList("SELECT * FROM credit_entries ORDER BY id");
		var sessions = jdbcTemplate.queryForList("SELECT * FROM spring_session");
		var attributes = jdbcTemplate.queryForList("SELECT * FROM spring_session_attributes");

		// when
		var output = execute("block-account.sql", user.getId(), "2026-12-01T00:00:00Z");

		// then
		assertThat(output).contains("UPDATE 1");
		var after = jdbcTemplate.queryForMap("SELECT * FROM users WHERE id = ?", user.getId());
		assertThat(after.get("status")).isEqualTo("BLOCKED");
		assertThat(((Timestamp)after.get("updated_at")).toInstant())
			.isEqualTo(Instant.parse("2026-12-01T00:00:00Z"));
		after.remove("status");
		after.remove("updated_at");
		before.remove("status");
		before.remove("updated_at");
		assertThat(after).isEqualTo(before);
		assertThat(jdbcTemplate.queryForList("SELECT * FROM generation_jobs ORDER BY id")).isEqualTo(jobs);
		assertThat(jdbcTemplate.queryForList("SELECT * FROM credit_entries ORDER BY id")).isEqualTo(credits);
		assertThat(jdbcTemplate.queryForList("SELECT * FROM spring_session")).isEqualTo(sessions);
		assertThat(jdbcTemplate.queryForList("SELECT * FROM spring_session_attributes"))
			.usingRecursiveComparison().isEqualTo(attributes);
	}

	@Test
	@DisplayName("차단 풀기는 상태와 수정 시각만 바꾸고 잔액과 기록 및 다음 채움 시각은 보존한다")
	void unblocksWithoutRefillingCredits() throws Exception {
		// given
		var user = saveUser(UserStatus.BLOCKED, "me@example.com");
		var before = jdbcTemplate.queryForMap("SELECT * FROM users WHERE id = ?", user.getId());
		var credits = jdbcTemplate.queryForList("SELECT * FROM credit_entries ORDER BY id");

		// when
		var output = execute("unblock-account.sql", user.getId(), "2026-12-20T00:00:00Z");

		// then
		assertThat(output).contains("UPDATE 1");
		var after = jdbcTemplate.queryForMap("SELECT * FROM users WHERE id = ?", user.getId());
		assertThat(after.get("status")).isEqualTo("ACTIVE");
		assertThat(((Timestamp)after.get("updated_at")).toInstant())
			.isEqualTo(Instant.parse("2026-12-20T00:00:00Z"));
		after.remove("status");
		after.remove("updated_at");
		before.remove("status");
		before.remove("updated_at");
		assertThat(after).isEqualTo(before);
		assertThat(jdbcTemplate.queryForList("SELECT * FROM credit_entries ORDER BY id")).isEqualTo(credits);
	}

	@ParameterizedTest(name = "대상 상태 {0}")
	@EnumSource(UserStatus.class)
	@DisplayName("이미 목표 상태면 수정 시각과 다른 사람까지 아무것도 바꾸지 않는다")
	void preservesAccountAlreadyInTargetState(UserStatus status) throws Exception {
		// given
		var user = saveUser(status, "me@example.com");
		saveUser(status == UserStatus.ACTIVE ? UserStatus.BLOCKED : UserStatus.ACTIVE, "other@example.com");
		var before = snapshot();
		var file = status == UserStatus.BLOCKED ? "block-account.sql" : "unblock-account.sql";

		// when
		var output = execute(file, user.getId(), "2026-12-01T00:00:00Z");

		// then
		assertThat(output).contains("UPDATE 0");
		assertThat(snapshot()).isEqualTo(before);
	}

	@Test
	@DisplayName("이메일 찾기는 해당 계정의 ID와 상태 및 가입 시각만 반환한다")
	void findsOnlyRequestedEmailWithoutChangingData() throws Exception {
		// given
		var user = saveUser(UserStatus.BLOCKED, "o'hara@example.com");
		saveUser(UserStatus.ACTIVE, "other@example.com");
		var before = snapshot();

		// when
		var output = run("find-account.sql", "email=" + user.getEmail(), null);

		// then
		assertThat(output.getExitCode()).as(output.getStderr()).isZero();
		assertThat(output.getStdout().strip()).isEqualTo(user.getId() + "|BLOCKED|2026-11-08 00:00:00+00");
		assertThat(output.getStdout()).doesNotContain("other@example.com");
		assertThat(snapshot()).isEqualTo(before);
	}

	@ParameterizedTest(name = "이번 달 경계 {0}")
	@ValueSource(strings = {"2026-12-01T03:59:59.999999+09:00", "2026-12-01T04:00:00+09:00",
		"2027-01-01T03:59:59.999999+09:00", "2027-01-01T04:00:00+09:00"})
	@DisplayName("사용량은 서울 1일 4시부터 다음 경계 전까지 씀과 복구만 합치고 상위 20개를 내림차순으로 보인다")
	void reportsMonthlyUsageAndTopTwenty(String now) throws Exception {
		// given
		var instant = Instant.parse(now);
		var start = SeoulClock.startOfMonth(instant);
		var end = SeoulClock.startOfNextMonth(instant);
		var expected = new ArrayList<String>();
		expected.add("253");
		for (int amount = 22; amount >= 1; amount--) {
			var user = saveUser(amount % 2 == 0 ? UserStatus.BLOCKED : UserStatus.ACTIVE,
				"user" + amount + "@example.com");
			credit(user, "CONSUME", -amount - 3, start);
			credit(user, "RESTORE", 3, end.minusNanos(1000));
			credit(user, "REFILL", 1000, start);
			credit(user, "CONSUME", -1000, start.minusNanos(1000));
			credit(user, "CONSUME", -2000, end);
			if (amount >= 3) {
				expected.add(user.getId() + "|" + user.getStatus() + "|" + amount);
			}
		}
		var before = snapshot();

		// when
		var output = execute("usage.sql", 0, now);

		// then
		assertThat(output.lines().filter(line -> line.matches("-?\\d+(\\|.*)?")).toList())
			.containsExactlyElementsOf(expected);
		assertThat(snapshot()).isEqualTo(before);
	}

	@Test
	@DisplayName("이번 달 기록이 없으면 전체 사용량은 0이고 상위 계정은 없다")
	void reportsZeroWithoutMonthlyUsage() throws Exception {
		// given
		saveUser(UserStatus.ACTIVE, "me@example.com");

		// when
		var output = execute("usage.sql", 0, "2026-12-01T04:00:00+09:00");

		// then
		assertThat(output.lines().filter(line -> line.matches("-?\\d+(\\|.*)?")).toList())
			.containsExactly("0");
	}

	@ParameterizedTest(name = "대상 상태 {0}")
	@EnumSource(value = UserStatus.class, names = {"BLOCKED"})
	@DisplayName("계정 삭제는 본인의 기록과 모든 세션 및 FK 속성을 지우고 다른 사람은 보존한다")
	void deletesOnlyRequestedAccountAndItsSessions(UserStatus status) throws Exception {
		// given
		var other = content(UserStatus.BLOCKED, "other@example.com");
		var otherData = snapshot();
		var otherCalls = jdbcTemplate.queryForList("SELECT * FROM llm_calls ORDER BY id");
		var user = content(status, "me@example.com");
		var ownCalls = jdbcTemplate.queryForList("SELECT * FROM llm_calls WHERE user_id = ? ORDER BY id", user.getId());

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
		assertThat(snapshot()).isEqualTo(otherData);
		assertThat(jdbcTemplate.queryForList("SELECT * FROM llm_calls WHERE user_id = ? ORDER BY id", other.getId()))
			.isEqualTo(otherCalls);
		for (var call : ownCalls) {
			call.put("job_id", null);
			call.put("user_id", null);
		}
		assertThat(jdbcTemplate.queryForList("SELECT * FROM llm_calls WHERE user_id IS NULL ORDER BY id"))
			.isEqualTo(ownCalls);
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
		var user = content(UserStatus.ACTIVE, "me@example.com");
		var data = snapshot();
		var calls = jdbcTemplate.queryForList("SELECT * FROM llm_calls ORDER BY id");
		new TestSessions(jdbcIndexedSessionRepository).create(user.getId());
		var before = jdbcTemplate.queryForList("SELECT * FROM users");
		var credits = jdbcTemplate.queryForList("SELECT * FROM credit_entries");
		var sessions = jdbcTemplate.queryForList("SELECT * FROM spring_session");
		var attributes = jdbcTemplate.queryForList("SELECT * FROM spring_session_attributes");

		// when
		var output = execute("delete-account.sql", user.getId(), null);

		// then
		assertThat(output.lines().filter(line -> line.startsWith("DELETE")).toList())
			.hasSize(12).allMatch("DELETE 0"::equals);
		assertThat(snapshot()).isEqualTo(data);
		assertThat(jdbcTemplate.queryForList("SELECT * FROM llm_calls ORDER BY id")).isEqualTo(calls);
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
		var user = content(UserStatus.BLOCKED, "me@example.com");
		var data = snapshot();
		var calls = jdbcTemplate.queryForList("SELECT * FROM llm_calls ORDER BY id");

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
			assertThat(snapshot()).isEqualTo(data);
			assertThat(jdbcTemplate.queryForList("SELECT * FROM llm_calls ORDER BY id")).isEqualTo(calls);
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

	@Test
	@DisplayName("운영자 삭제는 워커가 잡은 작업을 기다릴 때 사용자 행을 먼저 잡지 않는다")
	void locksJobsBeforeUserDuringDeletion() throws Exception {
		// given
		var user = saveUser(UserStatus.BLOCKED, "me@example.com");
		var job = generationJobRepository.save(GenerationJobFixtures.newCourse(user.getId(),
			CourseFixtures.single(user.getId()).getInput()));
		try (var connection = dataSource.getConnection();
			var executor = Executors.newSingleThreadExecutor()) {
			connection.setAutoCommit(false);
			try (var statement = connection.createStatement()) {
				statement.executeQuery("SELECT id FROM generation_jobs WHERE id = " + job.getId() + " FOR UPDATE")
					.close();
				int backendId;
				try (var rows = statement.executeQuery("SELECT pg_backend_pid()")) {
					rows.next();
					backendId = rows.getInt(1);
				}
				// when
				var deletion = executor.submit(() -> run("delete-account.sql", user.getId(), null));
				try {
					await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(jdbcTemplate.queryForObject(
						"SELECT count(*) FROM pg_stat_activity WHERE ? = ANY(pg_blocking_pids(pid))",
						Integer.class, backendId)).isEqualTo(1));
					// then — 작업 대기 중에도 워커는 사용자 행을 잡을 수 있다.
					statement.executeQuery("SELECT id FROM users WHERE id = " + user.getId() + " FOR UPDATE NOWAIT")
						.close();
				} finally {
					connection.rollback();
				}
				var result = deletion.get(10, TimeUnit.SECONDS);
				assertThat(result.getExitCode()).as(result.getStderr()).isZero();
				assertThat(userRepository.findById(user.getId())).isEmpty();
			}
		}
	}

	private User content(UserStatus status, String email) {
		var user = saveUser(status, email);
		long userId = user.getId();
		var roadmap = roadmapRepository.save(RoadmapFixtures.roadmap(userId));
		var course = courseRepository.save(CourseFixtures.withStatus(CourseFixtures.inRoadmap(roadmap, 1,
			"코스", "계획", List.of()), CourseStatus.LEARNING));
		var single = courseRepository.save(CourseFixtures.withStatus(CourseFixtures.single(userId),
			CourseStatus.LEARNING));
		courseRepository.save(CourseFixtures.inRoadmap(roadmap, 2, "짜기 전", "계획", List.of()));
		for (var parent : List.of(single, course)) {
			var lesson = lessonRepository.save(LessonFixtures.lesson(parent, 1));
			materialRepository.save(Material.write(lesson, "강의 본문"));
			new TransactionTemplate(platformTransactionManager).executeWithoutResult(tx -> lessonCardWriter
				.writeLessonCards(userId, lesson.getId(), List.of(new NewCard("질문", "답", List.of(
					new NewConcept("개념", "정의", new float[] {1, 0}))))));
			lessonCommandService.complete(userId, lesson.getId());
			long cardId = jdbcTemplate.queryForObject("SELECT id FROM cards WHERE lesson_id = ?", Long.class,
				lesson.getId());
			cardCommandService.review(userId, cardId, Rating.AGAIN);
		}
		for (var jobStatus : JobStatus.values()) {
			var job = GenerationJobFixtures.newCourse(userId, single.getInput());
			if (jobStatus == JobStatus.FAILED) {
				GenerationJobFixtures.failed(job, JobErrorType.INVALID_OUTPUT);
			}
			job = generationJobRepository.save(job);
			if (jobStatus == JobStatus.RUNNING) {
				GenerationJobFixtures.running(jdbcTemplate, job.getId(), 1, testClock.instant(),
					testClock.instant().plusSeconds(600));
			} else if (jobStatus == JobStatus.SUCCEEDED) {
				GenerationJobFixtures.succeeded(jdbcTemplate, job.getId(), course.getId(), null, null,
					testClock.instant());
			}
			creditEntryRepository.save(CreditEntry.consume(user, job.getId(), 1));
			long callId = llmCallWriter.start(job.getId(), userId, job.getType(), LlmCallType.CHAT, "test-model");
			llmCallWriter.finish(callId, LlmCallOutcome.SUCCEEDED, 100, 20, new BigDecimal("0.01"), 50);
		}
		return user;
	}

	private List<List<Map<String, Object>>> snapshot() {
		return TABLES.stream().map(table -> jdbcTemplate.queryForList("SELECT * FROM " + table + " ORDER BY 1, 2"))
			.toList();
	}

	private void credit(User user, String type, int amount, Instant at) {
		jdbcTemplate.update("""
			INSERT INTO credit_entries (user_id, type, amount, created_at, updated_at)
			VALUES (?, ?, ?, ?::timestamptz, ?::timestamptz)
			""", user.getId(), type, amount, at.toString(), at.toString());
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
		return run(file, "user_id=" + userId, fixedNow);
	}

	private Container.ExecResult run(String file, String variable, String fixedNow) throws Exception {
		var sql = Files.readString(SQL.resolve(file));

		// 사람과 같은 파일과 psql -v 치환을 쓴다. 경계 시험에서만 now()를 고정 시각으로 바꾼다.
		if (fixedNow != null) {
			sql = sql.replace("now()", "TIMESTAMPTZ '" + fixedNow + "'");
		}

		String remote = "/tmp/mogum-operator.sql";
		POSTGRES.copyFileToContainer(Transferable.of(sql.getBytes(StandardCharsets.UTF_8)), remote);
		return POSTGRES.execInContainer("psql", "-X", "-A", "-t", "-F", "|",
			"-v", "ON_ERROR_STOP=1", "-v", variable,
			"-U", POSTGRES.getUsername(), "-d", POSTGRES.getDatabaseName(), "-f", remote);
	}
}
