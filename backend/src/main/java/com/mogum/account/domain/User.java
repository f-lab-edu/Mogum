package com.mogum.account.domain;

import java.time.Instant;

import com.mogum.common.persistence.AuditedEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "users", uniqueConstraints = @UniqueConstraint(name = "users_provider_subject_key", columnNames = {
	"provider", "subject"}))
public class User extends AuditedEntity {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, columnDefinition = "text")
	private String provider;

	@Column(nullable = false, columnDefinition = "text")
	private String subject;

	@Column(nullable = false, columnDefinition = "text")
	private String email;

	@Column(nullable = false, columnDefinition = "text")
	private String name;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, columnDefinition = "text")
	private UserStatus status;

	@Column(name = "terms_agreed_at")
	private Instant termsAgreedAt;

	@Column(name = "terms_version", columnDefinition = "text")
	private String termsVersion;

	@Column(name = "credit_balance", nullable = false)
	private int creditBalance;

	@Column(name = "credit_refill_at", nullable = false)
	private Instant creditRefillAt;

	public void refillCredits(int weeklyAmount, Instant nextRefillAt) {
		creditBalance = weeklyAmount;
		creditRefillAt = nextRefillAt;
	}

	public void consumeCredits(int amount) {
		if (amount <= 0 || creditBalance < amount) {
			throw new IllegalArgumentException("invalid credit consumption");
		}
		creditBalance -= amount;
	}

	public void restoreCredits(int amount) {
		if (amount <= 0) {
			throw new IllegalArgumentException("amount must be positive");
		}
		creditBalance = Math.addExact(creditBalance, amount);
	}

	public static User join(String provider, String subject, String email, String name,
		int creditBalance, Instant creditRefillAt, Instant termsAgreedAt, String termsVersion) {
		var user = new User();
		user.provider = provider;
		user.subject = subject;
		user.email = email;
		user.name = name;
		user.status = UserStatus.ACTIVE;
		user.creditBalance = creditBalance;
		user.creditRefillAt = creditRefillAt;
		user.termsAgreedAt = termsAgreedAt;
		user.termsVersion = termsVersion;
		return user;
	}
}
