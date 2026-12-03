package pt.layerone.membiq.mfa;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.layerone.membiq.audit.AuditService;
import pt.layerone.membiq.common.ApiException;
import pt.layerone.membiq.common.Db;
import pt.layerone.membiq.common.RateLimiter;
import pt.layerone.membiq.identity.MembiqPrincipal;
import pt.layerone.membiq.identity.MembiqSecurityProperties;
import pt.layerone.membiq.identity.UserRepository;

/**
 * TOTP enrolment, challenge verification, recovery codes and resets (plan D5, ADR 0002).
 * Failed challenges feed the same lockout counter as failed passwords, so a stolen password cannot be used to guess
 * 6-digit codes.
 */
@Service
public class MfaService {

	static final String ISSUER = "Membiq";

	private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

	private static final int RECOVERY_CODES = 10;

	private final JdbcClient jdbc;

	private final TotpService totp;

	private final SecretCipher cipher;

	private final UserRepository users;

	private final PasswordEncoder encoder;

	private final AuditService audit;

	private final MembiqSecurityProperties properties;

	private final Clock clock;

	private final RateLimiter confirmLimiter;

	private final SecureRandom random = new SecureRandom();

	MfaService(JdbcClient jdbc, TotpService totp, SecretCipher cipher, UserRepository users, PasswordEncoder encoder,
			AuditService audit, MembiqSecurityProperties properties, Clock clock) {
		this.jdbc = jdbc;
		this.totp = totp;
		this.cipher = cipher;
		this.users = users;
		this.encoder = encoder;
		this.audit = audit;
		this.properties = properties;
		this.clock = clock;
		this.confirmLimiter = new RateLimiter(10, Duration.ofMinutes(15), clock);
	}

	public record Enrolment(String secret, String otpauthUri) {
	}

	/** Starts (or restarts) enrolment. Refused once a factor is confirmed: that needs an audited reset. */
	@Transactional
	public Enrolment beginEnrolment(MembiqPrincipal principal) {
		UserRepository.UserRecord user = this.users.findById(principal.userId()).orElseThrow();
		if (user.mfaEnabled()) {
			throw ApiException.conflict("MFA_ALREADY_ENROLLED",
					"A autenticação de dois fatores já está ativa. Peça a um proprietário para a repor.");
		}
		// A pending (unconfirmed) secret is reused, so a reload, a double render or a concurrent request cannot
		// invalidate the QR code the user already scanned. It is replaced only by a reset.
		this.jdbc.sql("""
				insert into mfa_totp (user_id, secret_encrypted, confirmed_at, last_used_step, created_at)
				values (:u, :secret, null, 0, :now)
				on conflict (user_id) do nothing
				""")
			.param("u", principal.userId())
			.param("secret", this.cipher.encrypt(principal.userId(), this.totp.newSecret()))
			.param("now", Db.ts(this.clock.instant()))
			.update();
		byte[] secret = this.jdbc.sql("select secret_encrypted from mfa_totp where user_id = :u and confirmed_at is null")
			.param("u", principal.userId())
			.query((rs, n) -> rs.getBytes("secret_encrypted"))
			.optional()
			.map((stored) -> this.cipher.decrypt(principal.userId(), stored))
			.orElseThrow(() -> ApiException.conflict("MFA_ALREADY_ENROLLED",
					"A autenticação de dois fatores já está ativa. Peça a um proprietário para a repor."));
		return new Enrolment(this.totp.toBase32(secret),
				this.totp.otpauthUri(ISSUER, principal.email(), secret));
	}

	/** Confirms enrolment with a first valid code and returns the one-time recovery codes (shown once). */
	@Transactional
	public List<String> confirmEnrolment(MembiqPrincipal principal, String code) {
		this.confirmLimiter.check(principal.userId().toString());
		Instant now = this.clock.instant();
		byte[] secret = this.jdbc.sql("select secret_encrypted from mfa_totp where user_id = :u and confirmed_at is null")
			.param("u", principal.userId())
			.query((rs, n) -> rs.getBytes("secret_encrypted"))
			.optional()
			.map((stored) -> this.cipher.decrypt(principal.userId(), stored))
			.orElseThrow(() -> ApiException.badRequest("MFA_ENROLMENT_NOT_STARTED",
					"Inicie a configuração da autenticação de dois fatores primeiro."));
		OptionalLong step = this.totp.matchStep(secret, code, now);
		if (step.isEmpty()) {
			throw invalidCode();
		}
		this.jdbc.sql("update mfa_totp set confirmed_at = :now, last_used_step = :step where user_id = :u")
			.param("now", Db.ts(now))
			.param("step", step.getAsLong())
			.param("u", principal.userId())
			.update();
		this.users.setMfaEnabled(principal.userId(), true, false, now);
		List<String> codes = replaceRecoveryCodes(principal.userId(), now);
		this.audit.record(principal.organizationId(), principal.userId(), "MFA_ENROLLED", "USER", principal.userId(),
				Map.of("recoveryCodesRemaining", codes.size()));
		return codes;
	}

	/** Replaces the recovery codes; callers must already require a verified TOTP factor. */
	@Transactional
	public List<String> regenerateRecoveryCodes(MembiqPrincipal principal) {
		Instant now = this.clock.instant();
		List<String> codes = replaceRecoveryCodes(principal.userId(), now);
		this.audit.record(principal.organizationId(), principal.userId(), "MFA_RECOVERY_CODES_REGENERATED", "USER",
				principal.userId(), Map.of("recoveryCodesRemaining", codes.size()));
		return codes;
	}

