package pt.layerone.membiq;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import pt.layerone.membiq.identity.Role;
import pt.layerone.membiq.identity.UserRepository;
import pt.layerone.membiq.mail.FakeEmailSender;
import pt.layerone.membiq.mfa.SecretCipher;
import pt.layerone.membiq.mfa.TotpService;
import pt.layerone.membiq.organization.OrganizationRepository;
import pt.layerone.membiq.outbox.OutboxWorker;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Shared fixtures. Every test creates its own organisations and users with random identifiers, so tests share one
 * database (one Testcontainers PostgreSQL per Spring context) without cleaning up. Synthetic data only.
 */
@Import({ TestcontainersConfiguration.class, TestClockConfig.class })
@SpringBootTest(properties = "membiq.scheduling.enabled=false")
@AutoConfigureMockMvc
public abstract class AbstractIntegrationTest {

	public static final String PASSWORD = "correct-horse-battery";

	public record Org(UUID id, String name) {
	}

	public record TestUser(UUID id, Org org, String email, Role role) {
	}

	public record Authenticated(MockHttpSession session, List<String> recoveryCodes) {
	}

	@Autowired
	protected MockMvc mvc;

	@Autowired
	protected JdbcClient jdbc;

	@Autowired
	protected UserRepository users;

	@Autowired
	protected OrganizationRepository organizations;

	@Autowired
	protected PasswordEncoder encoder;

	@Autowired
	protected TotpService totp;

	@Autowired
	protected SecretCipher cipher;

	@Autowired
	protected FakeEmailSender mail;

	@Autowired
	protected MutableClock clock;

	@Autowired
	protected JsonMapper json;

	@Autowired
	protected OutboxWorker outboxWorker;

	protected Org newOrg() {
		String name = "Organização " + UUID.randomUUID().toString().substring(0, 8);
		UUID id = this.organizations.insert(name, "org-" + UUID.randomUUID(), this.clock.instant());
		return new Org(id, name);
	}

	protected TestUser newUser(Org org, Role role) {
		String email = "user-" + UUID.randomUUID() + "@example.test";
		UUID id = this.users.insertUser(email, this.encoder.encode(PASSWORD), "Utilizador de Teste",
				this.clock.instant());
		this.users.insertMembership(org.id(), id, role, this.clock.instant());
		return new TestUser(id, org, email, role);
	}

