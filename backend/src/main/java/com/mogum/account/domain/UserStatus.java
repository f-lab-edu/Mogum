package com.mogum.account.domain;

/** 계정 상태 — 가입 전은 DB 상태가 아니다. */
public enum UserStatus {
	/** 가입 — 가입했다 — 머금을 쓴다. 차단을 풀어도 여기로 돌아온다 */
	ACTIVE,

	/** 차단됨 — 운영자가 차단했다 — 「나」 · 로그아웃 말고는 쓰지 못하고 스스로 풀지 못한다. 기록은 남는다 */
	BLOCKED
}
