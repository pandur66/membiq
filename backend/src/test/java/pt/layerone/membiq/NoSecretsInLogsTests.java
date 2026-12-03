package pt.layerone.membiq;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import pt.layerone.membiq.identity.Role;

/** AGENTS.md / spec §12.1: no passwords, tokens, TOTP secrets or recovery codes in logs or audit metadata. */
@ExtendWith(OutputCaptureExtension.class)
class NoSecretsInLogsTests extends AbstractIntegrationTest {

	@Test
	void sensitiveFlowsLeaveNoSecretsInLogsOrAudit(CapturedOutput output) throws Exception {
		Org org = newOrg();
		TestUser user = newUser(org, Role.OWNER);
		List<String> secrets = new ArrayList<>();
		secrets.add(PASSWORD);

		// Failed login, MFA enrolment, recovery codes.
		postJson("/api/v1/auth/login", Map.of("email", user.email(), "password", "wrong-password-secret"), null);
		secrets.add("wrong-password-secret");
		Authenticated enrolled = fullSession(user);
		secrets.addAll(enrolled.recoveryCodes());
		secrets.addAll(enrolled.recoveryCodes().stream().map((c) -> c.replace("-", "")).toList());
		secrets.add(java.util.Base64.getEncoder().encodeToString(secretOf(user)));
		secrets.add(totp.toBase32(secretOf(user)));
		String code = freshCode(user);
		secrets.add(code);
		postJson("/api/v1/auth/mfa/challenge", Map.of("code", code), passwordSession(user)).andExpect(status().isOk());

		// Password reset: token and new password.
		postJson("/api/v1/auth/password/forgot", Map.of("email", user.email()), null).andExpect(status().isAccepted());
		Matcher m = Pattern.compile("#token=([A-Za-z0-9_-]+)").matcher(mail.sent().reversed().stream()
			.filter((e) -> e.to().equals(user.email())).findFirst().orElseThrow().textBody());
		assertThat(m.find()).isTrue();
		String token = m.group(1);
		secrets.add(token);
		String newPassword = "log-leak-check-passphrase";
		secrets.add(newPassword);
		postJson("/api/v1/auth/password/reset", Map.of("token", token, "newPassword", newPassword), null).andExpect(status().isNoContent());

		String logs = output.getAll();
		String audit = jdbc.sql("select coalesce(string_agg(action || entity_type || metadata::text, ' '), '') from audit_event where organization_id = :o")
			.param("o", org.id()).query(String.class).single();
		for (String secret : secrets) {
			assertThat(logs).as("logs must not contain a secret").doesNotContain(secret);
			assertThat(audit).as("audit must not contain a secret").doesNotContain(secret);
		}
		assertThat(logs).doesNotContain("Using generated security password");
	}

}
