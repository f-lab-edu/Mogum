package com.mogum.account.repository;

import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

import org.springframework.test.util.ReflectionTestUtils;

import com.mogum.account.domain.CreditEntry;
import com.mogum.account.domain.CreditEntryType;

public final class FakeCreditEntryRepository implements CreditEntryRepository {
	private final Map<Long, CreditEntry> entries = new LinkedHashMap<>();
	private long nextId = 1;
	// DB 쓰기 실패를 주입하거나 실제 레포지토리에 저장하는 통합 시험에서 쓴다.
	// @checkstyle:off — 포매터가 빈 람다 블록을 한 줄로 유지한다.
	private Consumer<CreditEntry> beforeSave = entry -> {};
	// @checkstyle:on

	public void beforeSave(Consumer<CreditEntry> action) {
		beforeSave = action;
	}

	@Override
	public <S extends CreditEntry> S save(S entry) {
		beforeSave.accept(entry);
		if (entry.getId() == null) {
			ReflectionTestUtils.setField(entry, "id", nextId++);
		}
		entries.put(entry.getId(), entry);
		return entry;
	}

	public List<CreditEntry> entries() {
		return List.copyOf(entries.values());
	}

	@Override
	public long sumUsageBetween(Instant start, Instant end) {
		// Fake에는 Auditing이 없어 시각이 빈 기록은 현재 범위로 본다. 실제 경계는 DB 통합 시험이 확인한다.
		return -entries.values().stream()
			.filter(entry -> entry.getType() == CreditEntryType.CONSUME || entry.getType() == CreditEntryType.RESTORE)
			.filter(entry -> entry.getCreatedAt() == null
				|| (!entry.getCreatedAt().isBefore(start) && entry.getCreatedAt().isBefore(end)))
			.mapToLong(CreditEntry::getAmount).sum();
	}

	@Override
	public Optional<CreditEntry> findFirstByUserIdAndJobIdOrderByIdDesc(long userId, long jobId) {
		return entries.values()
			.stream()
			.filter(entry -> entry.getUser().getId() == userId && Objects.equals(entry.getJobId(), jobId))
			.max(Comparator.comparing(CreditEntry::getId));
	}

	@Override
	public Optional<CreditEntry> findFirstByUserIdAndTypeOrderByIdDesc(long userId, CreditEntryType type) {
		return entries.values()
			.stream()
			.filter(entry -> entry.getUser().getId() == userId && entry.getType() == type)
			.max(Comparator.comparing(CreditEntry::getId));
	}
}
