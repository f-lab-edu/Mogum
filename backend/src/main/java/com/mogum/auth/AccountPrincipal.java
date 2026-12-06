package com.mogum.auth;

import java.io.Serializable;

import com.mogum.account.domain.UserStatus;

/** 요청 인증의 두 종류. 회원 상태는 매 요청 DB에서 읽고, 가입 전 신원만 세션에 저장한다. */
public sealed interface AccountPrincipal {
	String NOT_JOINED_SESSION_ATTRIBUTE = "mogum.notJoinedAccount";

	String email();

	String name();

	record Member(long userId, String email, String name, UserStatus status) implements AccountPrincipal {
	}

	record NotJoined(String provider, String subject, String email, String name)
		implements
			AccountPrincipal,
			Serializable {
	}
}
