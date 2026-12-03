package pt.layerone.membiq.identity;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.layerone.membiq.audit.AuditService;
import pt.layerone.membiq.common.ApiException;
import pt.layerone.membiq.mfa.MfaService;
import pt.layerone.membiq.organization.OrganizationRepository;

/** Administrator accounts of the caller's organisation. Callers are authorised (OWNER) by the controller. */
@Service
public class UserAdminService {

	private final UserRepository users;

	private final OrganizationRepository organizations;

	private final PasswordEncoder encoder;

	private final PasswordResetService passwordReset;

	private final MfaService mfa;

	private final AuditService audit;

	private final MembiqSecurityProperties properties;

	private final Clock clock;

	private final SecureRandom random = new SecureRandom();

	UserAdminService(UserRepository users, OrganizationRepository organizations, PasswordEncoder encoder,
			PasswordResetService passwordReset, MfaService mfa, AuditService audit,
			MembiqSecurityProperties properties, Clock clock) {
		this.users = users;
		this.organizations = organizations;
		this.encoder = encoder;
		this.passwordReset = passwordReset;
		this.mfa = mfa;
		this.audit = audit;
		this.properties = properties;
		this.clock = clock;
	}

	public List<UserRepository.OrgUser> list(UUID organizationId) {
		return this.users.listByOrganization(organizationId);
	}

	/** Creates an administrator with an unusable password and emails a set-password link. */
	@Transactional
	public UserRepository.OrgUser create(MembiqPrincipal actor, String email, String displayName, Role role) {
		if (this.users.findByEmail(email.strip()).isPresent()) {
			throw ApiException.conflict("EMAIL_IN_USE", "Já existe uma conta com este email.");
		}
		byte[] filler = new byte[32];
		this.random.nextBytes(filler);
		UUID userId;
		try {
			userId = this.users.insertUser(email, this.encoder.encode(Base64.getEncoder().encodeToString(filler)),
					displayName.strip(), this.clock.instant());
		}
		catch (DuplicateKeyException ex) {
			throw ApiException.conflict("EMAIL_IN_USE", "Já existe uma conta com este email.");
		}
		this.users.insertMembership(actor.organizationId(), userId, role, this.clock.instant());
		String organizationName = this.organizations.findById(actor.organizationId())
			.map(OrganizationRepository.OrganizationRecord::name)
			.orElse("a organização");
		this.passwordReset.sendSetPasswordLink(this.users.findById(userId).orElseThrow(),
				"Convite para administrar " + organizationName + " — Membiq",
				"Foi convidado(a) a administrar " + organizationName + " no Membiq.",
				this.properties.inviteTtl());
		this.audit.record(actor.organizationId(), actor.userId(), "USER_CREATED", "USER", userId,
				Map.of("role", role.name()));
		return this.users.findInOrganization(actor.organizationId(), userId).orElseThrow();
	}

	/** Audited MFA reset for another administrator of the same organisation. */
	@Transactional
	public void resetMfa(MembiqPrincipal actor, UUID targetUserId) {
		if (actor.userId().equals(targetUserId)) {
			throw ApiException.badRequest("CANNOT_RESET_OWN_MFA",
					"Não pode repor a sua própria autenticação de dois fatores. Peça a outro proprietário.");
		}
		// Tenant-scoped lookup: users of other organisations are indistinguishable from missing users.
		this.users.findInOrganization(actor.organizationId(), targetUserId)
			.orElseThrow(() -> ApiException.notFound("Utilizador"));
		this.mfa.reset(actor.organizationId(), actor.userId(), targetUserId, "MFA_RESET");
	}

}
