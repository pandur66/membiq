package pt.layerone.membiq.pass;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.ResultActions;
import pt.layerone.membiq.AbstractIntegrationTest;
import pt.layerone.membiq.identity.Role;
import tools.jackson.databind.JsonNode;

/** Pass domain and QR validation (spec §4.4, §5.4, §5.5; plan D9, D11-D13, D18; ADR 0011). */
class PassValidationIntegrationTests extends AbstractIntegrationTest {

	private static final ZoneId LISBON = ZoneId.of("Europe/Lisbon");

	@Autowired
	FakeWalletProvider wallets;

	@Autowired
	PassLifecycle lifecycle;

	private Org org;

	private MockHttpSession session;

	@BeforeEach
	void setUp() throws Exception {
		this.org = newOrg();
		this.session = fullSession(newUser(this.org, Role.ADMIN)).session();
		this.mail.clear();
	}

	@AfterEach
	void tearDown() {
		this.wallets.failWith(null); // the fake is shared by every test class
	}

	private record Member(String id, String number, String email) {
	}

	private Member newMember(String validUntil) throws Exception {
		Map<String, Object> body = new LinkedHashMap<>();
		String number = "N" + UUID.randomUUID().toString().substring(0, 8);
		String email = "m-" + UUID.randomUUID() + "@example.test";
		body.put("membershipNumber", number);
		body.put("firstName", "Ana");
		body.put("lastName", "Silva");
		body.put("email", email);
		if (validUntil != null) {
			body.put("validUntil", validUntil);
		}
		String id = body(postJson("/api/v1/admin/members", body, this.session).andExpect(status().isCreated())).get("id").asString();
		return new Member(id, number, email);
	}

	/** Invites, opens the link and returns the claim-session cookie. */
	private Cookie claim(Member m) throws Exception {
		postJson("/api/v1/admin/invitations", Map.of("memberIds", List.of(m.id())), this.session).andExpect(status().isAccepted());
		drainOutbox();
		String token = latestToken(m.email());
		assertThat(token).isNotNull();
		return postJson("/api/v1/public/claims/consume", Map.of("token", token), null).andExpect(status().isOk())
			.andReturn().getResponse().getCookie("MEMBIQ_CLAIM");
	}

	private ResultActions walletLink(Cookie cookie, String provider) throws Exception {
		var request = withClient(post("/api/v1/public/claims/wallet-link")).with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(this.json.writeValueAsString(Map.of("provider", provider)));
		return this.mvc.perform(cookie == null ? request : request.cookie(cookie));
	}

	/** Claims a card for Apple and returns the QR token held by the (fake) wallet. */
	private String issueToken(Member m, String provider) throws Exception {
		Cookie cookie = claim(m);
		walletLink(cookie, provider).andExpect(status().isOk());
		return tokenOf(m, provider);
	}

	private String tokenOf(Member m, String provider) {
		String serial = this.jdbc.sql("select serial_number from digital_pass where member_id = :m and provider = :p and status = 'ACTIVE'")
			.param("m", UUID.fromString(m.id())).param("p", provider).query(String.class).single();
		String qr = this.wallets.bySerial(serial).qrPayload();
		return qr.substring(qr.indexOf("#") + 1);
	}

	private ResultActions validate(String token) throws Exception {
		return postJson("/api/v1/public/validation", Map.of("token", token), null);
	}

	private JsonNode validateOk(String token) throws Exception {
		return body(validate(token).andExpect(status().isOk()));
	}

	private void transition(Member m, String action) throws Exception {
		postJson("/api/v1/admin/members/" + m.id() + "/" + action, Map.of("reason", "teste"), this.session).andExpect(status().isOk());
	}

	// ---- acceptance 1: valid member, suspended/terminated/expired → invalid at once

	@Test
	void validMemberValidatesWithMinimalDataAndNoCaching() throws Exception {
		Member m = newMember("2099-12-31");
		String token = issueToken(m, "APPLE");

		validate(token).andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", containsString("no-store")))
			.andExpect(header().string("X-Robots-Tag", containsString("noindex")))
			.andExpect(header().string("Referrer-Policy", "no-referrer"))
			.andExpect(jsonPath("$.valid").value(true))
			.andExpect(jsonPath("$.displayStatus").value("MEMBER_VALID"))
			.andExpect(jsonPath("$.memberDisplayName").value("Ana Silva"))
			.andExpect(jsonPath("$.membershipNumberDisplay").value("•••" + m.number().substring(m.number().length() - 3)))
			.andExpect(jsonPath("$.validUntil").value("2099-12-31"))
			.andExpect(jsonPath("$.checkedAt").exists())
			.andExpect(jsonPath("$.email").doesNotExist())
			.andExpect(jsonPath("$.memberId").doesNotExist());
		assertThat(count("select count(*) from validation_event where organization_id = ? and result = 'VALID'", this.org.id())).isEqualTo(1);
	}

