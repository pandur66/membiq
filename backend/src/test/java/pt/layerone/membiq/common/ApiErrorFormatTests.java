package pt.layerone.membiq.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import pt.layerone.membiq.AbstractIntegrationTest;
import pt.layerone.membiq.identity.Role;

/** SPECIFICATION.md §9.8: every error has the same shape and leaks nothing internal. */
class ApiErrorFormatTests extends AbstractIntegrationTest {

	@Test
	void unmappedAuthenticatedRouteIs404InTheStandardFormat() throws Exception {
		MockHttpSession session = fullSession(newUser(newOrg(), Role.ADMIN)).session();
		getJson("/api/v1/admin/does-not-exist", session).andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND")).andExpect(jsonPath("$.status").value(404))
			.andExpect(jsonPath("$.instance").value("/api/v1/admin/does-not-exist"))
			.andExpect(jsonPath("$.trace").doesNotExist());
	}

	@Test
	void wrongMethodIs405() throws Exception {
		MockHttpSession session = fullSession(newUser(newOrg(), Role.ADMIN)).session();
		mvc.perform(delete("/api/v1/admin/members").with(csrf()).session(session)).andExpect(status().isMethodNotAllowed())
			.andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
	}

	@Test
	void unknownApiPathsAreDeniedForAnonymousCallers() throws Exception {
		getJson("/api/v1/whatever", null).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
	}

	@Test
	void securityErrorsCarryTheSameFields() throws Exception {
		String body = getJson("/api/v1/admin/members", null).andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
		var json = this.json.readTree(body);
		for (String field : new String[] { "type", "title", "status", "detail", "instance", "code" }) {
			assertThat(json.has(field)).as(field).isTrue();
		}
		assertThat(json.get("type").asString()).startsWith(ApiError.TYPE_BASE);
	}

	@Test
	void forbiddenForNonOwnersIsInTheStandardFormat() throws Exception {
		MockHttpSession session = fullSession(newUser(newOrg(), Role.ADMIN)).session();
		getJson("/api/v1/admin/audit-events", session).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
	}

	@Test
	void openApiDocumentIsOnlyAvailableToAuthenticatedAdministrators() throws Exception {
		getJson("/v3/api-docs", null).andExpect(status().isUnauthorized());
		MockHttpSession session = fullSession(newUser(newOrg(), Role.ADMIN)).session();
		getJson("/v3/api-docs", session).andExpect(status().isOk()).andExpect(jsonPath("$.paths['/api/v1/admin/members']").exists())
			.andExpect(jsonPath("$.paths['/api/v1/auth/login']").exists());
	}

}
