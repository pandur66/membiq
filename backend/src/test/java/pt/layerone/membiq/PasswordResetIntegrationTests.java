package pt.layerone.membiq;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import pt.layerone.membiq.identity.Role;
import pt.layerone.membiq.mail.EmailSender;

/** Password reset tokens: short-lived, single-use, hashed at rest, never logged (spec §5.2, §12.2). */
class PasswordResetIntegrationTests extends AbstractIntegrationTest {

	private static final Pattern TOKEN = Pattern.compile("#token=([A-Za-z0-9_-]+)");

	private static final String NEW_PASSWORD = "a-brand-new-passphrase";

	private String latestToken(TestUser user) {
		EmailSender.OutgoingEmail email = mail.sent().reversed().stream()
			.filter((e) -> e.to().equals(user.email())).findFirst().orElseThrow();
		Matcher m = TOKEN.matcher(email.textBody());
		assertThat(m.find()).isTrue();
		return m.group(1);
	}

	private void forgot(String email) throws Exception {
		postJson("/api/v1/auth/password/forgot", Map.of("email", email), null).andExpect(status().isAccepted());
	}

	@Test
	void unknownEmailGetsTheSameResponseAndNoEmail() throws Exception {
		String unknown = "nobody-" + java.util.UUID.randomUUID() + "@example.test";
		forgot(unknown);
		assertThat(mail.sent()).noneMatch((e) -> e.to().equals(unknown));
	}

	@Test
	void resetFlowWorksOnceAndStoresOnlyAHash() throws Exception {
		TestUser user = newUser(newOrg(), Role.ADMIN);
		forgot(user.email());
		String token = latestToken(user);
		// The link carries the token in the fragment, not in a path or query.
		assertThat(mail.sent().getLast().textBody()).contains("/admin/reset-password#token=");
		byte[] expectedHash = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
		byte[] stored = jdbc.sql("select token_hash from password_reset_token where user_id = :u and used_at is null")
			.param("u", user.id()).query((rs, n) -> rs.getBytes(1)).single();
		assertThat(stored).isEqualTo(expectedHash).isNotEqualTo(token.getBytes(StandardCharsets.UTF_8));

		postJson("/api/v1/auth/password/reset", Map.of("token", token, "newPassword", NEW_PASSWORD), null)
			.andExpect(status().isNoContent());
		// Single use.
		postJson("/api/v1/auth/password/reset", Map.of("token", token, "newPassword", "another-long-passphrase"), null)
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
		// New password works, old does not.
		postJson("/api/v1/auth/login", Map.of("email", user.email(), "password", NEW_PASSWORD), null).andExpect(status().isOk());
		postJson("/api/v1/auth/login", Map.of("email", user.email(), "password", PASSWORD), null).andExpect(status().isUnauthorized());
		assertThat(auditCount(user.org().id(), "PASSWORD_RESET_REQUESTED")).isEqualTo(1);
		assertThat(auditCount(user.org().id(), "PASSWORD_RESET_COMPLETED")).isEqualTo(1);
	}

	@Test
	void expiredTokenIsRejected() throws Exception {
		TestUser user = newUser(newOrg(), Role.ADMIN);
		forgot(user.email());
		String token = latestToken(user);
		clock.advance(Duration.ofMinutes(31));
		postJson("/api/v1/auth/password/reset", Map.of("token", token, "newPassword", NEW_PASSWORD), null)
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
	}

	@Test
	void unknownTokenIsRejected() throws Exception {
		postJson("/api/v1/auth/password/reset", Map.of("token", "not-a-real-token", "newPassword", NEW_PASSWORD), null)
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
	}

	@Test
	void weakPasswordDoesNotBurnTheToken() throws Exception {
		TestUser user = newUser(newOrg(), Role.ADMIN);
		forgot(user.email());
		String token = latestToken(user);
		postJson("/api/v1/auth/password/reset", Map.of("token", token, "newPassword", "short"), null)
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("WEAK_PASSWORD"));
		postJson("/api/v1/auth/password/reset", Map.of("token", token, "newPassword", NEW_PASSWORD), null)
			.andExpect(status().isNoContent());
	}

	@Test
	void requestingANewTokenInvalidatesThePreviousOne() throws Exception {
		TestUser user = newUser(newOrg(), Role.ADMIN);
		forgot(user.email());
		String first = latestToken(user);
		forgot(user.email());
		String second = latestToken(user);
		assertThat(second).isNotEqualTo(first);
		postJson("/api/v1/auth/password/reset", Map.of("token", first, "newPassword", NEW_PASSWORD), null)
			.andExpect(status().isBadRequest());
		postJson("/api/v1/auth/password/reset", Map.of("token", second, "newPassword", NEW_PASSWORD), null)
			.andExpect(status().isNoContent());
	}

	@Test
	void resetEndsExistingSessionsAndClearsLockout() throws Exception {
		TestUser user = newUser(newOrg(), Role.ADMIN);
		Authenticated enrolled = fullSession(user);
		getJson("/api/v1/admin/members", enrolled.session()).andExpect(status().isOk());
		for (int i = 0; i < 5; i++) {
			postJson("/api/v1/auth/login", Map.of("email", user.email(), "password", "wrong-password-" + i), null);
			clock.advance(Duration.ofSeconds(10));
		}
		forgot(user.email());
		postJson("/api/v1/auth/password/reset", Map.of("token", latestToken(user), "newPassword", NEW_PASSWORD), null)
			.andExpect(status().isNoContent());
		getJson("/api/v1/admin/members", enrolled.session()).andExpect(status().isUnauthorized());
		postJson("/api/v1/auth/login", Map.of("email", user.email(), "password", NEW_PASSWORD), null).andExpect(status().isOk());
		// MFA is kept: the user still needs the second factor.
		assertThat(users.findById(user.id()).orElseThrow().mfaEnabled()).isTrue();
	}

	@Test
	void forgotIsRateLimitedPerAccount() throws Exception {
		TestUser user = newUser(newOrg(), Role.ADMIN);
		for (int i = 0; i < 3; i++) {
			forgot(user.email());
		}
		postJson("/api/v1/auth/password/forgot", Map.of("email", user.email()), null)
			.andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
	}

	@Test
	void invalidEmailFormatIsAValidationError() throws Exception {
		postJson("/api/v1/auth/password/forgot", Map.of("email", "not-an-email"), null)
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.fieldErrors[0].field").value("email"));
		assertThat(new MockHttpSession()).isNotNull();
	}

}
