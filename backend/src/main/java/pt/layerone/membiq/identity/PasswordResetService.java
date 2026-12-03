package pt.layerone.membiq.identity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.layerone.membiq.audit.AuditService;
import pt.layerone.membiq.common.ApiException;
import pt.layerone.membiq.common.Db;
import pt.layerone.membiq.common.RateLimiter;
import pt.layerone.membiq.mail.EmailSender;

/**
 * Short-lived, single-use password reset tokens (spec §5.2, §12.2): 256-bit random, only the SHA-256 is stored, the raw
 * value exists in the email link fragment and the reset request body, and is never logged.
 */
@Service
public class PasswordResetService {

	private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);

	private final JdbcClient jdbc;

	private final UserRepository users;

	private final PasswordEncoder encoder;

	private final EmailSender email;

	private final AuditService audit;

	private final MembiqSecurityProperties properties;

	private final Clock clock;

	private final RateLimiter forgotIpLimiter;

	private final RateLimiter forgotAccountLimiter;

	private final RateLimiter resetIpLimiter;

	private final SecureRandom random = new SecureRandom();

	PasswordResetService(JdbcClient jdbc, UserRepository users, PasswordEncoder encoder, EmailSender email,
			AuditService audit, MembiqSecurityProperties properties, Clock clock) {
		this.jdbc = jdbc;
		this.users = users;
		this.encoder = encoder;
		this.email = email;
		this.audit = audit;
		this.properties = properties;
		this.clock = clock;
		this.forgotIpLimiter = new RateLimiter(10, Duration.ofHours(1), clock);
		this.forgotAccountLimiter = new RateLimiter(3, Duration.ofMinutes(15), clock);
		this.resetIpLimiter = new RateLimiter(20, Duration.ofMinutes(15), clock);
	}

	/** Always completes silently for unknown emails (no account enumeration); rate limits still apply. */
	public void requestReset(String emailAddress, String clientAddress) {
		this.forgotIpLimiter.check("ip:" + clientAddress);
		this.forgotAccountLimiter.check("acct:" + AuthenticationService.digest(emailAddress.strip().toLowerCase()));
		Optional<UserRepository.UserRecord> user = this.users.findByEmail(emailAddress.strip());
		if (user.isEmpty() || !user.get().active()) {
			return;
		}
		Optional<UserRepository.Membership> membership = this.users.findMembership(user.get().id());
		if (membership.isEmpty()) {
			return;
		}
		String token = issueToken(user.get().id(), this.properties.passwordResetTtl());
		send(user.get(), "Repor a palavra-passe — Membiq", """
				Olá %s,

				Recebemos um pedido para repor a palavra-passe da sua conta Membiq.
				Utilize a ligação abaixo (válida durante %d minutos e utilizável uma única vez):

				%s

				Se não fez este pedido, ignore esta mensagem: a sua palavra-passe não foi alterada.
				""".formatted(user.get().displayName(), this.properties.passwordResetTtl().toMinutes(), link(token)));
		this.audit.record(membership.get().organizationId(), user.get().id(), "PASSWORD_RESET_REQUESTED", "USER",
				user.get().id(), Map.of("outcome", "SENT"));
	}

	/** Creates a token for a user who must set a password (used for administrator invitations). */
	public void sendSetPasswordLink(UserRepository.UserRecord user, String subject, String intro, Duration ttl) {
		String token = issueToken(user.id(), ttl);
		send(user, subject, """
				Olá %s,

				%s
				Defina a sua palavra-passe através da ligação abaixo (válida durante %d horas e utilizável uma única vez):

				%s
				""".formatted(user.displayName(), intro, ttl.toHours(), link(token)));
	}

	@Transactional
	public void reset(String token, String newPassword, String clientAddress) {
		this.resetIpLimiter.check("ip:" + clientAddress);
		PasswordPolicy.validate(newPassword); // before consuming the token, so a weak password does not burn it
		Instant now = this.clock.instant();
		UUID userId = this.jdbc.sql("""
				update password_reset_token set used_at = :now
				where token_hash = :hash and used_at is null and expires_at > :now
				returning user_id
				""")
			.param("now", Db.ts(now))
			.param("hash", hash(token))
			.query((rs, n) -> Db.uuid(rs, "user_id"))
			.optional()
			.orElseThrow(() -> ApiException.badRequest("INVALID_TOKEN",
					"A ligação é inválida ou expirou. Peça uma nova ligação."));
		this.users.updatePassword(userId, this.encoder.encode(newPassword), now);
		this.jdbc.sql("update password_reset_token set used_at = :now where user_id = :u and used_at is null")
			.param("now", Db.ts(now))
			.param("u", userId)
			.update();
		this.users.findMembership(userId)
			.ifPresent((m) -> this.audit.record(m.organizationId(), userId, "PASSWORD_RESET_COMPLETED", "USER", userId,
					Map.of("outcome", "SUCCESS")));
	}

	private String issueToken(UUID userId, Duration ttl) {
		Instant now = this.clock.instant();
		this.jdbc.sql("update password_reset_token set used_at = :now where user_id = :u and used_at is null")
			.param("now", Db.ts(now))
			.param("u", userId)
			.update();
		byte[] raw = new byte[32];
		this.random.nextBytes(raw);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
		this.jdbc.sql("""
				insert into password_reset_token (id, user_id, token_hash, expires_at, created_at)
				values (:id, :u, :hash, :expires, :now)
				""")
			.param("id", UUID.randomUUID())
			.param("u", userId)
			.param("hash", hash(token))
			.param("expires", Db.ts(now.plus(ttl)))
			.param("now", Db.ts(now))
			.update();
		return token;
	}

	private void send(UserRepository.UserRecord user, String subject, String body) {
		try {
			this.email.send(new EmailSender.OutgoingEmail(user.email(), subject, body));
		}
		catch (RuntimeException ex) {
			// Neither the body nor the address is logged; the response stays generic either way.
			log.error("Failed to hand over a security email to the sender ({})", ex.getClass().getSimpleName());
		}
	}

	/** The token travels in the URL fragment: it is not sent to servers, logs or referrers (same idea as plan D11). */
	private String link(String token) {
		return this.properties.publicBaseUrl() + "/admin/reset-password#token=" + token;
	}

	static byte[] hash(String token) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
		}
		catch (java.security.NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
