package com.mogum.account.service;

import java.time.Clock;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mogum.account.domain.CreditEntry;
import com.mogum.account.domain.CreditRefillSchedule;
import com.mogum.account.domain.User;
import com.mogum.account.repository.CreditEntryRepository;
import com.mogum.account.repository.UserRepository;
import com.mogum.auth.AccountPrincipal;
import com.mogum.common.api.ApiException;
import com.mogum.common.api.ErrorCode;
import com.mogum.config.CreditProperties;
import com.mogum.config.TermsProperties;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ApplyService {
	private final UserRepository userRepository;
	private final CreditEntryRepository creditEntryRepository;
	private final CreditProperties creditProperties;
	private final TermsProperties termsProperties;
	private final Clock clock;

	@Transactional
	public AccountPrincipal.Member apply(AccountPrincipal principal) {
		User user = switch (principal) {
			case AccountPrincipal.Member member -> userRepository.findById(member.userId())
				.orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED));
			case AccountPrincipal.NotApplied identity -> {
				// 조회 전에 잠근다. 기다린 요청은 앞선 트랜잭션이 커밋한 행을 읽는다.
				userRepository.lockIdentity(identity.provider(), identity.subject());
				yield userRepository.findByProviderAndSubject(identity.provider(), identity.subject())
					.orElseGet(() -> {
						var now = clock.instant();
						var joined = userRepository.save(User.join(
							identity.provider(), identity.subject(), identity.email(),
							identity.name(), creditProperties.weeklyAmount(), CreditRefillSchedule.nextRefillAt(now),
							now, termsProperties.version()));
						creditEntryRepository.save(CreditEntry.refill(joined, creditProperties.weeklyAmount()));
						return joined;
					});
			}
		};

		return new AccountPrincipal.Member(user.getId(), user.getEmail(), user.getName(), user.getStatus());
	}
}
