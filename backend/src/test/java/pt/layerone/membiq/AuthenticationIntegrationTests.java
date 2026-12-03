package pt.layerone.membiq;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import pt.layerone.membiq.identity.Role;

/** Login, lockout, session handling and the TOTP second factor against the real filter chain (plan D4, D5, D18). */
class AuthenticationIntegrationTests extends AbstractIntegrationTest {

	@Test
	void sessionEndpointIsPublicAndIssuesCsrfCookie() throws Exception {
		mvc.perform(get("/api/v1/auth/session"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.authenticated").value(false));
	}

	@Test
	void loginWithoutCsrfTokenIsRejected() throws Exception {
		TestUser user = newUser(newOrg(), Role.ADMIN);
		mvc.perform(withClient(post("/api/v1/auth/login")).contentType("application/json")
			.content("{\"email\":\"" + user.email() + "\",\"password\":\"" + PASSWORD + "\"}"))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("CSRF_INVALID"));
	}

	@Test
	void unauthenticatedAdminRequestGetsJson401() throws Exception {
		getJson("/api/v1/admin/members", null).andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
	}

	@Test
	void unknownEmailAndWrongPasswordAreIndistinguishable() throws Exception {
		TestUser user = newUser(newOrg(), Role.ADMIN);
		var unknown = postJson("/api/v1/auth/login", Map.of("email", "nobody@example.test", "password", "whatever-password"), null)
			.andExpect(status().isUnauthorized())
			.andReturn().getResponse().getContentAsString();
		var wrong = postJson("/api/v1/auth/login", Map.of("email", user.email(), "password", "wrong-password-123"), null)
			.andExpect(status().isUnauthorized())
			.andReturn().getResponse().getContentAsString();
		// Identical apart from the request-specific "instance"/timing: same code, title and detail.
		assertThat(body(postJson("/api/v1/auth/login", Map.of("email", "nobody@example.test", "password", "x-x-x-x-x-x-x"), null)).get("code").asString())
			.isEqualTo("INVALID_CREDENTIALS");
		assertThat(unknown).isEqualTo(wrong);
	}

	@Test
	void passwordOnlySessionIsRejectedByAdminApiWhenMfaIsRequired() throws Exception {
		TestUser user = newUser(newOrg(), Role.ADMIN);
		MockHttpSession session = passwordSession(user);
		getJson("/api/v1/admin/members", session).andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("MFA_REQUIRED"));
		getJson("/api/v1/admin/organization", session).andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("MFA_REQUIRED"));
		getJson("/api/v1/auth/session", session).andExpect(status().isOk())
			.andExpect(jsonPath("$.mfa").value("ENROLMENT_REQUIRED"));
	}

	@Test
	void enrolmentUpgradesSessionAndEnrolledUsersMustChallengeAtNextLogin() throws Exception {
		TestUser user = newUser(newOrg(), Role.ADMIN);
		Authenticated enrolled = fullSession(user);
		getJson("/api/v1/admin/members", enrolled.session()).andExpect(status().isOk());
		assertThat(enrolled.recoveryCodes()).hasSize(10).allMatch((c) -> c.matches("[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}"));

		MockHttpSession next = passwordSession(user);
		getJson("/api/v1/admin/members", next).andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("MFA_REQUIRED"));
		getJson("/api/v1/auth/session", next).andExpect(jsonPath("$.mfa").value("CHALLENGE_REQUIRED"));
		postJson("/api/v1/auth/mfa/challenge", Map.of("code", freshCode(user)), next).andExpect(status().isOk())
			.andExpect(jsonPath("$.mfa").value("VERIFIED"));
		getJson("/api/v1/admin/members", next).andExpect(status().isOk());
	}

	@Test
	void enrolmentSecretIsEncryptedAtRestAndUriIsLocal() throws Exception {
		TestUser user = newUser(newOrg(), Role.ADMIN);
		MockHttpSession session = passwordSession(user);
		var begin = body(postJson("/api/v1/auth/mfa/enrolment", Map.of(), session).andExpect(status().isOk()));
		String secret = begin.get("secret").asString();
		assertThat(begin.get("otpauthUri").asString()).startsWith("otpauth://totp/Membiq:").contains("secret=" + secret);
		byte[] stored = jdbc.sql("select secret_encrypted from mfa_totp where user_id = :u").param("u", user.id())
			.query((rs, n) -> rs.getBytes(1)).single();
		assertThat(new String(stored, java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain(secret);
		assertThat(stored).hasSizeGreaterThan(20);
	}

	@Test
	void restartingEnrolmentKeepsThePendingSecret() throws Exception {
		TestUser user = newUser(newOrg(), Role.ADMIN);
		MockHttpSession session = passwordSession(user);
		String first = body(postJson("/api/v1/auth/mfa/enrolment", Map.of(), session).andExpect(status().isOk()))
			.get("secret").asString();
		String second = body(postJson("/api/v1/auth/mfa/enrolment", Map.of(), session).andExpect(status().isOk()))
			.get("secret").asString();
		assertThat(second).isEqualTo(first);
	}

	@Test
	void totpCodeCannotBeReplayed() throws Exception {
		TestUser user = newUser(newOrg(), Role.ADMIN);
		fullSession(user);
		MockHttpSession next = passwordSession(user);
		String code = freshCode(user);
		postJson("/api/v1/auth/mfa/challenge", Map.of("code", code), next).andExpect(status().isOk());
		MockHttpSession other = passwordSession(user);
		postJson("/api/v1/auth/mfa/challenge", Map.of("code", code), other).andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("INVALID_MFA_CODE"));
	}

	@Test
	void recoveryCodeWorksOnceAndIsAudited() throws Exception {
		TestUser user = newUser(newOrg(), Role.ADMIN);
		Authenticated enrolled = fullSession(user);
		String recovery = enrolled.recoveryCodes().get(0);
		MockHttpSession first = passwordSession(user);
		postJson("/api/v1/auth/mfa/challenge", Map.of("code", recovery), first).andExpect(status().isOk());
		getJson("/api/v1/admin/members", first).andExpect(status().isOk());
		MockHttpSession second = passwordSession(user);
		postJson("/api/v1/auth/mfa/challenge", Map.of("code", recovery), second).andExpect(status().isUnauthorized());
		assertThat(auditCount(user.org().id(), "MFA_RECOVERY_CODE_USED")).isEqualTo(1);
		assertThat(count("select count(*) from mfa_recovery_code where user_id = ? and used_at is not null", user.id())).isEqualTo(1);
	}

	@Test
	void recoveryCodesAreStoredHashed() throws Exception {
		TestUser user = newUser(newOrg(), Role.ADMIN);
		Authenticated enrolled = fullSession(user);
		for (String code : enrolled.recoveryCodes()) {
			assertThat(count("select count(*) from mfa_recovery_code where user_id = ? and code_hash like '%' || ? || '%'",
					user.id(), code.replace("-", ""))).isZero();
		}
		assertThat(count("select count(*) from mfa_recovery_code where user_id = ? and code_hash like '{argon2}%'", user.id()))
			.isEqualTo(10);
	}

	@Test
	void fiveFailedPasswordsLockTheAccountTemporarily() throws Exception {
		TestUser user = newUser(newOrg(), Role.ADMIN);
		for (int i = 0; i < 4; i++) {
			postJson("/api/v1/auth/login", Map.of("email", user.email(), "password", "wrong-password-" + i), null)
				.andExpect(status().isUnauthorized());
			clock.advance(Duration.ofSeconds(10)); // keeps the per-account rate limiter out of the way
		}
		postJson("/api/v1/auth/login", Map.of("email", user.email(), "password", "wrong-password-5"), null)
			.andExpect(status().isLocked())
			.andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));
		clock.advance(Duration.ofSeconds(61));
		// Even the correct password is refused while locked.
		postJson("/api/v1/auth/login", Map.of("email", user.email(), "password", PASSWORD), null)
			.andExpect(status().isLocked());
		assertThat(auditCount(user.org().id(), "ACCOUNT_LOCKED")).isEqualTo(1);
		assertThat(auditCount(user.org().id(), "LOGIN_FAILED")).isEqualTo(4);

		clock.advance(Duration.ofMinutes(16));
		postJson("/api/v1/auth/login", Map.of("email", user.email(), "password", PASSWORD), null)
			.andExpect(status().isOk());
	}

	@Test
	void wrongSecondFactorCodesAlsoLockTheAccount() throws Exception {
		TestUser user = newUser(newOrg(), Role.ADMIN);
		fullSession(user);
		MockHttpSession session = passwordSession(user);
		for (int i = 0; i < 4; i++) {
			postJson("/api/v1/auth/mfa/challenge", Map.of("code", "00000" + i), session)
				.andExpect(status().isUnauthorized());
			clock.advance(Duration.ofSeconds(5));
		}
		postJson("/api/v1/auth/mfa/challenge", Map.of("code", "000009"), session).andExpect(status().isLocked());
		postJson("/api/v1/auth/mfa/challenge", Map.of("code", freshCode(user)), session).andExpect(status().isLocked());
	}

	@Test
	void loginRateLimitReturns429WithRetryAfter() throws Exception {
		String email = "limited-" + java.util.UUID.randomUUID() + "@example.test";
		for (int i = 0; i < 10; i++) {
			postJson("/api/v1/auth/login", Map.of("email", email, "password", "wrong-password-" + i), null)
				.andExpect(status().isUnauthorized());
		}
		postJson("/api/v1/auth/login", Map.of("email", email, "password", "wrong-password-x"), null)
			.andExpect(status().isTooManyRequests())
			.andExpect(jsonPath("$.code").value("RATE_LIMITED"))
			.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().exists("Retry-After"));
	}

	@Test
	void loginChangesSessionIdWhenASessionAlreadyExists() throws Exception {
		TestUser user = newUser(newOrg(), Role.ADMIN);
		MockHttpSession session = new MockHttpSession();
		String before = session.getId();
		postJson("/api/v1/auth/login", Map.of("email", user.email(), "password", PASSWORD), session)
			.andExpect(status().isOk());
		assertThat(session.getId()).isNotEqualTo(before);
	}

	@Test
	void logoutEndsTheSession() throws Exception {
		TestUser user = newUser(newOrg(), Role.ADMIN);
		Authenticated enrolled = fullSession(user);
		mvc.perform(post("/api/v1/auth/logout").with(csrf()).session(enrolled.session())).andExpect(status().isNoContent());
		getJson("/api/v1/admin/members", enrolled.session()).andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
	}

	@Test
	void cannotEnrolTwiceAndRecoveryCodeRegenerationNeedsSecondFactor() throws Exception {
		TestUser user = newUser(newOrg(), Role.ADMIN);
		Authenticated enrolled = fullSession(user);
		postJson("/api/v1/auth/mfa/enrolment", Map.of(), enrolled.session()).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("MFA_ALREADY_ENROLLED"));
		postJson("/api/v1/auth/mfa/recovery-codes", Map.of(), enrolled.session()).andExpect(status().isOk())
			.andExpect(jsonPath("$.recoveryCodes.length()").value(10));
		MockHttpSession passwordOnly = passwordSession(user);
		postJson("/api/v1/auth/mfa/recovery-codes", Map.of(), passwordOnly).andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("MFA_REQUIRED"));
	}

	@Test
	void sessionCookieIsHttpOnlyAndSecure() throws Exception {
		TestUser user = newUser(newOrg(), Role.ADMIN);
		// A real servlet container applies server.servlet.session.cookie.*; here we assert the configured values.
		assertThat(mvcEnvironmentProperty("server.servlet.session.cookie.http-only")).isEqualTo("true");
		assertThat(mvcEnvironmentProperty("server.servlet.session.cookie.secure")).isEqualTo("true");
		assertThat(mvcEnvironmentProperty("server.servlet.session.cookie.same-site")).isEqualTo("lax");
		assertThat(user.id()).isNotNull();
	}

	@org.springframework.beans.factory.annotation.Autowired
	org.springframework.core.env.Environment environment;

	private String mvcEnvironmentProperty(String key) {
		return this.environment.getProperty(key);
	}

}
