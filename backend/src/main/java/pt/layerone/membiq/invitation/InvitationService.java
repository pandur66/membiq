package pt.layerone.membiq.invitation;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.layerone.membiq.audit.AuditService;
import pt.layerone.membiq.audit.Page;
import pt.layerone.membiq.common.ApiException;
import pt.layerone.membiq.common.RateLimiter;
import pt.layerone.membiq.common.Tokens;
import pt.layerone.membiq.identity.MembiqPrincipal;
import pt.layerone.membiq.invitation.InvitationDtos.ClaimPreview;
import pt.layerone.membiq.invitation.InvitationDtos.InvitationRow;
import pt.layerone.membiq.invitation.InvitationDtos.InviteResult;
import pt.layerone.membiq.invitation.InvitationDtos.Skipped;
import pt.layerone.membiq.member.MemberEmailChanged;
import pt.layerone.membiq.member.MemberService;
import pt.layerone.membiq.member.MemberService.MemberView;
import pt.layerone.membiq.member.MembershipStatus;
import pt.layerone.membiq.organization.OrganizationRepository;
import pt.layerone.membiq.outbox.OutboxRepository;

/**
 * Member invitations (SPECIFICATION.md §4.3; plan D9, D10; ADR 0010). Administrators queue invitation emails; the
 * outbox worker creates the token at send time (see {@link InvitationEmailHandler}), so no raw token is ever stored.
 * Opening the link consumes the token and creates a short claim session.
 */
@Service
public class InvitationService {

	static final String JOB_TYPE = "MEMBER_INVITATION_EMAIL";

	static final String INVITATION = "MEMBER_INVITATION";

	static final String NEW_LINK = "MEMBER_NEW_LINK";

	/** What a member learns from a bad link: nothing about why (expired, used, revoked or unknown). */
	private static ApiException invalidLink() {
		return ApiException.badRequest("INVITATION_INVALID",
				"A ligação é inválida, expirou ou já foi utilizada. Pode pedir uma nova ligação.");
	}

	public record Claim(ClaimPreview preview, String sessionToken, Duration sessionTtl) {
	}

	/** Cookie that carries the claim session (path-scoped to the public claim endpoints). */
	public static final String CLAIM_COOKIE = "MEMBIQ_CLAIM";

	/** Who a live claim session belongs to. The organisation comes from the session record, never from the request. */
	public record ClaimSessionRef(UUID organizationId, UUID memberId, byte[] sessionHash) {
	}

	private final InvitationRepository repository;

	private final OutboxRepository outbox;

	private final MemberService members;

	private final OrganizationRepository organizations;

	private final AuditService audit;

	private final InvitationProperties properties;

	private final Clock clock;

	private final RateLimiter inviteLimiter;

	private final RateLimiter consumeIpLimiter;

	private final RateLimiter requestIpLimiter;

	private final RateLimiter requestTargetLimiter;

	InvitationService(InvitationRepository repository, OutboxRepository outbox, MemberService members,
			OrganizationRepository organizations, AuditService audit, InvitationProperties properties, Clock clock) {
		this.repository = repository;
		this.outbox = outbox;
		this.members = members;
		this.organizations = organizations;
		this.audit = audit;
		this.properties = properties;
		this.clock = clock;
		this.inviteLimiter = new RateLimiter(60, Duration.ofHours(1), clock);
		this.consumeIpLimiter = new RateLimiter(30, Duration.ofMinutes(15), clock);
		this.requestIpLimiter = new RateLimiter(10, Duration.ofHours(1), clock);
		this.requestTargetLimiter = new RateLimiter(3, Duration.ofMinutes(15), clock);
	}

	// ---- administrators

