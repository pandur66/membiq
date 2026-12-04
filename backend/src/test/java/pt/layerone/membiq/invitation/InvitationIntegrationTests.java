package pt.layerone.membiq.invitation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import pt.layerone.membiq.AbstractIntegrationTest;
import pt.layerone.membiq.identity.Role;
import tools.jackson.databind.JsonNode;

/** Invitation lifecycle (spec §4.3; plan D9, D10; ADR 0010): single use, expiry, revocation, tenant isolation. */
class InvitationIntegrationTests extends AbstractIntegrationTest {

	private Org org;

	private String slug;

	private MockHttpSession session;

	@BeforeEach
	void setUp() throws Exception {
		this.org = newOrg();
		this.slug = this.jdbc.sql("select slug from organization where id = :o").param("o", this.org.id()).query(String.class).single();
		this.session = fullSession(newUser(this.org, Role.ADMIN)).session();
		this.mail.clear();
	}

	private record Member(String id, String number, String email) {
	}

	private Member member(MockHttpSession as, String number, String email) throws Exception {
		Map<String, Object> body = new java.util.LinkedHashMap<>();
		body.put("membershipNumber", number);
		body.put("firstName", "Ana");
		body.put("lastName", "Silva");
		if (email != null) {
			body.put("email", email);
		}
		return new Member(body(postJson("/api/v1/admin/members", body, as).andExpect(status().isCreated())).get("id").asString(),
				number, email);
	}

	private Member newMember() throws Exception {
		return member(this.session, "N" + UUID.randomUUID().toString().substring(0, 8), "m-" + UUID.randomUUID() + "@example.test");
	}

	private JsonNode invite(MockHttpSession as, String... ids) throws Exception {
		return body(postJson("/api/v1/admin/invitations", Map.of("memberIds", List.of(ids)), as).andExpect(status().isAccepted()));
	}

	/** Invites, runs the worker and returns the raw token from the email. */
	private String sendInvitation(Member m) throws Exception {
		assertThat(invite(this.session, m.id()).get("queued").asInt()).isEqualTo(1);
		drainOutbox();
		String token = latestToken(m.email());
		assertThat(token).isNotNull();
		return token;
	}

	private ResultActions consume(String token) throws Exception {
		return postJson("/api/v1/public/claims/consume", Map.of("token", token), null);
	}

	private String stateOf(Member m) throws Exception {
		JsonNode page = body(getJson("/api/v1/admin/invitations?q=" + m.number(), this.session).andExpect(status().isOk()));
		return page.get("items").get(0).get("state").asString();
	}

	@Test
	void invitationEmailIsSentByTheWorkerWithAFragmentLinkAndOnlyTheHashIsStored() throws Exception {
		Member m = newMember();
		invite(this.session, m.id());
		assertThat(stateOf(m)).isEqualTo("QUEUED");
		assertThat(this.mail.sent()).as("sending is asynchronous").isEmpty();
		assertThat(count("select count(*) from invitation where organization_id = ?", this.org.id())).isZero();

		drainOutbox();
		var sent = this.mail.sent().stream().filter((e) -> e.to().equals(m.email())).toList();
		assertThat(sent).hasSize(1);
		assertThat(sent.get(0).subject()).contains("cartão de associado");
		assertThat(sent.get(0).textBody()).contains("/claim/" + this.slug + "#token=").contains("72 horas");
		String token = latestToken(m.email());
		assertThat(token).hasSizeGreaterThanOrEqualTo(43); // 256 bits, base64url
		assertThat(stateOf(m)).isEqualTo("PENDING");
		// Only the SHA-256 of the token is stored.
		assertThat(count("select count(*) from invitation where organization_id = ? and status = 'PENDING' and token_hash = sha256(convert_to(?, 'UTF8'))", this.org.id(), token)).isEqualTo(1);
	}

