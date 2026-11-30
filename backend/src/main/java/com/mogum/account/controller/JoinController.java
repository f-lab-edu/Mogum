package com.mogum.account.controller;

import java.util.Collections;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.mogum.account.dto.JoinRequest;
import com.mogum.account.dto.MeResponse;
import com.mogum.account.service.JoinService;
import com.mogum.account.service.MeReadService;
import com.mogum.auth.AccountPrincipal;
import com.mogum.common.api.ApiResponse;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
public class JoinController {
	private final JoinService joinService;
	private final MeReadService meReadService;

	@PostMapping("/api/account/join")
	public ApiResponse<MeResponse> join(
		@Valid
		@RequestBody
		JoinRequest body,
		@AuthenticationPrincipal
		AccountPrincipal principal,
		HttpServletRequest request) {
		var member = joinService.join(principal);

		// 서비스의 트랜잭션이 커밋된 뒤에만 신원 세션을 회원 세션으로 바꾼다.
		if (principal instanceof AccountPrincipal.NotJoined) {
			var session = request.getSession(false);
			request.changeSessionId();
			Collections.list(session.getAttributeNames()).forEach(session::removeAttribute);
			session.setAttribute(FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME,
				Long.toString(member.userId()));
		}

		return ApiResponse.of(meReadService.read(member));
	}
}