	@Test
	void suspendedTerminatedAndExpiredMembersAreInvalidImmediatelyAndReveal_NothingPersonal() throws Exception {
		Member m = newMember(null);
		String token = issueToken(m, "GOOGLE");
		assertThat(validateOk(token).get("valid").asBoolean()).isTrue();

		for (String action : List.of("suspend", "terminate")) {
			transition(m, action);
			JsonNode r = validateOk(token);
			assertThat(r.get("valid").asBoolean()).isFalse();
			assertThat(r.get("displayStatus").asString()).isEqualTo("MEMBERSHIP_INACTIVE");
			assertThat(r.has("memberDisplayName") && !r.get("memberDisplayName").isNull()).as("no name for invalid cards").isFalse();
			assertThat(r.has("membershipNumberDisplay") && !r.get("membershipNumberDisplay").isNull()).isFalse();
			transition(m, "activate");
			assertThat(validateOk(token).get("valid").asBoolean()).as("reinstated").isTrue();
		}
		transition(m, "expire");
		assertThat(validateOk(token).get("displayStatus").asString()).isEqualTo("MEMBERSHIP_INACTIVE");
		transition(m, "activate");
		assertThat(validateOk(token).get("valid").asBoolean()).isTrue();
	}

	@Test
	void validUntilIsEvaluatedAtScanTimeInTheOrganisationTimezoneBeforeAnyJobRuns() throws Exception {
		// Position the clock at 23:59 Lisbon time on day D, member valid until D.
		Instant now = this.clock.instant();
		LocalDate day = now.atZone(LISBON).toLocalDate();
		Instant target = day.atTime(23, 59).atZone(LISBON).toInstant();
		if (!target.isAfter(now)) {
			day = day.plusDays(1);
			target = day.atTime(23, 59).atZone(LISBON).toInstant();
		}
		Member m = newMember(day.toString());
		String token = issueToken(m, "APPLE");
		this.clock.advance(Duration.between(this.clock.instant(), target));
		assertThat(validateOk(token).get("valid").asBoolean()).as("23:59 on the last day").isTrue();

		this.clock.advance(Duration.ofMinutes(2)); // 00:01 on D+1
		JsonNode r = validateOk(token);
		assertThat(r.get("valid").asBoolean()).as("00:01 the next day, status still ACTIVE in the database").isFalse();
		assertThat(r.get("displayStatus").asString()).isEqualTo("MEMBERSHIP_INACTIVE");
		assertThat(this.jdbc.sql("select status from member where id = :m").param("m", UUID.fromString(m.id())).query(String.class).single()).isEqualTo("ACTIVE");
	}

	@Test
	void notYetValidMembershipIsInvalid() throws Exception {
		Member m = newMember(null);
		String token = issueToken(m, "APPLE");
		String tomorrow = LocalDate.ofInstant(this.clock.instant(), LISBON).plusDays(2).toString();
		patchJson("/api/v1/admin/members/" + m.id(), Map.of("validFrom", tomorrow), this.session).andExpect(status().isOk());
		assertThat(validateOk(token).get("displayStatus").asString()).isEqualTo("MEMBERSHIP_INACTIVE");
	}

	// ---- acceptance 2: revoked or replaced token → invalid

