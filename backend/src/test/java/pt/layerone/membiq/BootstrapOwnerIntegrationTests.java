package pt.layerone.membiq;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.TestPropertySource;

/** Secure provisioning of the first OWNER (plan §4 delta 9). Own Spring context, therefore its own empty database. */
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = { "membiq.bootstrap.owner-email=primeiro.owner@example.test",
		"membiq.bootstrap.owner-password=bootstrap-secret-passphrase",
		"membiq.bootstrap.organization-name=Associação Exemplo, Lda." })
class BootstrapOwnerIntegrationTests extends AbstractIntegrationTest {

	@Test
	void createsOrganisationAndOwnerOnceWithoutLeakingTheSecret(CapturedOutput output) throws Exception {
		assertThat(count("select count(*) from organization_user where role = 'OWNER'")).isEqualTo(1);
		String slug = jdbc.sql("select slug from organization").query(String.class).single();
		assertThat(slug).isEqualTo("associacao-exemplo-lda");
		String hash = jdbc.sql("select password_hash from app_user where lower(email) = 'primeiro.owner@example.test'")
			.query(String.class).single();
		assertThat(hash).startsWith("{argon2}").doesNotContain("bootstrap-secret-passphrase");
		assertThat(count("select count(*) from audit_event where action = 'BOOTSTRAP_OWNER_CREATED'")).isEqualTo(1);
		assertThat(output.getAll()).doesNotContain("bootstrap-secret-passphrase").contains("Bootstrap OWNER created");

		// The owner can sign in and is told to enrol (MFA is required by default).
		var session = new org.springframework.mock.web.MockHttpSession();
		postJson("/api/v1/auth/login", Map.of("email", "primeiro.owner@example.test", "password", "bootstrap-secret-passphrase"), session)
			.andExpect(status().isOk()).andExpect(jsonPath("$.role").value("OWNER"))
			.andExpect(jsonPath("$.organizationName").value("Associação Exemplo, Lda."))
			.andExpect(jsonPath("$.mfa").value("ENROLMENT_REQUIRED"));
		getJson("/api/v1/admin/members", session).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("MFA_REQUIRED"));
	}

}
