package pt.layerone.membiq.validation;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.layerone.membiq.audit.Page;
import pt.layerone.membiq.common.Masking;
import pt.layerone.membiq.common.RateLimiter;
import pt.layerone.membiq.common.Tokens;
import pt.layerone.membiq.member.MemberService;
import pt.layerone.membiq.member.MembershipStatus;
import pt.layerone.membiq.member.MembershipValidity;
import pt.layerone.membiq.validation.ValidationRepository.Subject;

/**
 * QR validation (SPECIFICATION.md §4.4, §5.5; plan D11, D13, D18; ADR 0011). Membership status and dates are evaluated
 * now, on every scan; nothing is cached and the wallet content is never trusted. Name and masked number are returned
 * only for a valid card, so a partner never learns that a named person is suspended or revoked.
 */
@Service
public class ValidationService {

	public enum DisplayStatus {
		MEMBER_VALID, MEMBERSHIP_INACTIVE, CARD_REVOKED, CARD_INVALID
	}

	/** The whole public answer. Fields other than {@code valid}, {@code displayStatus} and {@code checkedAt} are null when invalid. */
	public record Result(boolean valid, DisplayStatus displayStatus, String memberDisplayName,
			String membershipNumberDisplay, LocalDate validUntil, Instant checkedAt) {
	}

	private final ValidationRepository repository;

	private final MemberService members;

	private final Clock clock;

	private final RateLimiter ipLimiter;

	ValidationService(ValidationRepository repository, MemberService members, Clock clock) {
		this.repository = repository;
		this.members = members;
		this.clock = clock;
		// Per client address, before hashing or any lookup. Tokens have 256 bits, so this protects load, not secrecy.
		this.ipLimiter = new RateLimiter(120, Duration.ofMinutes(1), clock);
	}

	@Transactional
	public Result validate(String token, String clientAddress) {
		this.ipLimiter.check("validation:" + clientAddress);
		Instant now = this.clock.instant();
		Subject subject = this.repository.findByTokenHash(Tokens.hash(token.strip())).orElse(null);
		if (subject == null) {
			return invalid(DisplayStatus.CARD_INVALID, now); // unknown token: same shape, no event (no organisation)
		}
		Result result = decide(subject, now);
		this.repository.recordEvent(subject, eventResult(result.displayStatus()), now);
		return result;
	}

	private Result decide(Subject s, Instant now) {
		if ("REVOKED".equals(s.credentialStatus()) || "REVOKED".equals(s.passStatus())) {
			return invalid(DisplayStatus.CARD_REVOKED, now);
		}
		boolean credentialUsable = "ACTIVE".equals(s.credentialStatus())
				&& (s.credentialExpiresAt() == null || s.credentialExpiresAt().isAfter(now));
		// EXPIRED passes follow the member's live status (the sync job lags); PENDING and ERROR passes were never usable.
		boolean passUsable = "ACTIVE".equals(s.passStatus()) || "EXPIRED".equals(s.passStatus());
		if (!credentialUsable || !passUsable) {
			return invalid(DisplayStatus.CARD_INVALID, now);
		}
		boolean valid = MembershipValidity.isValid(MembershipStatus.valueOf(s.memberStatus()), s.validFrom(),
				s.validUntil(), "ACTIVE".equals(s.organisationStatus()), ZoneId.of(s.timezone()), now);
		if (!valid) {
			return invalid(DisplayStatus.MEMBERSHIP_INACTIVE, now);
		}
		return new Result(true, DisplayStatus.MEMBER_VALID, s.firstName() + " " + s.lastName(),
				Masking.membershipNumber(s.membershipNumber()), s.validUntil(), now);
	}

	private static Result invalid(DisplayStatus status, Instant now) {
		return new Result(false, status, null, null, null, now);
	}

	private static String eventResult(DisplayStatus status) {
		return switch (status) {
			case MEMBER_VALID -> "VALID";
			default -> status.name();
		};
	}

	public record EventView(UUID id, String result, String provider, Instant createdAt) {
	}

	/** Validation history of one member; 404 for members of other organisations. */
	@Transactional(readOnly = true)
	public Page<EventView> history(UUID organizationId, UUID memberId, int page, int size) {
		this.members.get(organizationId, memberId);
		ValidationRepository.EventPage events = this.repository.events(organizationId, memberId, page, size);
		return new Page<>(events.items().stream().map((e) -> new EventView(e.id(), e.result(), e.provider(), e.createdAt())).toList(),
				page, size, events.total());
	}

}