	@Test
	void revokedPassIsInvalidAndReissueReplacesItWithANewPass() throws Exception {
		Member m = newMember(null);
		String oldToken = issueToken(m, "APPLE");
		assertThat(validateOk(oldToken).get("valid").asBoolean()).isTrue();

		var reissued = body(postJson("/api/v1/admin/members/" + m.id() + "/passes/reissue", Map.of(), this.session).andExpect(status().isOk()));
		assertThat(reissued.get("revoked").asInt()).isEqualTo(1);
		assertThat(reissued.get("invitation").asString()).isEqualTo("QUEUED");
		JsonNode old = validateOk(oldToken);
		assertThat(old.get("valid").asBoolean()).isFalse();
		assertThat(old.get("displayStatus").asString()).isEqualTo("CARD_REVOKED");
		assertThat(old.has("memberDisplayName") && !old.get("memberDisplayName").isNull()).isFalse();

		// The member opens the new link and gets a different pass and QR; the old one stays revoked.
		drainOutbox();
		String link = latestToken(m.email());
		Cookie cookie = postJson("/api/v1/public/claims/consume", Map.of("token", link), null).andExpect(status().isOk())
			.andReturn().getResponse().getCookie("MEMBIQ_CLAIM");
		walletLink(cookie, "APPLE").andExpect(status().isOk());
		String newToken = tokenOf(m, "APPLE");
		assertThat(newToken).isNotEqualTo(oldToken);
		assertThat(validateOk(newToken).get("valid").asBoolean()).isTrue();
		assertThat(validateOk(oldToken).get("displayStatus").asString()).isEqualTo("CARD_REVOKED");
		assertThat(count("select count(*) from digital_pass where member_id = ?", UUID.fromString(m.id()))).isEqualTo(2);
		assertThat(auditCount(this.org.id(), "PASSES_REISSUED")).isEqualTo(1);

		var passes = body(getJson("/api/v1/admin/members/" + m.id() + "/passes", this.session).andExpect(status().isOk()));
		assertThat(passes).hasSize(2);
		assertThat(List.of(passes.get(0).get("status").asString(), passes.get(1).get("status").asString())).containsExactlyInAnyOrder("ACTIVE", "REVOKED");
		assertThat(passes.get(0).get("integration").asString()).isEqualTo("FAKE");
	}

	@Test
	void revokeStopsTheQrAtOnceWithoutInviting() throws Exception {
		Member m = newMember(null);
		String token = issueToken(m, "GOOGLE");
		this.mail.clear();
		postJson("/api/v1/admin/members/" + m.id() + "/passes/revoke", Map.of(), this.session).andExpect(status().isOk())
			.andExpect(jsonPath("$.revoked").value(1));
		assertThat(validateOk(token).get("displayStatus").asString()).isEqualTo("CARD_REVOKED");
		drainOutbox();
		assertThat(this.mail.sent()).isEmpty();
		assertThat(this.wallets.bySerial(this.jdbc.sql("select serial_number from digital_pass where member_id = :m").param("m", UUID.fromString(m.id())).query(String.class).single()).state())
			.isEqualTo(WalletProvider.PassState.REVOKED);
	}

	@Test
	void aProviderErrorOnRevokeStillRevokesAndIsRecorded() throws Exception {
		Member m = newMember(null);
		String token = issueToken(m, "APPLE");
		this.wallets.failWith(new WalletProvider.WalletProviderException("PROVIDER_DOWN"));
		postJson("/api/v1/admin/members/" + m.id() + "/passes/revoke", Map.of(), this.session).andExpect(status().isOk());
		this.wallets.failWith(null);
		assertThat(validateOk(token).get("displayStatus").asString()).isEqualTo("CARD_REVOKED");
		var passes = body(getJson("/api/v1/admin/members/" + m.id() + "/passes", this.session));
		assertThat(passes.get(0).get("providerErrorCode").asString()).isEqualTo("PROVIDER_DOWN");
	}

	@Test
	void unknownTokensGetTheSameGenericAnswerAndLeaveNoEvent() throws Exception {
		long before = count("select count(*) from validation_event");
		JsonNode r = validateOk("not-a-real-token-" + UUID.randomUUID());
		assertThat(r.get("valid").asBoolean()).isFalse();
		assertThat(r.get("displayStatus").asString()).isEqualTo("CARD_INVALID");
		assertThat(count("select count(*) from validation_event")).isEqualTo(before);
	}

	@Test
	void malformedValidationRequestsEchoNothing() throws Exception {
		String secretish = "x".repeat(300) + "SECRET-MARK";
		String response = postJson("/api/v1/public/validation", Map.of("token", secretish), null).andExpect(status().isBadRequest())
			.andReturn().getResponse().getContentAsString();
		assertThat(response).doesNotContain("SECRET-MARK");
		postJson("/api/v1/public/validation", Map.of(), null).andExpect(status().isBadRequest());
	}