	@Test
	void theLinkIsSingleUseAndStartsAShortClaimSession() throws Exception {
		Member m = newMember();
		String token = sendInvitation(m);

		MvcResult result = consume(token).andExpect(status().isOk())
			.andExpect(jsonPath("$.organizationName").value(this.org.name()))
			.andExpect(jsonPath("$.memberDisplayName").value("Ana Silva"))
			.andExpect(jsonPath("$.membershipNumberMasked").value("•••" + m.number().substring(m.number().length() - 3)))
			.andExpect(jsonPath("$.email").doesNotExist())
			.andReturn();
		Cookie cookie = result.getResponse().getCookie("MEMBIQ_CLAIM");
		String setCookie = result.getResponse().getHeader("Set-Cookie");
		assertThat(setCookie).contains("HttpOnly", "Secure", "SameSite=Strict", "Path=/api/v1/public/claims");
		assertThat(cookie).isNotNull();

		consume(token).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVITATION_INVALID"));
		assertThat(stateOf(m)).isEqualTo("CONSUMED");
		assertThat(count("select count(*) from claim_session where organization_id = ?", this.org.id())).isEqualTo(1);
		assertThat(auditCount(this.org.id(), "INVITATION_CONSUMED")).isEqualTo(1);

		this.mvc.perform(withClient(get("/api/v1/public/claims/session")).cookie(cookie)).andExpect(status().isOk())
			.andExpect(jsonPath("$.memberDisplayName").value("Ana Silva"));
		this.mvc.perform(withClient(get("/api/v1/public/claims/session"))).andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("CLAIM_SESSION_INVALID"));
		this.mvc.perform(withClient(get("/api/v1/public/claims/session")).cookie(new Cookie("MEMBIQ_CLAIM", "forged")))
			.andExpect(status().isUnauthorized());
		// The claim cookie grants nothing else.
		this.mvc.perform(withClient(get("/api/v1/admin/members")).cookie(cookie)).andExpect(status().isUnauthorized());