	/**
	 * Queues invitation emails. Ids of other organisations are indistinguishable from missing ones (NOT_FOUND).
	 *
	 * @param requestKey optional client-chosen idempotency key: repeating a request with the same key queues nothing new
	 */
	@Transactional
	public InviteResult invite(MembiqPrincipal actor, List<UUID> memberIds, String requestKey) {
		this.inviteLimiter.check("invite:" + actor.userId());
		UUID org = actor.organizationId();
		Set<UUID> unique = new LinkedHashSet<>(memberIds);
		Map<UUID, MemberView> found = this.members.findByIds(org, unique)
			.stream()
			.collect(Collectors.toMap(MemberView::id, (m) -> m));
		List<Skipped> skipped = new ArrayList<>();
		int queued = 0;
		Instant now = this.clock.instant();
		for (UUID id : unique) {
			MemberView member = found.get(id);
			if (member == null) {
				skipped.add(new Skipped(id, "NOT_FOUND"));
			}
			else if (member.status() != MembershipStatus.ACTIVE) {
				skipped.add(new Skipped(id, "NOT_ACTIVE"));
			}
			else if (member.email() == null || member.email().isBlank()) {
				skipped.add(new Skipped(id, "NO_EMAIL"));
			}
			else {
				String key = "INVITE:" + id + ":" + (requestKey != null ? requestKey : UUID.randomUUID());
				Optional<UUID> job = this.outbox.enqueue(org, JOB_TYPE, key, id, "{\"template\":\"" + INVITATION + "\"}",
						actor.userId(), now);
				if (job.isPresent() || this.outbox.existsByDeduplicationKey(org, key)) {
					queued++; // a replay of an accepted request counts as accepted
				}
				else {
					skipped.add(new Skipped(id, "ALREADY_QUEUED"));
				}
			}
		}
		this.audit.record(org, actor.userId(), "INVITATIONS_REQUESTED", "MEMBER_INVITATION", UUID.randomUUID(),
				Map.of("queued", queued, "skipped", skipped.size()));
		return new InviteResult(queued, skipped);
	}

	@Transactional(readOnly = true)
	public Page<InvitationRow> list(UUID organizationId, String query, String state, int page, int size) {
		InvitationRepository.RowPage result = this.repository.rows(organizationId, query, state, this.clock.instant(),
				page, size);
		return new Page<>(result.items()
			.stream()
			.map((r) -> new InvitationRow(r.memberId(), r.membershipNumber(), r.firstName(), r.lastName(),
					r.memberStatus(), r.hasEmail(), r.state(), r.expiresAt(), r.lastSentAt()))
			.toList(), page, size, result.total());
	}

	/** An address change makes links sent to the old address unsafe (spec §23 Q5): they are revoked. */
	@EventListener
	void onEmailChanged(MemberEmailChanged event) {
		this.repository.revokePending(event.organizationId(), event.memberId(), this.clock.instant());
	}

	// ---- members (public flows)

	/**
	 * Opens the link: consumes the token (single use) and starts the claim session (plan D9). Fails with one generic
	 * error whatever the reason; the raw token is never logged or echoed.
	 */
	@Transactional
	public Claim consume(String token, String clientAddress) {
		this.consumeIpLimiter.check("consume:" + clientAddress);
		Instant now = this.clock.instant();
		InvitationRepository.Consumed consumed = this.repository.consume(Tokens.hash(token.strip()), now)
			.orElseThrow(InvitationService::invalidLink);
		String session = Tokens.generate();
		Instant expires = now.plus(this.properties.claimSessionTtl());
		this.repository.insertClaimSession(consumed.organizationId(), consumed.memberId(), consumed.invitationId(),
				Tokens.hash(session), expires, now);
		this.audit.record(consumed.organizationId(), null, "INVITATION_CONSUMED", "INVITATION",
				consumed.invitationId(), Map.of("outcome", "CONSUMED"));
		InvitationRepository.ClaimView view = this.repository
			.findClaimByMember(consumed.organizationId(), consumed.memberId(), expires)
			.orElseThrow();
		return new Claim(preview(view), session, this.properties.claimSessionTtl());
	}

