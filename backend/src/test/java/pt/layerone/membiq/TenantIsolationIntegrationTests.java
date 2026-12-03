package pt.layerone.membiq;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockHttpSession;
import pt.layerone.membiq.identity.Role;

/**
 * Negative cross-tenant tests (spec §6.5, §12.3). Organisation A owns a member, audit trail and users; an
 * administrator of organisation B must not read, change, count or infer any of it, even when supplying A's identifiers.
 */
class TenantIsolationIntegrationTests extends AbstractIntegrationTest {

	private Org a;

	private Org b;

	private MockHttpSession sessionA;

	private MockHttpSession sessionB;

	private String memberA;

	private String memberB;

	@BeforeEach
	void setUp() throws Exception {
		this.a = newOrg();
		this.b = newOrg();
		this.sessionA = fullSession(newUser(this.a, Role.OWNER)).session();
		this.sessionB = fullSession(newUser(this.b, Role.OWNER)).session();
		this.memberA = body(postJson("/api/v1/admin/members",
				Map.of("membershipNumber", "100", "firstName", "Alice", "lastName", "Alfa", "email", "alice@example.test"), this.sessionA)
			.andExpect(status().isCreated())).get("id").asString();
		this.memberB = body(postJson("/api/v1/admin/members",
				Map.of("membershipNumber", "100", "firstName", "Bruno", "lastName", "Beta"), this.sessionB)
			.andExpect(status().isCreated())).get("id").asString();
	}

	@Test
	void otherOrganisationsMemberIsNotFoundForEveryOperation() throws Exception {
		String url = "/api/v1/admin/members/" + this.memberA;
		getJson(url, this.sessionB).andExpect(status().isNotFound());
		getJson(url + "/events", this.sessionB).andExpect(status().isNotFound());
		patchJson(url, Map.of("firstName", "Hacked"), this.sessionB).andExpect(status().isNotFound());
		for (String action : List.of("activate", "suspend", "terminate", "expire")) {
			postJson(url + "/" + action, Map.of(), this.sessionB).andExpect(status().isNotFound());
		}
		// Nothing changed in A.
		getJson(url, this.sessionA).andExpect(status().isOk()).andExpect(jsonPath("$.firstName").value("Alice"))
			.andExpect(jsonPath("$.status").value("ACTIVE"));
		assertThat(count("select count(*) from membership_event where member_id = ?", UUID.fromString(this.memberA))).isEqualTo(1);
		assertThat(auditCount(this.a.id(), "MEMBER_UPDATED")).isZero();
		assertThat(auditCount(this.b.id(), "MEMBER_UPDATED")).isZero();
	}

	@Test
	void listsAndSearchesNeverLeakAcrossOrganisations() throws Exception {
		getJson("/api/v1/admin/members", this.sessionB).andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items[0].id").value(this.memberB));
		getJson("/api/v1/admin/members?q=alice", this.sessionB).andExpect(jsonPath("$.totalItems").value(0));
		getJson("/api/v1/admin/members?q=alice@example.test", this.sessionB).andExpect(jsonPath("$.totalItems").value(0));
		// A client-supplied organisation id has no effect.
		getJson("/api/v1/admin/members?organizationId=" + this.a.id() + "&organization_id=" + this.a.id(), this.sessionB)
			.andExpect(jsonPath("$.totalItems").value(1)).andExpect(jsonPath("$.items[0].id").value(this.memberB));
	}

	@Test
	void organisationIdInBodyOrParameterIsNeverUsedForCreation() throws Exception {
		String id = body(postJson("/api/v1/admin/members?organizationId=" + this.a.id(), Map.of("membershipNumber", "200",
				"firstName", "Carla", "lastName", "Gama", "organizationId", this.a.id().toString()), this.sessionB)
			.andExpect(status().isCreated())).get("id").asString();
		UUID owner = jdbc.sql("select organization_id from member where id = :id").param("id", UUID.fromString(id))
			.query(UUID.class).single();
		assertThat(owner).isEqualTo(this.b.id());
		getJson("/api/v1/admin/members/" + id, this.sessionA).andExpect(status().isNotFound());
	}

	@Test
	void auditTrailIsScopedAndRestrictedToOwners() throws Exception {
		var auditA = body(getJson("/api/v1/admin/audit-events?size=100", this.sessionA).andExpect(status().isOk()));
		var auditB = body(getJson("/api/v1/admin/audit-events?size=100", this.sessionB).andExpect(status().isOk()));
		List<String> idsA = new ArrayList<>();
		auditA.get("items").forEach((e) -> idsA.add(e.get("entityId").asString()));
		List<String> idsB = new ArrayList<>();
		auditB.get("items").forEach((e) -> idsB.add(e.get("entityId").asString()));
		assertThat(idsA).contains(this.memberA).doesNotContain(this.memberB);
		assertThat(idsB).contains(this.memberB).doesNotContain(this.memberA);
		assertThat(auditA.get("totalItems").asLong()).isEqualTo(count("select count(*) from audit_event where organization_id = ?", this.a.id()));
		// ADMIN (non-owner) is not allowed to read the audit trail.
		MockHttpSession admin = fullSession(newUser(this.a, Role.ADMIN)).session();
		getJson("/api/v1/admin/audit-events", admin).andExpect(status().isForbidden());
	}

	@Test
	void usersAreScopedToTheirOrganisation() throws Exception {
		TestUser extra = newUser(this.a, Role.ADMIN);
		var users = body(getJson("/api/v1/admin/users", this.sessionB).andExpect(status().isOk()));
		List<String> ids = new ArrayList<>();
		users.forEach((u) -> ids.add(u.get("userId").asString()));
		assertThat(ids).doesNotContain(extra.id().toString());
	}

	@Test
	void databaseRefusesCrossTenantMembershipEvents() {
		// membership_event references (member_id, organization_id): a row cannot point at another tenant's member.
		assertThatThrownBy(() -> jdbc.sql("""
				insert into membership_event (id, organization_id, member_id, event_type, new_status)
				values (:id, :org, :member, 'STATUS_CHANGED', 'ACTIVE')
				""").param("id", UUID.randomUUID()).param("org", this.b.id()).param("member", UUID.fromString(this.memberA)).update())
			.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void sessionOfADisabledUserIsRejectedImmediately() throws Exception {
		TestUser user = newUser(this.a, Role.ADMIN);
		MockHttpSession session = fullSession(user).session();
		getJson("/api/v1/admin/members", session).andExpect(status().isOk());
		jdbc.sql("update app_user set status = 'DISABLED' where id = :id").param("id", user.id()).update();
		getJson("/api/v1/admin/members", session).andExpect(status().isUnauthorized());
		postJson("/api/v1/auth/login", Map.of("email", user.email(), "password", PASSWORD), null).andExpect(status().isUnauthorized());
	}

}
