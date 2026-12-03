package pt.layerone.membiq;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import pt.layerone.membiq.identity.Role;

/** Administrator accounts, roles and the audited MFA reset (plan D5). */
class AdminUsersIntegrationTests extends AbstractIntegrationTest {

	@Test
	void ownerResetsMfaOfAnotherAdministratorAndItIsAudited() throws Exception {
		Org org = newOrg();
		TestUser owner = newUser(org, Role.OWNER);
		TestUser admin = newUser(org, Role.ADMIN);
		MockHttpSession ownerSession = fullSession(owner).session();
		MockHttpSession adminSession = fullSession(admin).session();
		getJson("/api/v1/admin/members", adminSession).andExpect(status().isOk());

		postJson("/api/v1/admin/users/" + admin.id() + "/mfa/reset", Map.of(), ownerSession).andExpect(status().isNoContent());

		assertThat(count("select count(*) from mfa_totp where user_id = ?", admin.id())).isZero();
		assertThat(count("select count(*) from mfa_recovery_code where user_id = ?", admin.id())).isZero();
		assertThat(users.findById(admin.id()).orElseThrow().mfaEnabled()).isFalse();
		// Existing session of the target is gone.
		getJson("/api/v1/admin/members", adminSession).andExpect(status().isUnauthorized());
		// Audited with actor and target, no secrets.
		var row = jdbc.sql("select actor_user_id, entity_id, metadata::text as metadata from audit_event where organization_id = :o and action = 'MFA_RESET'")
			.param("o", org.id()).query((rs, n) -> new Object[] { rs.getObject("actor_user_id"), rs.getObject("entity_id"), rs.getString("metadata") }).single();
		assertThat(row[0]).isEqualTo(owner.id());
		assertThat(row[1]).isEqualTo(admin.id());
		assertThat((String) row[2]).contains(admin.id().toString());
		// The target must enrol again at next login.
		MockHttpSession again = passwordSession(admin);
		getJson("/api/v1/auth/session", again).andExpect(jsonPath("$.mfa").value("ENROLMENT_REQUIRED"));
	}

	@Test
	void adminCannotResetMfaOrCreateUsers() throws Exception {
		Org org = newOrg();
		TestUser admin = newUser(org, Role.ADMIN);
		TestUser other = newUser(org, Role.ADMIN);
		MockHttpSession session = fullSession(admin).session();
		postJson("/api/v1/admin/users/" + other.id() + "/mfa/reset", Map.of(), session).andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("FORBIDDEN"));
		postJson("/api/v1/admin/users", Map.of("email", "x-" + java.util.UUID.randomUUID() + "@example.test", "displayName", "X", "role", "ADMIN"), session)
			.andExpect(status().isForbidden());
	}

	@Test
	void ownerCannotResetOwnMfa() throws Exception {
		TestUser owner = newUser(newOrg(), Role.OWNER);
		MockHttpSession session = fullSession(owner).session();
		postJson("/api/v1/admin/users/" + owner.id() + "/mfa/reset", Map.of(), session).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("CANNOT_RESET_OWN_MFA"));
	}

	@Test
	void mfaResetAcrossOrganisationsIsNotFoundAndChangesNothing() throws Exception {
		TestUser ownerB = newUser(newOrg(), Role.OWNER);
		TestUser adminA = newUser(newOrg(), Role.ADMIN);
		fullSession(adminA);
		MockHttpSession sessionB = fullSession(ownerB).session();
		postJson("/api/v1/admin/users/" + adminA.id() + "/mfa/reset", Map.of(), sessionB).andExpect(status().isNotFound());
		assertThat(users.findById(adminA.id()).orElseThrow().mfaEnabled()).isTrue();
		assertThat(count("select count(*) from mfa_totp where user_id = ?", adminA.id())).isEqualTo(1);
		assertThat(auditCount(adminA.org().id(), "MFA_RESET")).isZero();
	}

	@Test
	void ownerCreatesAnAdministratorWhoSetsAPasswordFromTheEmailLink() throws Exception {
		Org org = newOrg();
		TestUser owner = newUser(org, Role.OWNER);
		MockHttpSession session = fullSession(owner).session();
		String email = "new-admin-" + java.util.UUID.randomUUID() + "@example.test";
		var created = body(postJson("/api/v1/admin/users", Map.of("email", email, "displayName", "Nova Pessoa", "role", "ADMIN"), session)
			.andExpect(status().isCreated()).andExpect(jsonPath("$.role").value("ADMIN")));
		assertThat(created.has("passwordHash")).isFalse();
		assertThat(auditCount(org.id(), "USER_CREATED")).isEqualTo(1);

		Matcher m = Pattern.compile("#token=([A-Za-z0-9_-]+)").matcher(mail.sent().reversed().stream()
			.filter((e) -> e.to().equals(email)).findFirst().orElseThrow().textBody());
		assertThat(m.find()).isTrue();
		// The random initial password is unusable; the link sets a real one.
		postJson("/api/v1/auth/password/reset", Map.of("token", m.group(1), "newPassword", "my-chosen-passphrase"), null)
			.andExpect(status().isNoContent());
		postJson("/api/v1/auth/login", Map.of("email", email, "password", "my-chosen-passphrase"), null).andExpect(status().isOk());
		// Duplicate email.
		postJson("/api/v1/admin/users", Map.of("email", email.toUpperCase(), "displayName", "Outra", "role", "ADMIN"), session)
			.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EMAIL_IN_USE"));
	}

	@Test
	void userListIsScopedToTheCallersOrganisation() throws Exception {
		Org a = newOrg();
		Org b = newOrg();
		TestUser ownerA = newUser(a, Role.OWNER);
		TestUser adminA = newUser(a, Role.ADMIN);
		TestUser adminB = newUser(b, Role.ADMIN);
		var list = body(getJson("/api/v1/admin/users", fullSession(ownerA).session()).andExpect(status().isOk()));
		var ids = new java.util.ArrayList<String>();
		list.forEach((n) -> ids.add(n.get("userId").asString()));
		assertThat(ids).containsExactlyInAnyOrder(ownerA.id().toString(), adminA.id().toString())
			.doesNotContain(adminB.id().toString());
	}

}
