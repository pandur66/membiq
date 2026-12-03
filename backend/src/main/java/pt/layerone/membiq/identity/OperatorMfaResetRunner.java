package pt.layerone.membiq.identity;

import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import pt.layerone.membiq.mfa.MfaService;

/**
 * Audited operator procedure for a lost second factor when no other OWNER can reset it
 * ({@code MEMBIQ_OPERATIONS_MFA_RESET_EMAIL}, see docs/operations/mfa-reset.md). The user must enrol again at next login.
 */
@Component
class OperatorMfaResetRunner implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(OperatorMfaResetRunner.class);

	private final UserRepository users;

	private final MfaService mfa;

	private final String email;

	OperatorMfaResetRunner(UserRepository users, MfaService mfa,
			@Value("${membiq.operations.mfa-reset-email:}") String email) {
		this.users = users;
		this.mfa = mfa;
		this.email = email.strip();
	}

	@Override
	public void run(ApplicationArguments args) {
		if (this.email.isEmpty()) {
			return;
		}
		Optional<UserRepository.UserRecord> user = this.users.findByEmail(this.email);
		Optional<UserRepository.Membership> membership = user.flatMap((u) -> this.users.findMembership(u.id()));
		if (membership.isEmpty()) {
			log.warn("MFA reset requested for an unknown user: nothing done.");
			return;
		}
		this.mfa.reset(membership.get().organizationId(), null, user.get().id(), "MFA_RESET_BY_OPERATOR");
		log.warn("MFA reset by operator for user id {}. Remove MEMBIQ_OPERATIONS_MFA_RESET_EMAIL now.",
				user.get().id());
	}

}