	@Test
	void validationIsRateLimitedPerClientBeforeAnyLookup() throws Exception {
		String ip = "203.0.113." + (1 + (int) (Math.random() * 250));
		int ok = 0;
		int limited = 0;
		for (int i = 0; i < 130; i++) {
			int s = this.mvc.perform(post("/api/v1/public/validation").with(csrf()).with((r) -> {
				r.setRemoteAddr(ip);
				return r;
			}).contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"abc" + i + "\"}")).andReturn().getResponse().getStatus();
			if (s == 200) {
				ok++;
			}
			else if (s == 429) {
				limited++;
			}
		}
		assertThat(ok).isEqualTo(120);
		assertThat(limited).isEqualTo(10);
	}

	@Test
	void thereAreNoEnumerationEndpoints() throws Exception {
		Member m = newMember(null);
		String token = issueToken(m, "APPLE");
		for (String path : List.of("/api/v1/public/validation", "/api/v1/public/validation/" + token, "/api/v1/public/validation/" + m.number(),
				"/api/v1/public/passes", "/api/v1/public/members/" + m.number())) {
			int s = this.mvc.perform(withClient(get(path))).andReturn().getResponse().getStatus();
			assertThat(s).as("GET " + path).isIn(401, 403, 404, 405);
		}
	}

	// ---- acceptance 3: the QR holds no personal data

	@Test
	void theQrPayloadIsAnOpaqueFragmentUrlWithoutPersonalDataOrIds() throws Exception {
		Member m = newMember(null);
		issueToken(m, "APPLE");
		String serial = this.jdbc.sql("select serial_number from digital_pass where member_id = :m").param("m", UUID.fromString(m.id())).query(String.class).single();
		String qr = this.wallets.bySerial(serial).qrPayload();
		String slug = this.jdbc.sql("select slug from organization where id = :o").param("o", this.org.id()).query(String.class).single();
		assertThat(qr).matches("^http://localhost:5173/v#[A-Za-z0-9_-]{43}$");
		for (String forbidden : List.of("Ana", "Silva", m.number(), m.email(), m.id(), this.org.id().toString(), slug, this.org.name(), serial)) {
			assertThat(qr).as("QR must not contain " + forbidden).doesNotContainIgnoringCase(forbidden);
		}
		String token = qr.substring(qr.indexOf('#') + 1);
		// Only a hash is stored.
		assertThat(count("select count(*) from validation_credential where organization_id = ? and token_hash = sha256(convert_to(?, 'UTF8'))", this.org.id(), token)).isEqualTo(1);
		assertThat(this.jdbc.sql("select count(*) from validation_credential where organization_id = :o and encode(token_hash, 'escape') like :t")
			.param("o", this.org.id()).param("t", "%" + token + "%").query(Long.class).single()).isZero();
	}

	// ---- claim page: wallet links (plan D9)

	@Test
	void walletLinkIsIdempotentSoAFailedDownloadCanBeRepeatedAndBothWalletsWorkInOneVisit() throws Exception {
		Member m = newMember(null);
		Cookie cookie = claim(m);

		String first = walletLink(cookie, "APPLE").andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", containsString("no-store")))
			.andExpect(jsonPath("$.provider").value("APPLE")).andExpect(jsonPath("$.fake").value(true))
			.andExpect(jsonPath("$.integration").value("FAKE"))
			.andReturn().getResponse().getContentAsString();
		String token = tokenOf(m, "APPLE");
		assertThat(first).as("the raw token never leaves in the response").doesNotContain(token);
		String again = walletLink(cookie, "APPLE").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		assertThat(again).isEqualTo(first);
		walletLink(cookie, "GOOGLE").andExpect(status().isOk()).andExpect(jsonPath("$.provider").value("GOOGLE"));

		assertThat(count("select count(*) from digital_pass where member_id = ? and status = 'ACTIVE'", UUID.fromString(m.id()))).isEqualTo(2);
		assertThat(count("select count(*) from validation_credential where organization_id = ?", this.org.id())).isEqualTo(2);
		assertThat(validateOk(token).get("valid").asBoolean()).as("a repeated download does not change the QR").isTrue();
		assertThat(auditCount(this.org.id(), "PASS_ISSUED")).isEqualTo(2);
	}

	@Test
	void aProviderFailureIsReportedLeavesNoUsableCredentialAndCanBeRetried() throws Exception {
		Member m = newMember(null);
		Cookie cookie = claim(m);
		this.wallets.failWith(new WalletProvider.WalletProviderException("PROVIDER_DOWN"));
		walletLink(cookie, "APPLE").andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("WALLET_UNAVAILABLE"));
		this.wallets.failWith(null);
		assertThat(count("select count(*) from digital_pass where member_id = ? and status = 'ERROR' and provider_error_code = 'PROVIDER_DOWN'", UUID.fromString(m.id()))).isEqualTo(1);
		assertThat(count("select count(*) from validation_credential where organization_id = ? and status = 'ACTIVE'", this.org.id())).isZero();
		walletLink(cookie, "APPLE").andExpect(status().isOk());
		assertThat(count("select count(*) from digital_pass where member_id = ? and status = 'ACTIVE'", UUID.fromString(m.id()))).isEqualTo(1);
	}

	@Test
	void walletLinkNeedsALiveClaimSessionOfAnActiveMember() throws Exception {
		Member m = newMember(null);
		walletLink(null, "APPLE").andExpect(status().isUnauthorized());
		walletLink(new Cookie("MEMBIQ_CLAIM", "forged"), "APPLE").andExpect(status().isUnauthorized());
		Cookie cookie = claim(m);
		walletLink(cookie, "SAMSUNG").andExpect(status().isBadRequest());
		transition(m, "suspend");
		walletLink(cookie, "APPLE").andExpect(status().isUnauthorized());
		transition(m, "activate");
		walletLink(cookie, "APPLE").andExpect(status().isOk());
		this.clock.advance(Duration.ofMinutes(31));
		walletLink(cookie, "GOOGLE").andExpect(status().isUnauthorized());
		assertThat(count("select count(*) from digital_pass where member_id = ? and provider = 'GOOGLE'", UUID.fromString(m.id()))).isZero();
	}

	// ---- D13: scheduled expiry and wallet sync

	@Test
	void theLifecycleJobExpiresOverdueMembersAndMirrorsTheStateInTheWallet() throws Exception {
		Instant now = this.clock.instant();
		LocalDate day = now.atZone(LISBON).toLocalDate().plusDays(1);
		Member m = newMember(day.toString());
		Member other = newMember(day.plusDays(30).toString());
		String token = issueToken(m, "APPLE");
		this.clock.advance(Duration.ofDays(2));

		PassLifecycle.Run run = this.lifecycle.runOnce();
		assertThat(run.membersExpired()).isGreaterThanOrEqualTo(1);
		assertThat(run.passesSynced()).isGreaterThanOrEqualTo(1);
		assertThat(this.jdbc.sql("select status from member where id = :m").param("m", UUID.fromString(m.id())).query(String.class).single()).isEqualTo("EXPIRED");
		assertThat(this.jdbc.sql("select status from member where id = :m").param("m", UUID.fromString(other.id())).query(String.class).single()).isEqualTo("ACTIVE");
		assertThat(count("select count(*) from membership_event where organization_id = ? and member_id = ? and new_status = 'EXPIRED' and performed_by is null", this.org.id(), UUID.fromString(m.id()))).isEqualTo(1);
		assertThat(auditCount(this.org.id(), "MEMBER_EXPIRED_BY_SYSTEM")).isEqualTo(1);
		assertThat(this.jdbc.sql("select status from digital_pass where member_id = :m").param("m", UUID.fromString(m.id())).query(String.class).single()).isEqualTo("EXPIRED");
		assertThat(validateOk(token).get("valid").asBoolean()).isFalse();

		// Idempotent: nothing left to do for this organisation.
		this.lifecycle.runOnce();
		assertThat(auditCount(this.org.id(), "MEMBER_EXPIRED_BY_SYSTEM")).isEqualTo(1);

		// Reinstated with a new end date: the pass returns to ACTIVE and the same QR validates again.
		patchJson("/api/v1/admin/members/" + m.id(), Map.of("validUntil", day.plusYears(1).toString()), this.session).andExpect(status().isOk());
		transition(m, "activate");
		assertThat(validateOk(token).get("valid").asBoolean()).isTrue();
		this.lifecycle.runOnce();
		assertThat(this.jdbc.sql("select status from digital_pass where member_id = :m").param("m", UUID.fromString(m.id())).query(String.class).single()).isEqualTo("ACTIVE");
	}

	// ---- admin: history, tenancy, authentication

	@Test
	void validationHistoryListsResultsWithoutAnyClientData() throws Exception {
		Member m = newMember(null);
		String token = issueToken(m, "APPLE");
		validateOk(token);
		transition(m, "suspend");
		validateOk(token);
		var page = body(getJson("/api/v1/admin/members/" + m.id() + "/validations", this.session).andExpect(status().isOk()));
		assertThat(page.get("totalItems").asInt()).isEqualTo(2);
		assertThat(page.get("items").get(0).get("result").asString()).isEqualTo("MEMBERSHIP_INACTIVE");
		assertThat(page.get("items").get(1).get("result").asString()).isEqualTo("VALID");
		assertThat(page.toString()).doesNotContain(token).doesNotContain("remoteAddr").doesNotContain("ip");
		assertThat(this.jdbc.sql("select string_agg(column_name, ',') from information_schema.columns where table_name = 'validation_event'").query(String.class).single())
			.doesNotContain("ip").doesNotContain("address").doesNotContain("agent").doesNotContain("token");
	}

	@Test
	void adminPassEndpointsAreTenantScopedAndNeedASession() throws Exception {
		Member mine = newMember(null);
		issueToken(mine, "APPLE");
		Org otherOrg = newOrg();
		MockHttpSession other = fullSession(newUser(otherOrg, Role.ADMIN)).session();

		// Another tenant's member id answers 404 on every new admin endpoint, and changes nothing.
		getJson("/api/v1/admin/members/" + mine.id() + "/passes", other).andExpect(status().isNotFound());
		getJson("/api/v1/admin/members/" + mine.id() + "/validations", other).andExpect(status().isNotFound());
		postJson("/api/v1/admin/members/" + mine.id() + "/passes/revoke", Map.of(), other).andExpect(status().isNotFound());
		postJson("/api/v1/admin/members/" + mine.id() + "/passes/reissue", Map.of(), other).andExpect(status().isNotFound());
		assertThat(count("select count(*) from digital_pass where member_id = ? and status = 'ACTIVE'", UUID.fromString(mine.id()))).isEqualTo(1);
		assertThat(count("select count(*) from outbox_job where organization_id = ?", otherOrg.id())).isZero();
		// The other tenant's own (empty) view is fine and shows none of my passes.
		Member theirs = member(other);
		assertThat(body(getJson("/api/v1/admin/members/" + theirs.id() + "/passes", other).andExpect(status().isOk()))).isEmpty();

		// No session, and a claim cookie is not an admin session.
		getJson("/api/v1/admin/members/" + mine.id() + "/passes", null).andExpect(status().isUnauthorized());
		getJson("/api/v1/admin/members/" + mine.id() + "/validations", null).andExpect(status().isUnauthorized());
		postJson("/api/v1/admin/members/" + mine.id() + "/passes/revoke", Map.of(), null).andExpect(status().isUnauthorized());
		postJson("/api/v1/admin/members/" + mine.id() + "/passes/reissue", Map.of(), null).andExpect(status().isUnauthorized());
		// A password-only session is not enough either (MFA).
		MockHttpSession passwordOnly = passwordSession(newUser(this.org, Role.ADMIN));
		getJson("/api/v1/admin/members/" + mine.id() + "/passes", passwordOnly).andExpect(status().isUnauthorized());
	}

	private Member member(MockHttpSession as) throws Exception {
		String number = "T" + UUID.randomUUID().toString().substring(0, 8);
		String id = body(postJson("/api/v1/admin/members", Map.of("membershipNumber", number, "firstName", "Rui", "lastName", "Costa"), as).andExpect(status().isCreated())).get("id").asString();
		return new Member(id, number, null);
	}

	@Test
	void anotherTenantsTokenValidatesOnlyAgainstItsOwnMemberRecord() throws Exception {
		// Validation resolves the organisation from the credential itself; a token is never interpreted in the context
		// of the caller. Two organisations with the same membership number do not interfere.
		Member a = newMember(null);
		String tokenA = issueToken(a, "APPLE");
		Org otherOrg = newOrg();
		MockHttpSession other = fullSession(newUser(otherOrg, Role.ADMIN)).session();
		postJson("/api/v1/admin/members", Map.of("membershipNumber", a.number(), "firstName", "Outra", "lastName", "Pessoa"), other).andExpect(status().isCreated());
		JsonNode r = validateOk(tokenA);
		assertThat(r.get("memberDisplayName").asString()).isEqualTo("Ana Silva");
	}

	@Test
	void organisationSuspensionInvalidatesCards() throws Exception {
		Member m = newMember(null);
		String token = issueToken(m, "APPLE");
		this.jdbc.sql("update organization set status = 'SUSPENDED' where id = :o").param("o", this.org.id()).update();
		assertThat(validateOk(token).get("displayStatus").asString()).isEqualTo("MEMBERSHIP_INACTIVE");
	}


	@Test
	void revokeAndReissueEndTheLiveClaimSessionSoAForwardedLinkCannotMintANewCard() throws Exception {
		Member m = newMember(null);
		Cookie cookie = claim(m);
		walletLink(cookie, "APPLE").andExpect(status().isOk());
		postJson("/api/v1/admin/members/" + m.id() + "/passes/revoke", Map.of(), this.session).andExpect(status().isOk());
		// The session that was open when the card was revoked grants nothing any more.
		walletLink(cookie, "APPLE").andExpect(status().isUnauthorized());
		walletLink(cookie, "GOOGLE").andExpect(status().isUnauthorized());
		this.mvc.perform(withClient(get("/api/v1/public/claims/session")).cookie(cookie)).andExpect(status().isUnauthorized());
		assertThat(count("select count(*) from digital_pass where member_id = ?", UUID.fromString(m.id()))).isEqualTo(1);
		assertThat(count("select count(*) from digital_pass where member_id = ? and status = 'REVOKED'", UUID.fromString(m.id()))).isEqualTo(1);

		// Same for reissue: the old session ends, the new invitation starts a fresh one.
		Cookie second = claim(m);
		walletLink(second, "APPLE").andExpect(status().isOk());
		postJson("/api/v1/admin/members/" + m.id() + "/passes/reissue", Map.of(), this.session).andExpect(status().isOk());
		walletLink(second, "APPLE").andExpect(status().isUnauthorized());
		drainOutbox();
		Cookie third = postJson("/api/v1/public/claims/consume", Map.of("token", latestToken(m.email())), null).andExpect(status().isOk())
			.andReturn().getResponse().getCookie("MEMBIQ_CLAIM");
		walletLink(third, "APPLE").andExpect(status().isOk());
		assertThat(count("select count(*) from digital_pass where member_id = ? and status = 'ACTIVE'", UUID.fromString(m.id()))).isEqualTo(1);
	}

	@Test
	void walletLinkIsRateLimitedPerSessionAndPerClientAndRefusesEveryBadSessionIdentically() throws Exception {
		// Forged, missing and expired sessions all get the same answer (nothing says which one it was).
		Member m = newMember(null);
		Cookie expired = claim(m);
		this.clock.advance(Duration.ofMinutes(31));
		JsonNode forged = body(walletLink(new Cookie("MEMBIQ_CLAIM", "forged"), "APPLE").andExpect(status().isUnauthorized()));
		JsonNode missing = body(walletLink(null, "APPLE").andExpect(status().isUnauthorized()));
		JsonNode old = body(walletLink(expired, "APPLE").andExpect(status().isUnauthorized()));
		for (String field : List.of("code", "title", "detail", "status")) {
			assertThat(missing.get(field)).isEqualTo(forged.get(field));
			assertThat(old.get(field)).isEqualTo(forged.get(field));
		}

		// Per session: 20 attempts, then 429.
		Cookie live = claim(m);
		int ok = 0;
		int limited = 0;
		for (int i = 0; i < 25; i++) {
			int s = walletLink(live, "APPLE").andReturn().getResponse().getStatus();
			if (s == 200) {
				ok++;
			}
			else if (s == 429) {
				limited++;
			}
		}
		assertThat(ok).isEqualTo(20);
		assertThat(limited).isEqualTo(5);

		// Per client address: different forged sessions from one address are cut off after 60 attempts, before any lookup.
		String ip = "198.51.100." + (1 + (int) (Math.random() * 250));
		int unauthorized = 0;
		int tooMany = 0;
		for (int i = 0; i < 65; i++) {
			int s = this.mvc.perform(post("/api/v1/public/claims/wallet-link").with(csrf()).with((r) -> {
				r.setRemoteAddr(ip);
				return r;
			}).cookie(new Cookie("MEMBIQ_CLAIM", "forged-" + i)).contentType(MediaType.APPLICATION_JSON).content("{\"provider\":\"APPLE\"}"))
				.andReturn().getResponse().getStatus();
			if (s == 401) {
				unauthorized++;
			}
			else if (s == 429) {
				tooMany++;
			}
		}
		assertThat(unauthorized).isEqualTo(60);
		assertThat(tooMany).isEqualTo(5);
	}

}
