package pt.layerone.membiq;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import pt.layerone.membiq.identity.Role;

/** Local-development switch {@code membiq.security.mfa-required=false}: enrolled users still need their factor. */
@TestPropertySource(properties = "membiq.security.mfa-required=false")
class MfaNotRequiredIntegrationTests extends AbstractIntegrationTest {

	@Test
	void unenrolledAdministratorMayUsePasswordOnlySession() throws Exception {
		TestUser user = newUser(newOrg(), Role.ADMIN);
		var session = passwordSession(user);
		getJson("/api/v1/admin/members", session).andExpect(status().isOk());
		getJson("/api/v1/auth/session", session).andExpect(jsonPath("$.mfa").value("NOT_REQUIRED"));
	}

	@Test
	void enrolledAdministratorStillNeedsTheSecondFactor() throws Exception {
		TestUser user = newUser(newOrg(), Role.ADMIN);
		fullSession(user);
		var next = passwordSession(user);
		getJson("/api/v1/admin/members", next).andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("MFA_REQUIRED"));
	}

}