	/** Each request gets its own client address, so the per-IP limiter never couples unrelated tests. */
	protected MockHttpServletRequestBuilder withClient(MockHttpServletRequestBuilder builder) {
		String ip = "10." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250) + "."
				+ (1 + (int) (Math.random() * 250));
		return builder.with((request) -> {
			request.setRemoteAddr(ip);
			return request;
		});
	}

	protected ResultActions postJson(String url, Object body, MockHttpSession session) throws Exception {
		MockHttpServletRequestBuilder request = withClient(post(url)).with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(this.json.writeValueAsString(body));
		return this.mvc.perform(session == null ? request : request.session(session));
	}

	protected ResultActions patchJson(String url, Object body, MockHttpSession session) throws Exception {
		return this.mvc.perform(withClient(patch(url)).with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(this.json.writeValueAsString(body))
			.session(session));
	}

	protected ResultActions getJson(String url, MockHttpSession session) throws Exception {
		MockHttpServletRequestBuilder request = withClient(get(url));
		return this.mvc.perform(session == null ? request : request.session(session));
	}

	/** Uploads a CSV to the import preview endpoint. */
	protected ResultActions previewImport(MockHttpSession session, byte[] content, String mode, String delimiter)
			throws Exception {
		return previewImport(session, "socios.csv", "text/csv", content, mode, delimiter);
	}

	protected ResultActions previewImport(MockHttpSession session, String filename, String contentType, byte[] content,
			String mode, String delimiter) throws Exception {
		return this.mvc.perform(MockMvcRequestBuilders.multipart("/api/v1/admin/imports/preview")
			.file(new MockMultipartFile("file", filename, contentType, content))
			.param("mode", mode)
			.param("delimiter", delimiter)
			.with((request) -> {
				request.setRemoteAddr("10." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250) + "."
						+ (1 + (int) (Math.random() * 250)));
				return request;
			})
			.with(csrf())
			.session(session));
	}

	protected static byte[] utf8(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}

	/** The invitation token in the most recent email sent to {@code email}, or null. Tokens live only in the email body. */
	protected String latestToken(String email) {
		return this.mail.sent()
			.reversed()
			.stream()
			.filter((e) -> e.to().equals(email))
			.findFirst()
			.map((e) -> {
				java.util.regex.Matcher m = java.util.regex.Pattern.compile("#token=([A-Za-z0-9_-]+)").matcher(e.textBody());
				return m.find() ? m.group(1) : null;
			})
			.orElse(null);
	}

	/** Runs the outbox worker until nothing is due (jobs scheduled for later are left alone). */
	protected void drainOutbox() {
		for (int i = 0; i < 50 && this.outboxWorker.runOnce() > 0; i++) {
			// keep going
		}
	}

	protected JsonNode body(ResultActions result) throws Exception {
		return this.json.readTree(result.andReturn().getResponse().getContentAsString());
	}

	/** Password-only session (FACTOR_PASSWORD, no TOTP). */
	protected MockHttpSession passwordSession(TestUser user) throws Exception {
		MockHttpSession session = new MockHttpSession();
		postJson("/api/v1/auth/login", Map.of("email", user.email(), "password", PASSWORD), session)
			.andExpect(status().isOk());
		return session;
	}

	/** Logs in, enrols TOTP and confirms it: the returned session carries FACTOR_PASSWORD and FACTOR_TOTP. */
	protected Authenticated fullSession(TestUser user) throws Exception {
		MockHttpSession session = passwordSession(user);
		postJson("/api/v1/auth/mfa/enrolment", Map.of(), session).andExpect(status().isOk());
		ResultActions confirm = postJson("/api/v1/auth/mfa/enrolment/confirm", Map.of("code", freshCode(user)), session)
			.andExpect(status().isOk());
		List<String> codes = new ArrayList<>();
		body(confirm).get("recoveryCodes").forEach((n) -> codes.add(n.asString()));
		return new Authenticated(session, codes);
	}

	/** A new password-only session for an already enrolled user, then the TOTP challenge. */
	protected MockHttpSession challengedSession(TestUser user) throws Exception {
		MockHttpSession session = passwordSession(user);
		postJson("/api/v1/auth/mfa/challenge", Map.of("code", freshCode(user)), session).andExpect(status().isOk());
		return session;
	}

	protected byte[] secretOf(TestUser user) {
		byte[] stored = this.jdbc.sql("select secret_encrypted from mfa_totp where user_id = :u")
			.param("u", user.id())
			.query((rs, n) -> rs.getBytes(1))
			.single();
		return this.cipher.decrypt(user.id(), stored);
	}

	/** A code for a time step not used yet (advances the clock past the replay guard when needed). */
	protected String freshCode(TestUser user) {
		byte[] secret = secretOf(user);
		long last = this.jdbc.sql("select last_used_step from mfa_totp where user_id = :u")
			.param("u", user.id())
			.query(Long.class)
			.single();
		while (this.totp.stepAt(this.clock.instant()) <= last) {
			this.clock.advance(Duration.ofSeconds(30));
		}
		return this.totp.code(secret, this.totp.stepAt(this.clock.instant()));
	}

	protected long count(String sql, Object... params) {
		JdbcClient.StatementSpec spec = this.jdbc.sql(sql);
		for (Object p : params) {
			spec = spec.param(p);
		}
		return spec.query(Long.class).single();
	}

	protected long auditCount(UUID orgId, String action) {
		return this.jdbc.sql("select count(*) from audit_event where organization_id = :o and action = :a")
			.param("o", orgId)
			.param("a", action)
			.query(Long.class)
			.single();
	}

}
