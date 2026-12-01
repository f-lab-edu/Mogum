package com.mogum.account.repository;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import com.mogum.account.domain.CreditEntry;
import com.mogum.account.domain.CreditEntryType;

public interface CreditEntryRepository extends Repository<CreditEntry, Long> {
	<S extends CreditEntry> S save(S entity);

	/** 서비스 전체의 씀 - 복구를 잠금 없이 한 번에 센다. 끝 시각은 포함하지 않는다. */
	@Query("""
		select coalesce(-sum(e.amount), 0) from CreditEntry e
		where e.type in (com.mogum.account.domain.CreditEntryType.CONSUME,
		com.mogum.account.domain.CreditEntryType.RESTORE)
		and e.createdAt >= :start and e.createdAt < :end
		""")
	long sumUsageBetween(Instant start, Instant end);

	Optional<CreditEntry> findFirstByUserIdAndJobIdOrderByIdDesc(long userId, long jobId);

	Optional<CreditEntry> findFirstByUserIdAndTypeOrderByIdDesc(long userId, CreditEntryType type);
}
