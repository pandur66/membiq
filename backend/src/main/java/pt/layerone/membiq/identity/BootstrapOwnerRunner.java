package pt.layerone.membiq.identity;

import java.text.Normalizer;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import pt.layerone.membiq.audit.AuditService;
import pt.layerone.membiq.organization.OrganizationRepository;

/**
 * Secure provisioning of the first OWNER (plan §4 delta 9, ADR 0009). Runs only when no OWNER exists and
 * {@code MEMBIQ_BOOTSTRAP_OWNER_EMAIL} / {@code MEMBIQ_BOOTSTRAP_OWNER_PASSWORD} / {@code MEMBIQ_BOOTSTRAP_ORGANIZATION_NAME}
 * are provided. The password is validated, hashed and never logged. The variables should be removed after the first start.
 */
@Component
class BootstrapOwnerRunner implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(BootstrapOwnerRunner.class);

	private final UserRepository users;

	private final OrganizationRepository organizations;

	private final PasswordEncoder encoder;

	private final AuditService audit;

	private final TransactionTemplate transaction;

	private final Clock clock;

	private final String email;

	private final String password;

	private final String organizationName;

	private final String displayName;

	BootstrapOwnerRunner(UserRepository users, OrganizationRepository organizations, PasswordEncoder encoder,
			AuditService audit, TransactionTemplate transaction, Clock clock,
			@Value("${membiq.bootstrap.owner-email:}") String email,
			@Value("${membiq.bootstrap.owner-password:}") String password,
			@Value("${membiq.bootstrap.organization-name:}") String organizationName,
			@Value("${membiq.bootstrap.owner-display-name:Administrador}") String displayName) {
		this.users = users;
		this.organizations = organizations;
		this.encoder = encoder;
		this.audit = audit;
		this.transaction = transaction;
		this.clock = clock;
		this.email = email.strip();
		this.password = password;
		this.organizationName = organizationName.strip();
		this.displayName = displayName.strip();
	}

	@Override
	public void run(ApplicationArguments args) {
		if (this.email.isEmpty()) {
			return;
		}
		if (this.users.ownerExists()) {
			log.warn("Bootstrap owner variables are set but an OWNER already exists: they are ignored. Remove them.");
			return;
		}
		if (this.organizationName.isEmpty()) {
			throw new IllegalStateException("MEMBIQ_BOOTSTRAP_ORGANIZATION_NAME is required to create the first owner");
		}
		PasswordPolicy.validate(this.password); // fails startup with a message that does not echo the value
		UUID userId = this.transaction.execute((status) -> {
			var now = this.clock.instant();
			UUID organizationId = this.organizations.insert(this.organizationName, uniqueSlug(this.organizationName), now);
			UUID id = this.users.insertUser(this.email, this.encoder.encode(this.password), this.displayName, now);
			this.users.insertMembership(organizationId, id, Role.OWNER, now);
			this.audit.record(organizationId, id, "BOOTSTRAP_OWNER_CREATED", "USER", id, Map.of("role", "OWNER"));
			return id;
		});
		log.info("Bootstrap OWNER created (user id {}). Remove the MEMBIQ_BOOTSTRAP_* variables now.", userId);
	}

	private String uniqueSlug(String name) {
		String base = Normalizer.normalize(name, Normalizer.Form.NFD)
			.replaceAll("\\p{M}", "")
			.toLowerCase()
			.replaceAll("[^a-z0-9]+", "-")
			.replaceAll("^-+|-+$", "");
		if (base.isEmpty()) {
			base = "organizacao";
		}
		String slug = base;
		for (int i = 2; this.organizations.slugExists(slug); i++) {
			slug = base + "-" + i;
		}
		return slug;
	}

}