		this.clock.advance(Duration.ofMinutes(31));
		this.mvc.perform(withClient(get("/api/v1/public/claims/session")).cookie(cookie)).andExpect(status().isUnauthorized());
	}

	@Test
	void theLinkExpiresAfter72Hours() throws Exception {
		Member early = newMember();
		String earlyToken = sendInvitation(early);
		Member late = newMember();
		String lateToken = sendInvitation(late);
		this.clock.advance(Duration.ofHours(71));
		consume(earlyToken).andExpect(status().isOk());
		this.clock.advance(Duration.ofHours(2));
		consume(lateToken).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVITATION_INVALID"));
		assertThat(stateOf(late)).isEqualTo("EXPIRED");
	}

	@Test
	void resendingRevokesTheEarlierLinkSoOnlyOneIsEverUsable() throws Exception {
		Member m = newMember();
		String first = sendInvitation(m);
		String second = sendInvitation(m);
		assertThat(second).isNotEqualTo(first);
		consume(first).andExpect(status().isBadRequest());
		assertThat(count("select count(*) from invitation where organization_id = ? and member_id = ? and status = 'PENDING'", this.org.id(), UUID.fromString(m.id()))).isEqualTo(1);
		consume(second).andExpect(status().isOk());
	}

	@Test
	void changingTheEmailRevokesPendingLinksAndSuspensionBlocksThem() throws Exception {
		Member changed = newMember();
		String oldLink = sendInvitation(changed);
		patchJson("/api/v1/admin/members/" + changed.id(), Map.of("email", "novo-" + UUID.randomUUID() + "@example.test"), this.session).andExpect(status().isOk());
		consume(oldLink).andExpect(status().isBadRequest());
		assertThat(stateOf(changed)).isEqualTo("REVOKED");

		Member suspended = newMember();
		String link = sendInvitation(suspended);
		postJson("/api/v1/admin/members/" + suspended.id() + "/suspend", Map.of(), this.session).andExpect(status().isOk());
		consume(link).andExpect(status().isBadRequest());
		assertThat(count("select count(*) from invitation where organization_id = ? and member_id = ? and status = 'PENDING'", this.org.id(), UUID.fromString(suspended.id())))
			.as("a refused attempt must not burn the link").isEqualTo(1);
		postJson("/api/v1/admin/members/" + suspended.id() + "/activate", Map.of(), this.session).andExpect(status().isOk());
		consume(link).andExpect(status().isOk());
	}

	@Test
	void ineligibleMembersAreSkippedWithAReasonAndRepeatsAreIdempotent() throws Exception {
		Member ok = newMember();
		Member suspended = newMember();
		postJson("/api/v1/admin/members/" + suspended.id() + "/suspend", Map.of(), this.session).andExpect(status().isOk());
		Member noEmail = member(this.session, "NE" + UUID.randomUUID().toString().substring(0, 6), null);
		Org other = newOrg();
		Member foreign = member(fullSession(newUser(other, Role.ADMIN)).session(), "F1", "f@example.test");

		JsonNode result = invite(this.session, ok.id(), suspended.id(), noEmail.id(), foreign.id(), UUID.randomUUID().toString(), ok.id());
		assertThat(result.get("queued").asInt()).isEqualTo(1);
		Map<String, String> reasons = new java.util.HashMap<>();
		result.get("skipped").forEach((s) -> reasons.put(s.get("memberId").asString(), s.get("reason").asString()));
		assertThat(reasons).containsEntry(suspended.id(), "NOT_ACTIVE").containsEntry(noEmail.id(), "NO_EMAIL")
			.containsEntry(foreign.id(), "NOT_FOUND").hasSize(4);
		// Already queued.
		assertThat(invite(this.session, ok.id()).get("skipped").get(0).get("reason").asString()).isEqualTo("ALREADY_QUEUED");
		assertThat(count("select count(*) from outbox_job where organization_id = ?", this.org.id())).isEqualTo(1);
		drainOutbox();
		assertThat(this.mail.sent().stream().filter((e) -> e.to().equals(ok.email()))).hasSize(1);
		assertThat(count("select count(*) from outbox_job where organization_id = ?", other.id())).isZero();

		// Idempotency-Key: a replay of an accepted request queues nothing new and still reports it as accepted.
		Member keyed = newMember();
		for (int i = 0; i < 2; i++) {
			this.mvc.perform(withClient(post("/api/v1/admin/invitations")).with(csrf()).session(this.session)
				.header("Idempotency-Key", "retry-key-12345").contentType(MediaType.APPLICATION_JSON)
				.content(this.json.writeValueAsString(Map.of("memberIds", List.of(keyed.id())))))
				.andExpect(status().isAccepted()).andExpect(jsonPath("$.queued").value(1));
		}
		assertThat(count("select count(*) from outbox_job where organization_id = ? and member_id = ?", this.org.id(), UUID.fromString(keyed.id()))).isEqualTo(1);
		postJson("/api/v1/admin/invitations", Map.of("memberIds", List.of()), this.session).andExpect(status().isBadRequest());
	}

	@Test
	void anotherOrganisationSeesNothingAndCannotInviteMyMembers() throws Exception {
		Member mine = newMember();
		sendInvitation(newMember()); // history in my organisation
		Org other = newOrg();
		MockHttpSession otherSession = fullSession(newUser(other, Role.OWNER)).session();
		postJson("/api/v1/admin/members/" + mine.id() + "/invite", Map.of(), otherSession).andExpect(status().isNotFound());
		assertThat(invite(otherSession, mine.id()).get("skipped").get(0).get("reason").asString()).isEqualTo("NOT_FOUND");
		assertThat(count("select count(*) from outbox_job where member_id = ?", UUID.fromString(mine.id()))).isZero();
		getJson("/api/v1/admin/invitations", otherSession).andExpect(jsonPath("$.totalItems").value(0));
		getJson("/api/v1/admin/outbox", otherSession).andExpect(jsonPath("$.totalItems").value(0));
		// And the single-member endpoint works for the owner of the member.
		postJson("/api/v1/admin/members/" + mine.id() + "/invite", Map.of(), this.session).andExpect(status().isAccepted())
			.andExpect(jsonPath("$.queued").value(1));
		// Unauthenticated and password-only sessions are refused.
		getJson("/api/v1/admin/invitations", null).andExpect(status().isUnauthorized());
		postJson("/api/v1/admin/invitations", Map.of("memberIds", List.of(mine.id())), null).andExpect(status().isUnauthorized());
		getJson("/api/v1/admin/outbox", passwordSession(newUser(newOrg(), Role.ADMIN))).andExpect(status().isUnauthorized());
	}

	@Test
	void listFiltersByStateAndSearch() throws Exception {
		Member pending = newMember();
		sendInvitation(pending);
		Member fresh = newMember();
		getJson("/api/v1/admin/invitations?state=PENDING", this.session).andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items[0].memberId").value(pending.id())).andExpect(jsonPath("$.items[0].expiresAt").exists());
		getJson("/api/v1/admin/invitations?state=NOT_INVITED", this.session).andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items[0].memberId").value(fresh.id())).andExpect(jsonPath("$.items[0].hasEmail").value(true));
		getJson("/api/v1/admin/invitations?state=BOGUS", this.session).andExpect(status().isBadRequest());
	}

	// ---- D10: request a new link

	private ResultActions requestLink(String slug, String number, String email, String ip) throws Exception {
		return this.mvc.perform(post("/api/v1/public/claims/request-link").with(csrf()).with((r) -> {
			r.setRemoteAddr(ip);
			return r;
		}).contentType(MediaType.APPLICATION_JSON)
			.content(this.json.writeValueAsString(Map.of("organizationSlug", slug, "membershipNumber", number, "email", email))));
	}

	private static String ip() {
		return "172." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250) + "." + (1 + (int) (Math.random() * 250));
	}

	@Test
	void requestingANewLinkAlwaysAnswersTheSameAndOnlySendsToTheRealMember() throws Exception {
		Member m = newMember();
		Org other = newOrg();
		String otherSlug = this.jdbc.sql("select slug from organization where id = :o").param("o", other.id()).query(String.class).single();
		// Same membership number in another organisation, with its own email.
		Member twin = member(fullSession(newUser(other, Role.ADMIN)).session(), m.number(), "twin-" + UUID.randomUUID() + "@example.test");

		String[][] attempts = {
				{ this.slug, m.number(), m.email().toUpperCase() }, // genuine (case-insensitive email)
				{ this.slug, m.number(), "wrong@example.test" }, // email does not match
				{ this.slug, "NOPE", m.email() }, // unknown number
				{ "no-such-organisation", m.number(), m.email() }, // unknown organisation
				{ otherSlug, m.number(), m.email() }, // other organisation, my email: no member matches both
		};
		String firstBody = null;
		for (String[] a : attempts) {
			MvcResult r = requestLink(a[0], a[1], a[2], ip()).andExpect(status().isAccepted()).andReturn();
			String body = r.getResponse().getContentAsString();
			firstBody = firstBody == null ? body : firstBody;
			assertThat(body).isEqualTo(firstBody);
		}
		assertThat(count("select count(*) from outbox_job where organization_id = ? and member_id = ?", this.org.id(), UUID.fromString(m.id()))).isEqualTo(1);
		assertThat(count("select count(*) from outbox_job where organization_id = ?", other.id())).isZero();
		drainOutbox();
		assertThat(this.mail.sent().stream().filter((e) -> e.to().equals(m.email()))).hasSize(1);
		assertThat(this.mail.sent().stream().filter((e) -> e.to().equals(twin.email()))).isEmpty();
		assertThat(this.mail.sent().stream().filter((e) -> e.to().equals(m.email())).findFirst().orElseThrow().subject()).contains("Nova ligação");
		String token = latestToken(m.email());
		consume(token).andExpect(status().isOk());
	}

	@Test
	void requestingANewLinkIsRateLimitedPerTargetAndPerAddress() throws Exception {
		Member m = newMember();
		for (int i = 0; i < 3; i++) {
			requestLink(this.slug, m.number(), m.email(), ip()).andExpect(status().isAccepted());
		}
		requestLink(this.slug, m.number(), m.email(), ip()).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
		String sameIp = ip();
		for (int i = 0; i < 10; i++) {
			requestLink(this.slug, "x" + i, "a" + i + "@example.test", sameIp).andExpect(status().isAccepted());
		}
		requestLink(this.slug, "x11", "a11@example.test", sameIp).andExpect(status().isTooManyRequests());
	}

	@Test
	void consumingIsRateLimitedPerAddressAndPublicPostsNeedCsrf() throws Exception {
		String sameIp = ip();
		for (int i = 0; i < 30; i++) {
			this.mvc.perform(post("/api/v1/public/claims/consume").with(csrf()).with((r) -> {
				r.setRemoteAddr(sameIp);
				return r;
			}).contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"nope" + i + "\"}")).andExpect(status().isBadRequest());
		}
		this.mvc.perform(post("/api/v1/public/claims/consume").with(csrf()).with((r) -> {
			r.setRemoteAddr(sameIp);
			return r;
		}).contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"nope\"}")).andExpect(status().isTooManyRequests());
		this.mvc.perform(post("/api/v1/public/claims/consume").contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"x\"}"))
			.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_INVALID"));
		this.mvc.perform(withClient(post("/api/v1/public/claims/consume")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"\"}"))
			.andExpect(status().isBadRequest());
	}

	@Test
	void theErrorForABadLinkNeverEchoesTheToken() throws Exception {
		String secret = "S3cretTokenValue-" + UUID.randomUUID();
		String response = consume(secret).andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString();
		assertThat(response).doesNotContain(secret);
	}

}
