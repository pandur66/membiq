package pt.layerone.membiq;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.ResultActions;
import pt.layerone.membiq.identity.Role;

class MemberIntegrationTests extends AbstractIntegrationTest {

	private Org org;

	private MockHttpSession session;

	@BeforeEach
	void setUp() throws Exception {
		this.org = newOrg();
		this.session = fullSession(newUser(this.org, Role.ADMIN)).session();
	}

	private ResultActions create(String number, String first, String last, String email) throws Exception {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("membershipNumber", number);
		body.put("firstName", first);
		body.put("lastName", last);
		if (email != null) {
			body.put("email", email);
		}
		return postJson("/api/v1/admin/members", body, this.session);
	}

	private String createId(String number, String first, String last, String email) throws Exception {
		return body(create(number, first, last, email).andExpect(status().isCreated())).get("id").asString();
	}

	@Test
	void createsAMemberWithEventAndAuditAndRejectsDuplicateNumbers() throws Exception {
		create("001", "Ana", "Silva", "ana@example.test").andExpect(status().isCreated())
			.andExpect(jsonPath("$.status").value("ACTIVE")).andExpect(jsonPath("$.membershipNumber").value("001"));
		assertThat(auditCount(this.org.id(), "MEMBER_CREATED")).isEqualTo(1);
		assertThat(count("select count(*) from membership_event where organization_id = ? and event_type = 'MEMBER_CREATED'", this.org.id())).isEqualTo(1);
		create("001", "Outra", "Pessoa", null).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("DUPLICATE_MEMBERSHIP_NUMBER"))
			.andExpect(jsonPath("$.type").value("https://layerone.pt/problems/duplicate-membership-number"))
			.andExpect(jsonPath("$.instance").value("/api/v1/admin/members"));
		// Surrounding whitespace is trimmed, so it is the same number.
		create("  001  ", "Outra", "Pessoa", null).andExpect(status().isConflict());
		assertThat(count("select count(*) from member where organization_id = ?", this.org.id())).isEqualTo(1);
	}

	@Test
	void sameNumberIsAllowedInAnotherOrganisationAndEmailMayBeShared() throws Exception {
		create("777", "Rui", "Costa", "familia@example.test").andExpect(status().isCreated());
		create("778", "Rita", "Costa", "familia@example.test").andExpect(status().isCreated());
		Org other = newOrg();
		MockHttpSession otherSession = fullSession(newUser(other, Role.ADMIN)).session();
		postJson("/api/v1/admin/members", Map.of("membershipNumber", "777", "firstName", "Rui", "lastName", "Costa"), otherSession)
			.andExpect(status().isCreated());
	}

	@Test
	void validationErrorsUseTheDocumentedFormat() throws Exception {
		var error = body(postJson("/api/v1/admin/members", Map.of("membershipNumber", " ", "email", "bad"), this.session)
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.type").value("https://layerone.pt/problems/validation-error"))
			.andExpect(jsonPath("$.title").exists()).andExpect(jsonPath("$.status").value(400))
			.andExpect(jsonPath("$.detail").exists()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR")));
		List<String> fields = new ArrayList<>();
		error.get("fieldErrors").forEach((e) -> {
			fields.add(e.get("field").asString());
			assertThat(e.get("code").asString()).isNotBlank();
			assertThat(e.get("message").asString()).isNotBlank();
		});
		assertThat(fields).contains("membershipNumber", "firstName", "lastName", "email");
		create("910", "A", "B", null).andExpect(status().isCreated());
		postJson("/api/v1/admin/members", Map.of("membershipNumber", "911", "firstName", "A", "lastName", "B",
				"validFrom", "2026-12-31", "validUntil", "2026-01-01"), this.session)
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_VALIDITY_PERIOD"));
	}

	@Test
	void searchFilterSortAndPaginate() throws Exception {
		for (int i = 1; i <= 7; i++) {
			createId("N" + i, "Nome" + i, "Apelido" + (8 - i), "m" + i + "@example.test");
		}
		createId("A_1", "Under", "Score", null);
		createId("AB1", "Percent", "Sign", null);
		var page = body(getJson("/api/v1/admin/members?size=3&page=0&sort=membershipNumber&direction=asc", this.session)
			.andExpect(status().isOk()).andExpect(jsonPath("$.totalItems").value(9)).andExpect(jsonPath("$.totalPages").value(3))
			.andExpect(jsonPath("$.items.length()").value(3)));
		// Collation decides how "A_1" and "AB1" order against each other; both sort before the "N" numbers.
		List<String> firstPage = new ArrayList<>();
		page.get("items").forEach((n) -> firstPage.add(n.get("membershipNumber").asString()));
		assertThat(firstPage.subList(0, 2)).containsExactlyInAnyOrder("A_1", "AB1");
		assertThat(firstPage.get(2)).isEqualTo("N1");
		getJson("/api/v1/admin/members?size=3&page=2", this.session).andExpect(jsonPath("$.items.length()").value(3));
		getJson("/api/v1/admin/members?size=3&page=3", this.session).andExpect(jsonPath("$.items.length()").value(0));
		// Sorting by last name: Apelido1 comes first (i = 7).
		getJson("/api/v1/admin/members?sort=lastName&direction=asc&size=1&q=apelido", this.session)
			.andExpect(jsonPath("$.items[0].lastName").value("Apelido1")).andExpect(jsonPath("$.totalItems").value(7));
		getJson("/api/v1/admin/members?sort=membershipNumber&direction=desc&size=1&q=nome", this.session)
			.andExpect(jsonPath("$.items[0].membershipNumber").value("N7"));
		// Search by number, name, e-mail; LIKE wildcards in the query are literal.
		getJson("/api/v1/admin/members?q=n3", this.session).andExpect(jsonPath("$.totalItems").value(1));
		getJson("/api/v1/admin/members?q=m5@example", this.session).andExpect(jsonPath("$.totalItems").value(1));
		getJson("/api/v1/admin/members?q=A_1", this.session).andExpect(jsonPath("$.totalItems").value(1));
		// "A_1" must not match "AB1" (unescaped '_' would), and "PC%" must not match "PCX" (unescaped '%' would).
		createId("PCX", "Pc", "Xis", null);
		createId("PC%", "Pc", "Percent", null);
		search("PC%").andExpect(jsonPath("$.totalItems").value(1)).andExpect(jsonPath("$.items[0].membershipNumber").value("PC%"));
		search("%").andExpect(jsonPath("$.totalItems").value(1));
		search("nome3 apelido5").andExpect(jsonPath("$.totalItems").value(1));
		// Filter by status.
		String id = createId("S1", "Susp", "Enso", null);
		postJson("/api/v1/admin/members/" + id + "/suspend", Map.of(), this.session).andExpect(status().isOk());
		getJson("/api/v1/admin/members?status=SUSPENDED", this.session).andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items[0].id").value(id));
		getJson("/api/v1/admin/members?status=ACTIVE", this.session).andExpect(jsonPath("$.totalItems").value(11));
		// Bad parameters are 400 in the standard format; unknown sort columns never reach SQL.
		getJson("/api/v1/admin/members?size=0", this.session).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		getJson("/api/v1/admin/members?size=101", this.session).andExpect(status().isBadRequest());
		getJson("/api/v1/admin/members?status=BOGUS", this.session).andExpect(status().isBadRequest());
		getJson("/api/v1/admin/members?sort=id;drop%20table%20member", this.session).andExpect(status().isOk());
		assertThat(count("select count(*) from member where organization_id = ?", this.org.id())).isEqualTo(12);
	}

	private ResultActions search(String q) throws Exception {
		return mvc.perform(withClient(get("/api/v1/admin/members")).queryParam("q", q).session(this.session));
	}

	@Test
	void patchUpdatesOnlyProvidedFieldsAndIgnoresStatus() throws Exception {
		String id = createId("P1", "Paulo", "Mendes", "paulo@example.test");
		patchJson("/api/v1/admin/members/" + id, Map.of("firstName", "Paulo Jorge", "email", "", "validUntil", "2027-06-30", "status", "TERMINATED"), this.session)
			.andExpect(status().isOk()).andExpect(jsonPath("$.firstName").value("Paulo Jorge"))
			.andExpect(jsonPath("$.email").doesNotExist()).andExpect(jsonPath("$.validUntil").value("2027-06-30"))
			.andExpect(jsonPath("$.lastName").value("Mendes")).andExpect(jsonPath("$.status").value("ACTIVE"));
		// JSON null clears a date.
		mvc.perform(patch("/api/v1/admin/members/" + id)
			.with(csrf()).contentType("application/json").content("{\"validUntil\":null}").session(this.session))
			.andExpect(status().isOk()).andExpect(jsonPath("$.validUntil").doesNotExist());
		// Changing the number to an existing one is a conflict.
		createId("P2", "Pedro", "Alves", null);
		patchJson("/api/v1/admin/members/" + id, Map.of("membershipNumber", "P2"), this.session)
			.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DUPLICATE_MEMBERSHIP_NUMBER"));
		patchJson("/api/v1/admin/members/" + id, Map.of("lastName", " "), this.session).andExpect(status().isBadRequest());
		var audit = jdbc.sql("select metadata::text from audit_event where organization_id = :o and action = 'MEMBER_UPDATED' and entity_id = :e")
			.param("o", this.org.id()).param("e", UUID.fromString(id)).query(String.class).list();
		assertThat(audit).isNotEmpty().allSatisfy((m) -> assertThat(m).doesNotContain("paulo@example.test").doesNotContain("Mendes"));
	}

	@Test
	void statusTransitionsFollowTheRulesAndRecordEvents() throws Exception {
		String id = createId("T1", "Teresa", "Lopes", null);
		String url = "/api/v1/admin/members/" + id;
		postJson(url + "/suspend", Map.of("reason", "Quotas em atraso"), this.session).andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("SUSPENDED"));
		postJson(url + "/suspend", Map.of(), this.session).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));
		postJson(url + "/activate", Map.of(), this.session).andExpect(jsonPath("$.status").value("ACTIVE"));
		postJson(url + "/expire", Map.of(), this.session).andExpect(jsonPath("$.status").value("EXPIRED"));
		postJson(url + "/terminate", Map.of("reason", "Pedido do associado"), this.session).andExpect(jsonPath("$.status").value("TERMINATED"));
		// Terminated members cannot be suspended or expired; reinstating needs a reason.
		postJson(url + "/suspend", Map.of(), this.session).andExpect(status().isConflict());
		postJson(url + "/activate", Map.of(), this.session).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("REASON_REQUIRED"));
		mvc.perform(post(url + "/activate").with(csrf()).session(this.session)).andExpect(status().isBadRequest());
		postJson(url + "/activate", Map.of("reason", "Cessação indevida"), this.session).andExpect(jsonPath("$.status").value("ACTIVE"));

		var events = body(getJson(url + "/events", this.session).andExpect(status().isOk()));
		assertThat(events.size()).isEqualTo(6);
		assertThat(events.get(0).get("newStatus").asString()).isEqualTo("ACTIVE");
		assertThat(events.get(0).get("previousStatus").asString()).isEqualTo("TERMINATED");
		assertThat(events.get(0).get("reason").asString()).isEqualTo("Cessação indevida");
		assertThat(events.get(5).get("eventType").asString()).isEqualTo("MEMBER_CREATED");
		assertThat(events.get(0).get("performedBy").asString()).isNotBlank();
		assertThat(auditCount(this.org.id(), "MEMBER_STATUS_CHANGED")).isEqualTo(5);
		// Audit metadata carries statuses only, never the free-text reason.
		var metadata = jdbc.sql("select metadata::text from audit_event where organization_id = :o and action = 'MEMBER_STATUS_CHANGED'")
			.param("o", this.org.id()).query(String.class).list();
		assertThat(metadata).allSatisfy((m) -> assertThat(m).contains("previousStatus", "newStatus").doesNotContain("Quotas").doesNotContain("Cessação"));
		getJson(url, this.session).andExpect(jsonPath("$.status").value("ACTIVE"));
	}

	@Test
	void unknownOrMalformedIdsAndBodiesAreHandled() throws Exception {
		getJson("/api/v1/admin/members/" + UUID.randomUUID(), this.session).andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
		getJson("/api/v1/admin/members/not-a-uuid", this.session).andExpect(status().isBadRequest());
		mvc.perform(post("/api/v1/admin/members").with(csrf()).contentType("application/json").content("{broken").session(this.session))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
	}

}
