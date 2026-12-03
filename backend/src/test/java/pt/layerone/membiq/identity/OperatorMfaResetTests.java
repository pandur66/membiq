package pt.layerone.membiq.identity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import pt.layerone.membiq.AbstractIntegrationTest;
import pt.layerone.membiq.mfa.MfaService;

/** Operator procedure for a lost factor when no other OWNER can reset it (docs/operations/mfa-reset.md). */
class OperatorMfaResetTests extends AbstractIntegrationTest {

	@Autowired
	MfaService mfaService;

	@Test
	void operatorResetRemovesTheFactorAndIsAuditedWithoutActor() throws Exception {
		TestUser owner = newUser(newOrg(), Role.OWNER);
		fullSession(owner);
		new OperatorMfaResetRunner(users, mfaService, owner.email()).run(null);

		assertThat(users.findById(owner.id()).orElseThrow().mfaEnabled()).isFalse();
		assertThat(count("select count(*) from mfa_totp where user_id = ?", owner.id())).isZero();
		long audited = count("select count(*) from audit_event where organization_id = ? and action = 'MFA_RESET_BY_OPERATOR' and actor_user_id is null",
				owner.org().id());
		assertThat(audited).isEqualTo(1);
	}

	@Test
	void unknownEmailDoesNothing() {
		new OperatorMfaResetRunner(users, mfaService, "nobody@example.test").run(null);
	}

}