	/**
	 * Verifies a TOTP code or a recovery code for the second factor. Throws when the account is locked or the code is
	 * wrong; wrong codes count toward the lockout.
	 */
	@Transactional(noRollbackFor = ApiException.class)
	public void verifyChallenge(MembiqPrincipal principal, String submitted) {
		Instant now = this.clock.instant();
		UserRepository.UserRecord user = this.users.findById(principal.userId()).orElseThrow();
		if (user.lockedUntil() != null && user.lockedUntil().isAfter(now)) {
			throw lockedException(user.lockedUntil());
		}
		boolean ok = false;
		String normalised = submitted == null ? "" : submitted.strip();
		if (normalised.matches("\\d{6}")) {
			ok = verifyTotp(principal.userId(), normalised, now);
		}
		else if (!normalised.isEmpty()) {
			ok = consumeRecoveryCode(principal, normalised, now);
		}
		if (!ok) {
			Optional<Instant> lock = this.users.registerFailure(principal.userId(), this.properties.maxFailedAttempts(),
					now.plus(this.properties.lockoutDuration()), now);
			this.audit.record(principal.organizationId(), principal.userId(),
					lock.isPresent() ? "ACCOUNT_LOCKED" : "MFA_CHALLENGE_FAILED", "USER", principal.userId(),
					Map.of("outcome", "FAILED"));
			if (lock.isPresent()) {
				throw lockedException(lock.get());
			}
			throw invalidCode();
		}
		this.users.registerSuccess(principal.userId(), now, false);
	}

	private boolean verifyTotp(UUID userId, String code, Instant now) {
		Optional<byte[]> secret = this.jdbc
			.sql("select secret_encrypted from mfa_totp where user_id = :u and confirmed_at is not null")
			.param("u", userId)
			.query((rs, n) -> rs.getBytes("secret_encrypted"))
			.optional()
			.map((stored) -> this.cipher.decrypt(userId, stored));
		if (secret.isEmpty()) {
			return false;
		}
		OptionalLong step = this.totp.matchStep(secret.get(), code, now);
		if (step.isEmpty()) {
			return false;
		}
		// Replay protection: a time step can be used once. The conditional update is the atomic check.
		return this.jdbc.sql("update mfa_totp set last_used_step = :step where user_id = :u and last_used_step < :step")
			.param("step", step.getAsLong())
			.param("u", userId)
			.update() == 1;
	}

	private boolean consumeRecoveryCode(MembiqPrincipal principal, String submitted, Instant now) {
		String candidate = submitted.toUpperCase().replace(" ", "").replace("-", "");
		List<Map.Entry<UUID, String>> unused = this.jdbc
			.sql("select id, code_hash from mfa_recovery_code where user_id = :u and used_at is null")
			.param("u", principal.userId())
			.query((rs, n) -> Map.entry(Db.uuid(rs, "id"), rs.getString("code_hash")))
			.list();
		for (Map.Entry<UUID, String> entry : unused) {
			if (this.encoder.matches(candidate, entry.getValue())) {
				int updated = this.jdbc
					.sql("update mfa_recovery_code set used_at = :now where id = :id and used_at is null")
					.param("now", Db.ts(now))
					.param("id", entry.getKey())
					.update();
				if (updated == 1) {
					this.audit.record(principal.organizationId(), principal.userId(), "MFA_RECOVERY_CODE_USED", "USER",
							principal.userId(), Map.of("recoveryCodesRemaining", unused.size() - 1));
					return true;
				}
			}
		}
		return false;
	}

	private List<String> replaceRecoveryCodes(UUID userId, Instant now) {
		this.jdbc.sql("delete from mfa_recovery_code where user_id = :u").param("u", userId).update();
		List<String> codes = new ArrayList<>();
		for (int i = 0; i < RECOVERY_CODES; i++) {
			String raw = randomCode(12);
			codes.add(raw.substring(0, 4) + "-" + raw.substring(4, 8) + "-" + raw.substring(8));
			this.jdbc.sql("""
					insert into mfa_recovery_code (id, user_id, code_hash, created_at) values (:id, :u, :hash, :now)
					""")
				.param("id", UUID.randomUUID())
				.param("u", userId)
				.param("hash", this.encoder.encode(raw))
				.param("now", Db.ts(now))
				.update();
		}
		return codes;
	}

	/** Matching of recovery codes ignores dashes, so hashes are over the 12 raw characters. */
	private String randomCode(int length) {
		StringBuilder sb = new StringBuilder(length);
		for (int i = 0; i < length; i++) {
			sb.append(CODE_ALPHABET.charAt(this.random.nextInt(CODE_ALPHABET.length())));
		}
		return sb.toString();
	}

	/** Removes the factor and kills the user's sessions. Callers authorise (OWNER, same organisation). */
	@Transactional
	public void reset(UUID organizationId, UUID actorUserId, UUID targetUserId, String action) {
		this.jdbc.sql("delete from mfa_totp where user_id = :u").param("u", targetUserId).update();
		this.jdbc.sql("delete from mfa_recovery_code where user_id = :u").param("u", targetUserId).update();
		this.users.setMfaEnabled(targetUserId, false, true, this.clock.instant());
		this.audit.record(organizationId, actorUserId, action, "USER", targetUserId,
				Map.of("targetUserId", targetUserId.toString()));
	}

	private static ApiException invalidCode() {
		return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_MFA_CODE", "Código inválido",
				"O código não é válido. Tente novamente.");
	}

	public static ApiException lockedException(Instant until) {
		return new ApiException(HttpStatus.LOCKED, "ACCOUNT_LOCKED", "Conta temporariamente bloqueada",
				"Demasiadas tentativas falhadas. A conta está bloqueada temporariamente; tente novamente mais tarde.");
	}

}
