package pt.layerone.membiq.pass;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.layerone.membiq.audit.AuditService;
import pt.layerone.membiq.common.ApiException;
import pt.layerone.membiq.common.RateLimiter;
import pt.layerone.membiq.common.Tokens;
import pt.layerone.membiq.identity.MembiqPrincipal;
import pt.layerone.membiq.identity.MembiqSecurityProperties;
import pt.layerone.membiq.invitation.InvitationService;
import pt.layerone.membiq.invitation.InvitationService.ClaimSessionRef;
import pt.layerone.membiq.member.MemberService;
import pt.layerone.membiq.member.MemberService.MemberView;
import pt.layerone.membiq.member.MembershipStatus;
import pt.layerone.membiq.organization.OrganizationRepository;
import pt.layerone.membiq.pass.PassRepository.PassRow;
import pt.layerone.membiq.pass.WalletProvider.IssueRequest;
import pt.layerone.membiq.pass.WalletProvider.IssuedPass;
import pt.layerone.membiq.pass.WalletProvider.PassState;
import pt.layerone.membiq.pass.WalletProvider.WalletProviderException;

/**
 * Pass lifecycle (SPECIFICATION.md §5.4; plan D9, D13; ADR 0011). Pass identity is immutable: "reissue" revokes the live
 * passes and invites the member again; the next claim creates a new pass with a new validation credential.
 *
 * <p>The raw validation token exists only inside {@link #issueForClaim}: it goes to the {@link WalletProvider} (inside
 * the QR URL) and nowhere else. Only its SHA-256 is stored.
 */
@Service
public class PassService {

	private static final Logger log = LoggerFactory.getLogger(PassService.class);

	/** Passes synchronised per run of the lifecycle job. */
	static final int SYNC_BATCH = 500;

	public record WalletLink(String provider, String integration, boolean fake, String addUrl) {
	}

	public record PassView(UUID id, String provider, String integration, String status, Instant issuedAt,
			Instant revokedAt, Instant lastProviderSyncAt, String providerErrorCode, String credentialStatus,
			Instant credentialCreatedAt, Instant credentialLastUsedAt) {
	}

	/** {@code invitation} is QUEUED or the reason it was not queued (NOT_ACTIVE, NO_EMAIL, ALREADY_QUEUED). */
	public record ReissueResult(int revoked, String invitation) {
	}

	public record RevokeResult(int revoked) {
	}

	/** Result of a claim-side request: either a link or a provider failure code (the transaction must still commit). */
	public record ClaimOutcome(WalletLink link, String errorCode) {
	}

	private final PassRepository repository;

	private final WalletProvider provider;

	private final MemberService members;

	private final InvitationService invitations;

	private final OrganizationRepository organizations;

	private final AuditService audit;

	private final MembiqSecurityProperties properties;

	private final Clock clock;

	private final RateLimiter ipLimiter;

	private final RateLimiter sessionLimiter;

	private final RateLimiter adminLimiter;

	PassService(PassRepository repository, WalletProvider provider, MemberService members,
			InvitationService invitations, OrganizationRepository organizations, AuditService audit,
			MembiqSecurityProperties properties, Clock clock) {
		this.repository = repository;
		this.provider = provider;
		this.members = members;
		this.invitations = invitations;
		this.organizations = organizations;
		this.audit = audit;
		this.properties = properties;
		this.clock = clock;
		this.ipLimiter = new RateLimiter(60, Duration.ofMinutes(15), clock);
		this.sessionLimiter = new RateLimiter(20, Duration.ofMinutes(15), clock);
		this.adminLimiter = new RateLimiter(60, Duration.ofHours(1), clock);
	}

	// ---- members (claim session)

