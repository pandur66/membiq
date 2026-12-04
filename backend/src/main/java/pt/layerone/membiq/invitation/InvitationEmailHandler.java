package pt.layerone.membiq.invitation;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import pt.layerone.membiq.common.Tokens;
import pt.layerone.membiq.identity.MembiqSecurityProperties;
import pt.layerone.membiq.mail.EmailSendException;
import pt.layerone.membiq.mail.EmailSender;
import pt.layerone.membiq.member.MemberService;
import pt.layerone.membiq.member.MemberService.MemberView;
import pt.layerone.membiq.member.MembershipStatus;
import pt.layerone.membiq.organization.OrganizationRepository;
import pt.layerone.membiq.outbox.OutboxHandler;
import pt.layerone.membiq.outbox.OutboxRepository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sends the invitation email for one outbox job. The token is generated here, at send time: the database receives
 * only its hash, and the raw value exists only in the email body. Each attempt issues a fresh token and revokes the
 * previous one, so at most one link is ever usable per member; a failed hand-over revokes its own token.
 * The email is sent outside any database transaction.
 */
@Component
class InvitationEmailHandler implements OutboxHandler {

	private final InvitationRepository invitations;

	private final OutboxRepository outbox;

	private final MemberService members;

	private final OrganizationRepository organizations;

	private final EmailSender sender;

	private final InvitationProperties properties;

	private final MembiqSecurityProperties security;

	private final TransactionTemplate tx;

	private final JsonMapper mapper;

	private final Clock clock;

	InvitationEmailHandler(InvitationRepository invitations, OutboxRepository outbox, MemberService members,
			OrganizationRepository organizations, EmailSender sender, InvitationProperties properties,
			MembiqSecurityProperties security, TransactionTemplate tx, JsonMapper mapper, Clock clock) {
		this.invitations = invitations;
		this.outbox = outbox;
		this.members = members;
		this.organizations = organizations;
		this.sender = sender;
		this.properties = properties;
		this.security = security;
		this.tx = tx;
		this.mapper = mapper;
		this.clock = clock;
	}

	@Override
	public String jobType() {
		return InvitationService.JOB_TYPE;
	}

	@Override
	public void handle(Job job) {
		String template = template(job);
		String source = InvitationService.NEW_LINK.equals(template) ? "MEMBER_REQUEST" : "ADMIN";
		MemberView member = this.members.findByIds(job.organizationId(), List.of(job.memberId()))
			.stream()
			.findFirst()
			.orElse(null);
		if (member == null || member.status() != MembershipStatus.ACTIVE || member.email() == null
				|| member.email().isBlank()) {
			record(job, template, "FAILED_PERMANENT", null, "MEMBER_NOT_ELIGIBLE");
			throw new PermanentJobException("MEMBER_NOT_ELIGIBLE");
		}
		OrganizationRepository.OrganizationRecord org = this.organizations.findById(job.organizationId()).orElseThrow();

		String token = Tokens.generate();
		Instant now = this.clock.instant();
		Instant expires = now.plus(this.properties.ttl());
		UUID invitationId = this.tx.execute((status) -> {
			this.invitations.revokePending(job.organizationId(), member.id(), now);
			return this.invitations.insertPending(job.organizationId(), member.id(), source, null, Tokens.hash(token),
					expires, now);
		});
		String link = this.security.publicBaseUrl() + "/claim/" + org.slug() + "#token=" + token;
		EmailSender.OutgoingEmail email = EmailTemplates.render(template, org.name(), member.firstName(), link,
				this.properties.ttl(), member.email(), job.id().toString());
		try {
			EmailSender.SendResult result = this.sender.send(email);
			record(job, template, "SENT", result.providerMessageId(), null);
		}
		catch (EmailSendException ex) {
			this.invitations.revokeById(job.organizationId(), invitationId, this.clock.instant());
			record(job, template, ex.permanent() ? "FAILED_PERMANENT" : "FAILED_TRANSIENT", null, ex.code());
			throw ex;
		}
	}

	private String template(Job job) {
		JsonNode node = this.mapper.readTree(job.payloadJson()).get("template");
		return node == null ? InvitationService.INVITATION : node.asString();
	}

	private void record(Job job, String template, String outcome, String providerMessageId, String errorCode) {
		this.outbox.recordDelivery(job.organizationId(), job.id(), job.memberId(), template, job.attempt(), outcome,
				providerMessageId, errorCode, this.clock.instant());
	}

}