	@Transactional(readOnly = true)
	public ClaimPreview claimSession(String sessionToken) {
		if (sessionToken == null || sessionToken.isBlank()) {
			throw invalidSession();
		}
		return this.repository.findClaim(Tokens.hash(sessionToken), this.clock.instant())
			.map(InvitationService::preview)
			.orElseThrow(InvitationService::invalidSession);
	}

	/** Resolves a live claim session (member still ACTIVE) for other public member flows, e.g. adding the card to a wallet. */
	@Transactional(readOnly = true)
	public ClaimSessionRef requireSession(String sessionToken) {
		if (sessionToken == null || sessionToken.isBlank()) {
			throw invalidSession();
		}
		byte[] hash = Tokens.hash(sessionToken);
		return this.repository.findClaim(hash, this.clock.instant())
			.map((view) -> new ClaimSessionRef(view.organizationId(), view.memberId(), hash))
			.orElseThrow(InvitationService::invalidSession);
	}

	private static ApiException invalidSession() {
		return new ApiException(HttpStatus.UNAUTHORIZED, "CLAIM_SESSION_INVALID", "Sessão expirada",
				"A sessão do cartão expirou. Peça uma nova ligação.");
	}

	/**
	 * Plan D10: always completes silently. Rate limits come first, then the lookup; the organisation is addressed by
	 * its public slug and both the membership number and the email must match the member on file.
	 */
	@Transactional
	public void requestNewLink(String organizationSlug, String membershipNumber, String email, String clientAddress) {
		this.requestIpLimiter.check("ip:" + clientAddress);
		String normalisedEmail = email.strip().toLowerCase(Locale.ROOT);
		this.requestTargetLimiter.check("target:"
				+ Tokens.digestHex(organizationSlug.strip() + "|" + membershipNumber.strip() + "|" + normalisedEmail));
		Optional<OrganizationRepository.OrganizationRecord> org = this.organizations.findBySlug(organizationSlug.strip());
		if (org.isEmpty()) {
			return;
		}
		List<MemberView> match = this.members.findByMembershipNumbers(org.get().id(), List.of(membershipNumber.strip()));
		if (match.isEmpty()) {
			return;
		}
		MemberView member = match.get(0);
		if (member.status() != MembershipStatus.ACTIVE || member.email() == null
				|| !member.email().strip().toLowerCase(Locale.ROOT).equals(normalisedEmail)) {
			return;
		}
		Instant now = this.clock.instant();
		Optional<UUID> job = this.outbox.enqueue(org.get().id(), JOB_TYPE, "NEWLINK:" + member.id() + ":" + UUID.randomUUID(),
				member.id(), "{\"template\":\"" + NEW_LINK + "\"}", null, now);
		this.audit.record(org.get().id(), null, "NEW_LINK_REQUESTED", "MEMBER", member.id(),
				Map.of("outcome", job.isPresent() ? "QUEUED" : "ALREADY_QUEUED"));
	}

	private static ClaimPreview preview(InvitationRepository.ClaimView view) {
		return new ClaimPreview(view.organizationName(), view.primaryColor(), view.firstName() + " " + view.lastName(),
				mask(view.membershipNumber()), view.validUntil(), view.expiresAt());
	}

	/** {@code ••• + last three characters}, e.g. {@code •••142} (plan D18). */
	static String mask(String number) {
		return pt.layerone.membiq.common.Masking.membershipNumber(number);
	}

	/**
	 * Ends the member's claim sessions. Called when cards are revoked or reissued, so a forwarded or leaked invitation
	 * link whose session is still open cannot create a new card afterwards. The caller's transaction applies.
	 */
	public void endClaimSessions(UUID organizationId, UUID memberId) {
		this.repository.deleteSessions(organizationId, memberId);
	}

	/** Housekeeping: expired claim sessions are deleted a day after they ended. */
	public int purgeClaimSessions() {
		Instant now = this.clock.instant();
		return this.repository.purge(now, now.minus(Duration.ofDays(1)));
	}

}
