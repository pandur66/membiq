package pt.layerone.membiq.identity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Service;
import pt.layerone.membiq.audit.AuditService;
import pt.layerone.membiq.common.ApiException;
import pt.layerone.membiq.common.RateLimiter;
import pt.layerone.membiq.mfa.MfaService;
import pt.layerone.membiq.organization.OrganizationRepository;

/**
 * Administrator authentication behind an application service (plan D6), so an external identity provider can replace
 * it later. Password login yields FACTOR_PASSWORD; the TOTP challenge upgrades the session with FACTOR_TOTP.
 */
@Service
public class AuthenticationService {

	private final UserRepository users;

	private final OrganizationRepository organizations;

	private final PasswordEncoder encoder;

	private final MfaService mfa;

	private final AuditService audit;

	private final SecurityContextRepository contextRepository;

	private final MembiqSecurityProperties properties;

	private final Clock clock;

	private final RateLimiter ipLimiter;

	private final RateLimiter accountLimiter;

	private final RateLimiter challengeLimiter;

	private volatile String dummyHash;

	AuthenticationService(UserRepository users, OrganizationRepository organizations, PasswordEncoder encoder,
			MfaService mfa, AuditService audit, SecurityContextRepository contextRepository,
			MembiqSecurityProperties properties, Clock clock) {
		this.users = users;
		this.organizations = organizations;
		this.encoder = encoder;
		this.mfa = mfa;
		this.audit = audit;
		this.contextRepository = contextRepository;
		this.properties = properties;
		this.clock = clock;
		this.ipLimiter = new RateLimiter(30, Duration.ofMinutes(1), clock);
		this.accountLimiter = new RateLimiter(10, Duration.ofMinutes(1), clock);
		this.challengeLimiter = new RateLimiter(20, Duration.ofMinutes(1), clock);
	}

	public SessionView login(String email, String password, HttpServletRequest request,
			HttpServletResponse response) {
		this.ipLimiter.check("ip:" + request.getRemoteAddr());
		this.accountLimiter.check("acct:" + digest(email.strip().toLowerCase()));
		Instant now = this.clock.instant();
		Optional<UserRepository.UserRecord> found = this.users.findByEmail(email.strip());
		if (found.isEmpty()) {
			// Spend comparable time so response timing does not reveal whether the email exists.
			this.encoder.matches(password, dummyHash());
			throw invalidCredentials();
		}
		UserRepository.UserRecord user = found.get();
		Optional<UserRepository.Membership> membership = this.users.findMembership(user.id());
		if (!user.active() || membership.isEmpty()) {
			this.encoder.matches(password, dummyHash());
			throw invalidCredentials();
		}
		if (user.lockedUntil() != null && user.lockedUntil().isAfter(now)) {
			throw MfaService.lockedException(user.lockedUntil());
		}
		if (!this.encoder.matches(password, user.passwordHash())) {
			Optional<Instant> lock = this.users.registerFailure(user.id(), this.properties.maxFailedAttempts(),
					now.plus(this.properties.lockoutDuration()), now);
			this.audit.record(membership.get().organizationId(), user.id(),
					lock.isPresent() ? "ACCOUNT_LOCKED" : "LOGIN_FAILED", "USER", user.id(),
					Map.of("outcome", "FAILED"));
			if (lock.isPresent()) {
				throw MfaService.lockedException(lock.get());
			}
			throw invalidCredentials();
		}
		this.users.registerSuccess(user.id(), now, true);
		MembiqPrincipal principal = new MembiqPrincipal(user.id(), membership.get().organizationId(),
				membership.get().role(), user.email(), user.displayName(), user.mfaEnabled(), user.sessionVersion());
		this.audit.record(principal.organizationId(), user.id(), "LOGIN_SUCCEEDED", "USER", user.id(),
				Map.of("outcome", "SUCCESS"));
		return establish(principal, false, request, response);
	}

	/** Second factor: verifies a TOTP or recovery code for the current password-authenticated session. */
	public SessionView challenge(String code, HttpServletRequest request, HttpServletResponse response) {
		Authentication current = SecurityContextHolder.getContext().getAuthentication();
		MembiqPrincipal principal = (MembiqPrincipal) current.getPrincipal();
		this.challengeLimiter.check("mfa:" + principal.userId());
		this.mfa.verifyChallenge(principal, code);
		return establish(principal, true, request, response);
	}

	/** Re-establishes the session for {@code principal}, optionally with the TOTP factor. */
	public SessionView establish(MembiqPrincipal principal, boolean withTotp, HttpServletRequest request,
			HttpServletResponse response) {
		List<GrantedAuthority> authorities = new ArrayList<>();
		authorities.add(new SimpleGrantedAuthority("ROLE_" + principal.role().name()));
		authorities.add(FactorGrantedAuthority.fromAuthority(FactorGrantedAuthority.PASSWORD_AUTHORITY));
		if (withTotp) {
			authorities.add(FactorGrantedAuthority.fromAuthority(Factors.TOTP_AUTHORITY));
		}
		Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(principal, null, authorities);
		if (request.getSession(false) != null) {
			request.changeSessionId(); // session fixation protection on every privilege change
		}
		SecurityContext context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(authentication);
		SecurityContextHolder.setContext(context);
		this.contextRepository.saveContext(context, request, response);
		return describe(authentication);
	}

	public SessionView describe(Authentication authentication) {
		if (authentication == null || !(authentication.getPrincipal() instanceof MembiqPrincipal principal)) {
			return SessionView.anonymous();
		}
		boolean hasTotp = authentication.getAuthorities()
			.stream()
			.anyMatch((a) -> Factors.TOTP_AUTHORITY.equals(a.getAuthority()));
		SessionView.MfaState state = hasTotp ? SessionView.MfaState.VERIFIED
				: principal.mfaEnabled() ? SessionView.MfaState.CHALLENGE_REQUIRED
						: this.properties.mfaRequired() ? SessionView.MfaState.ENROLMENT_REQUIRED
								: SessionView.MfaState.NOT_REQUIRED;
		String organizationName = this.organizations.findById(principal.organizationId())
			.map(OrganizationRepository.OrganizationRecord::name)
			.orElse(null);
		return new SessionView(true, principal.displayName(), principal.email(), principal.role(), organizationName,
				state);
	}

	private String dummyHash() {
		String hash = this.dummyHash;
		if (hash == null) {
			hash = this.encoder.encode("timing-equalisation-only");
			this.dummyHash = hash;
		}
		return hash;
	}

	static ApiException invalidCredentials() {
		return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Credenciais inválidas",
				"Email ou palavra-passe incorretos.");
	}

	static String digest(String value) {
		try {
			return HexFormat.of()
				.formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
		}
		catch (java.security.NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