	/**
	 * Creates or retrieves the member's pass for a wallet and returns the add-to-wallet link (plan D9). Idempotent:
	 * repeating the call (a failed download) returns the link of the same pass and creates nothing new, so both wallets
	 * can be added in the same visit and either can be retried. Rate limits come before any lookup.
	 */
	@Transactional
	public ClaimOutcome issueForClaim(String sessionToken, WalletType wallet, String clientAddress) {
		this.ipLimiter.check("wallet-ip:" + clientAddress);
		if (sessionToken != null && !sessionToken.isBlank()) {
			this.sessionLimiter.check("wallet-session:" + Tokens.digestHex(sessionToken));
		}
		ClaimSessionRef session = this.invitations.requireSession(sessionToken);
		Instant now = this.clock.instant();
		UUID org = session.organizationId();
		MemberView member = this.members.get(org, session.memberId());
		if (member.status() != MembershipStatus.ACTIVE) {
			throw invalidSession();
		}
		Optional<PassRow> live = this.repository.findLive(org, member.id(), wallet);
		if (live.isPresent() && live.get().providerPassId() != null) {
			return retrieve(live.get(), now);
		}
		Optional<UUID> created = this.repository.insertPending(org, member.id(), wallet, this.provider.integration(),
				"MBQ-" + UUID.randomUUID(), now);
		if (created.isEmpty()) {
			// A concurrent claim created it first; hand out that pass instead of a second one.
			return this.repository.findLive(org, member.id(), wallet)
				.filter((p) -> p.providerPassId() != null)
				.map((p) -> retrieve(p, now))
				.orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "PASS_IN_PROGRESS", "Cartão em preparação",
						"O cartão está a ser preparado. Tente novamente dentro de instantes."));
		}
		UUID passId = created.get();
		String serial = this.repository.findLive(org, member.id(), wallet).orElseThrow().serialNumber();
		String token = Tokens.generate();
		this.repository.insertCredential(org, passId, Tokens.hash(token), now);
		String organisationName = this.organizations.findById(org).orElseThrow().name();
		try {
			IssuedPass issued = this.provider.issue(new IssueRequest(wallet, passId, serial, qrPayload(token),
					organisationName, member.firstName() + " " + member.lastName(),
					member.membershipNumber(), member.validUntil()));
			this.repository.markActive(org, passId, issued.providerPassId(), now);
			this.audit.record(org, null, "PASS_ISSUED", "DIGITAL_PASS", passId,
					Map.of("provider", wallet.name(), "integration", this.provider.integration()));
			return new ClaimOutcome(link(wallet, issued), null);
		}
		catch (WalletProviderException ex) {
			this.repository.markError(org, passId, ex.code(), now);
			this.audit.record(org, null, "PASS_ISSUE_FAILED", "DIGITAL_PASS", passId,
					Map.of("provider", wallet.name(), "outcome", ex.code()));
			return new ClaimOutcome(null, ex.code());
		}
	}

	private ClaimOutcome retrieve(PassRow pass, Instant now) {
		try {
			return new ClaimOutcome(link(pass.provider(), this.provider.addLink(pass.provider(), pass.providerPassId())),
					null);
		}
		catch (WalletProviderException ex) {
			this.repository.recordSyncError(pass.organizationId(), pass.id(), ex.code(), now);
			return new ClaimOutcome(null, ex.code());
		}
	}

	private WalletLink link(WalletType wallet, IssuedPass issued) {
		return new WalletLink(wallet.name(), this.provider.integration(), "FAKE".equals(this.provider.integration()),
				issued.addUrl());
	}

	/** {@code https://<host>/v#<token>}: the only thing the QR holds (plan D11). No personal data, no ids. */
	String qrPayload(String token) {
		String base = this.properties.publicBaseUrl();
		return (base.endsWith("/") ? base.substring(0, base.length() - 1) : base) + "/v#" + token;
	}

	private static ApiException invalidSession() {
		return new ApiException(HttpStatus.UNAUTHORIZED, "CLAIM_SESSION_INVALID", "Sessão expirada",
				"A sessão do cartão expirou. Peça uma nova ligação.");
	}

	// ---- administrators

	/** 404 for members of other organisations, exactly like missing ones. */
	@Transactional(readOnly = true)
	public List<PassView> passes(UUID organizationId, UUID memberId) {
		this.members.get(organizationId, memberId);
		return this.repository.details(organizationId, memberId)
			.stream()
			.map((d) -> new PassView(d.id(), d.provider().name(), d.integration(), d.status(), d.issuedAt(),
					d.revokedAt(), d.lastProviderSyncAt(), d.providerErrorCode(), d.credentialStatus(),
					d.credentialCreatedAt(), d.credentialLastUsedAt()))
			.toList();
	}

	/** Revokes every live pass and credential of the member; the QR codes stop validating at once. */
	@Transactional
	public RevokeResult revoke(MembiqPrincipal actor, UUID memberId) {
		this.adminLimiter.check("pass-admin:" + actor.userId());
		this.members.get(actor.organizationId(), memberId);
		int revoked = revokeLive(actor.organizationId(), memberId);
		this.invitations.endClaimSessions(actor.organizationId(), memberId);
		this.audit.record(actor.organizationId(), actor.userId(), "PASSES_REVOKED", "MEMBER", memberId,
				Map.of("revoked", revoked));
		return new RevokeResult(revoked);
	}

	/**
	 * Reissue = revoke the live passes, then invite the member again (outbox email). The new pass and QR are created
	 * when the member opens the new link, because the raw token is never stored (ADR 0011).
	 */
	@Transactional
	public ReissueResult reissue(MembiqPrincipal actor, UUID memberId) {
		this.adminLimiter.check("pass-admin:" + actor.userId());
		this.members.get(actor.organizationId(), memberId);
		int revoked = revokeLive(actor.organizationId(), memberId);
		this.invitations.endClaimSessions(actor.organizationId(), memberId);
		var invited = this.invitations.invite(actor, List.of(memberId), null);
		String invitation = invited.queued() > 0 ? "QUEUED" : invited.skipped().get(0).reason();
		this.audit.record(actor.organizationId(), actor.userId(), "PASSES_REISSUED", "MEMBER", memberId,
				Map.of("revoked", revoked, "invitation", invitation));
		return new ReissueResult(revoked, invitation);
	}

	private int revokeLive(UUID organizationId, UUID memberId) {
		Instant now = this.clock.instant();
		List<PassRow> live = this.repository.findLiveForMember(organizationId, memberId);
		for (PassRow pass : live) {
			// The database is the source of truth: the revocation is committed whatever the provider says.
			String errorCode = null;
			if (pass.providerPassId() != null) {
				try {
					this.provider.sync(pass.provider(), pass.providerPassId(), PassState.REVOKED);
				}
				catch (WalletProviderException ex) {
					errorCode = ex.code();
					log.warn("Provider could not mirror a revocation ({})", ex.code());
				}
			}
			this.repository.revoke(organizationId, pass.id(), errorCode, now);
		}
		return live.size();
	}

	// ---- scheduled synchronisation (plan D13)

	/**
	 * Mirrors member status in the wallets. Validation never depends on this (it reads the member live); this only keeps
	 * the provider-side state honest. A provider error is recorded on the pass and retried on the next run.
	 *
	 * @return passes synchronised
	 */
	@Transactional
	public int syncStates() {
		Instant now = this.clock.instant();
		int synced = 0;
		for (PassRepository.SyncCandidate candidate : this.repository.syncCandidates(SYNC_BATCH)) {
			boolean expire = "ACTIVE".equals(candidate.status());
			try {
				this.provider.sync(candidate.provider(), candidate.providerPassId(),
						expire ? PassState.EXPIRED : PassState.ACTIVE);
				this.repository.recordSyncSuccess(candidate.organizationId(), candidate.id(), expire ? "EXPIRED" : "ACTIVE",
						now);
				synced++;
			}
			catch (WalletProviderException ex) {
				this.repository.recordSyncError(candidate.organizationId(), candidate.id(), ex.code(), now);
			}
		}
		return synced;
	}

}
