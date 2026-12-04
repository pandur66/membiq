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
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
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


	/**
	 * M2: invitation tokens, claim-session cookies, link fragments and CSV member data must not appear in logs, audit
	 * metadata, the outbox, the delivery history or any error body (spec §5.6, §12.2; acceptance criterion 4).
	 */
	@Test
	void invitationAndImportFlowsLeaveNoTokensOrMemberDataInLogsAuditOutboxOrErrors(CapturedOutput output) throws Exception {
		Org org = newOrg();
		String slug = jdbc.sql("select slug from organization where id = :o").param("o", org.id()).query(String.class).single();
		var session = fullSession(newUser(org, Role.ADMIN)).session();
		List<String> secrets = new ArrayList<>();
		List<String> responses = new ArrayList<>();

		// CSV import: member data must stay out of logs.
		String email = "csv-leak-" + java.util.UUID.randomUUID() + "@example.test";
		String csv = "membership_number,first_name,last_name,email\r\nLK1,Zacarias,Vazamento," + email + "\r\nLK2,,Sem Nome,x@example.test\r\n";
		var preview = body(previewImport(session, utf8(csv), "CREATE_ONLY", "AUTO").andExpect(status().isOk()));
		postJson("/api/v1/admin/imports/commit", Map.of("importId", preview.get("id").asString(), "confirm", true, "skipRejectedRows", true, "confirmDefaultStatusActive", true), session)
			.andExpect(status().isOk());
		previewImport(session, utf8("\u00ff\u00fe not utf8 Vazamento"), "CREATE_ONLY", "AUTO");
		List<String> personal = List.of(email, "Zacarias", "Vazamento");

		// Invitation: a failed attempt first (error path), then the real one.
		String memberId = jdbc.sql("select id from member where organization_id = :o and membership_number = 'LK1'").param("o", org.id()).query(java.util.UUID.class).single().toString();
		mail.failWith(new pt.layerone.membiq.mail.EmailSendException("PROVIDER_TIMEOUT", false));
		try {
			postJson("/api/v1/admin/members/" + memberId + "/invite", Map.of(), session).andExpect(status().isAccepted());
			outboxWorker.runOnce();
		}
		finally {
			mail.failWith(null); // the fake sender is shared by every test class
		}
		clock.advance(java.time.Duration.ofMinutes(2));
		drainOutbox();
		String token = latestToken(email);
		assertThat(token).isNotNull();
		secrets.add(token);
		secrets.add("/claim/" + slug + "#token=" + token);

		var consumed = postJson("/api/v1/public/claims/consume", Map.of("token", token), null).andExpect(status().isOk()).andReturn();
		String claimCookie = consumed.getResponse().getCookie("MEMBIQ_CLAIM").getValue();
		secrets.add(claimCookie);
		responses.add(consumed.getResponse().getContentAsString().replace(claimCookie, ""));
		// Re-use, a bad token, and the new-link request: error bodies must not echo anything.
		String bad = "bad-token-" + java.util.UUID.randomUUID();
		secrets.add(bad);
		responses.add(postJson("/api/v1/public/claims/consume", Map.of("token", token), null).andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString());
		responses.add(postJson("/api/v1/public/claims/consume", Map.of("token", bad), null).andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString());
		postJson("/api/v1/public/claims/request-link", Map.of("organizationSlug", slug, "membershipNumber", "LK1", "email", email), null).andExpect(status().isAccepted());
		drainOutbox();
		String newToken = latestToken(email);
		secrets.add(newToken);

		String logs = output.getAll();
		String audit = jdbc.sql("select coalesce(string_agg(action || entity_type || metadata::text, ' '), '') from audit_event where organization_id = :o").param("o", org.id()).query(String.class).single();
		String outbox = jdbc.sql("select coalesce(string_agg(payload::text || coalesce(last_error_code, '') || deduplication_key, ' '), '') from outbox_job where organization_id = :o").param("o", org.id()).query(String.class).single();
		String deliveries = jdbc.sql("select coalesce(string_agg(row_to_json(d)::text, ' '), '') from email_delivery d where organization_id = :o").param("o", org.id()).query(String.class).single();
		String jobs = jdbc.sql("select coalesce(string_agg(row_to_json(j)::text, ' '), '') from import_job j where organization_id = :o").param("o", org.id()).query(String.class).single();
		String historyApi = getJson("/api/v1/admin/outbox", session).andReturn().getResponse().getContentAsString()
				+ getJson("/api/v1/admin/invitations", session).andReturn().getResponse().getContentAsString();
		for (String secret : secrets) {
			assertThat(logs).as("logs must not contain a token").doesNotContain(secret);
			assertThat(audit).as("audit must not contain a token").doesNotContain(secret);
			assertThat(outbox).as("outbox must not contain a token").doesNotContain(secret);
			assertThat(deliveries).as("delivery history must not contain a token").doesNotContain(secret);
			assertThat(historyApi).as("admin history must not contain a token").doesNotContain(secret);
			responses.forEach((r) -> assertThat(r).as("responses must not contain a token").doesNotContain(secret));
		}
		for (String value : personal) {
			assertThat(logs).as("logs must not contain member data from the CSV").doesNotContain(value);
			assertThat(audit).as("audit must not contain member data").doesNotContain(value);
			assertThat(outbox).as("outbox must not contain member data").doesNotContain(value);
			assertThat(deliveries).doesNotContain(value);
			assertThat(jobs).as("import job summary must not contain member data").doesNotContain(value);
		}
		// The recipient address is not part of the delivery history or the outbox at all.
		assertThat(deliveries + outbox).doesNotContain("@");
	}


	@org.springframework.beans.factory.annotation.Autowired
	pt.layerone.membiq.pass.FakeWalletProvider wallets;

	/**
	 * M3: the raw validation token (QR payload) must not appear in logs, audit metadata, the outbox, the delivery history,
	 * the pass and validation tables, the admin APIs or any error body (acceptance criterion 4).
	 */
	@Test
	void passAndValidationFlowsLeaveNoRawCredentialsAnywhere(CapturedOutput output) throws Exception {
		Org org = newOrg();
		var session = fullSession(newUser(org, Role.ADMIN)).session();
		String email = "qr-leak-" + java.util.UUID.randomUUID() + "@example.test";
		String memberId = body(postJson("/api/v1/admin/members", Map.of("membershipNumber", "QR-LEAK-1", "firstName", "Zeferino", "lastName", "Credencial", "email", email), session)
			.andExpect(status().isCreated())).get("id").asString();
		postJson("/api/v1/admin/invitations", Map.of("memberIds", List.of(memberId)), session).andExpect(status().isAccepted());
		drainOutbox();
		String invitation = latestToken(email);
		var consumed = postJson("/api/v1/public/claims/consume", Map.of("token", invitation), null).andExpect(status().isOk()).andReturn();
		jakarta.servlet.http.Cookie cookie = consumed.getResponse().getCookie("MEMBIQ_CLAIM");
		List<String> responses = new ArrayList<>();
		for (String provider : List.of("APPLE", "GOOGLE", "APPLE")) {
			responses.add(mvc.perform(withClient(MockMvcRequestBuilders.post("/api/v1/public/claims/wallet-link"))
				.with(SecurityMockMvcRequestPostProcessors.csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"provider\":\"" + provider + "\"}").cookie(cookie))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
		}
		List<String> secrets = new ArrayList<>();
		for (String serial : jdbc.sql("select serial_number from digital_pass where organization_id = :o").param("o", org.id()).query(String.class).list()) {
			String qr = wallets.bySerial(serial).qrPayload();
			secrets.add(qr);
			secrets.add(qr.substring(qr.indexOf('#') + 1));
		}
		assertThat(secrets).hasSize(4);
		String token = secrets.get(1);
		// Validate: valid, unknown, malformed, then revoke and reissue.
		responses.add(postJson("/api/v1/public/validation", Map.of("token", token), null).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
		String unknown = "unknown-" + java.util.UUID.randomUUID();
		secrets.add(unknown);
		responses.add(postJson("/api/v1/public/validation", Map.of("token", unknown), null).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
		responses.add(postJson("/api/v1/public/validation", Map.of("token", "x".repeat(300) + unknown), null).andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString());
		postJson("/api/v1/admin/members/" + memberId + "/suspend", Map.of(), session).andExpect(status().isOk());
		responses.add(postJson("/api/v1/public/validation", Map.of("token", token), null).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
		postJson("/api/v1/admin/members/" + memberId + "/activate", Map.of(), session).andExpect(status().isOk());
		postJson("/api/v1/admin/members/" + memberId + "/passes/reissue", Map.of(), session).andExpect(status().isOk());
		responses.add(postJson("/api/v1/public/validation", Map.of("token", token), null).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
		drainOutbox();
		String newLink = latestToken(email);
		secrets.add(newLink);

		String logs = output.getAll();
		String audit = jdbc.sql("select coalesce(string_agg(action || entity_type || metadata::text, ' '), '') from audit_event where organization_id = :o").param("o", org.id()).query(String.class).single();
		String outbox = jdbc.sql("select coalesce(string_agg(payload::text || coalesce(last_error_code, '') || deduplication_key, ' '), '') from outbox_job where organization_id = :o").param("o", org.id()).query(String.class).single();
		String deliveries = jdbc.sql("select coalesce(string_agg(row_to_json(d)::text, ' '), '') from email_delivery d where organization_id = :o").param("o", org.id()).query(String.class).single();
		String passes = jdbc.sql("select coalesce(string_agg(row_to_json(p)::text, ' '), '') from digital_pass p where organization_id = :o").param("o", org.id()).query(String.class).single();
		String events = jdbc.sql("select coalesce(string_agg(row_to_json(e)::text, ' '), '') from validation_event e where organization_id = :o").param("o", org.id()).query(String.class).single();
		String credentials = jdbc.sql("select coalesce(string_agg(c.status || c.created_at::text, ' '), '') from validation_credential c where organization_id = :o").param("o", org.id()).query(String.class).single();
		String adminApi = getJson("/api/v1/admin/members/" + memberId + "/passes", session).andReturn().getResponse().getContentAsString()
				+ getJson("/api/v1/admin/members/" + memberId + "/validations", session).andReturn().getResponse().getContentAsString()
				+ getJson("/api/v1/admin/audit", session).andReturn().getResponse().getContentAsString();
		for (String secret : secrets) {
			assertThat(logs).as("logs must not contain a credential").doesNotContain(secret);
			assertThat(audit).doesNotContain(secret);
			assertThat(outbox).doesNotContain(secret);
			assertThat(deliveries).doesNotContain(secret);
			assertThat(passes).doesNotContain(secret);
			assertThat(events).doesNotContain(secret);
			assertThat(credentials).doesNotContain(secret);
			assertThat(adminApi).doesNotContain(secret);
			responses.forEach((r) -> assertThat(r).as("responses must not contain a credential").doesNotContain(secret));
		}
		// Invalid answers carry no personal data; the valid one carries only the minimal set.
		for (int i = 4; i < responses.size(); i++) {
			if (!responses.get(i).contains("\"valid\":true")) {
				assertThat(responses.get(i)).doesNotContain("Zeferino").doesNotContain("Credencial").doesNotContain("QR-LEAK");
			}
		}
		assertThat(logs).doesNotContain("Zeferino").doesNotContain(email);
	}

}
