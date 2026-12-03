package pt.layerone.membiq.spike;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.authorization.AuthorizationManagerFactories;
import org.springframework.security.authorization.DefaultAuthorizationManagerFactory;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * M1 spike (plan §5.1, ADR 0002): can a custom TOTP {@link FactorGrantedAuthority} work end to end with
 * {@code AuthorizationManagerFactories.multiFactor().requireFactors(...)} on Spring Security 7.2, and can the
 * missing-factor denial be turned into a JSON 401 for the SPA?
 *
 * <p>Runs without a database. The TOTP check is a stub here; the real RFC 6238 verifier arrives in the MFA slice.
 */
@SpringJUnitWebConfig(TotpFactorSpikeTests.SpikeConfig.class)
class TotpFactorSpikeTests {

	static final String TOTP_AUTHORITY = "FACTOR_TOTP";

	@Autowired
	WebApplicationContext context;

	MockMvc mvc;

	@BeforeEach
	void setUp() {
		this.mvc = MockMvcBuilders.webAppContextSetup(this.context).apply(springSecurity()).build();
	}

	@Test
	void anonymousRequestToAdminApiGetsJson401() throws Exception {
		this.mvc.perform(get("/api/v1/admin/ping"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
	}

	@Test
	void passwordOnlySessionIsRejectedWithMfaRequiredJson() throws Exception {
		MockHttpSession session = new MockHttpSession();
		login(session);
		this.mvc.perform(get("/api/v1/admin/ping").session(session))
			.andExpect(status().isUnauthorized())
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
			.andExpect(jsonPath("$.code").value("MFA_REQUIRED"));
	}

	@Test
	void wrongTotpCodeKeepsSessionAtPasswordLevel() throws Exception {
		MockHttpSession session = new MockHttpSession();
		login(session);
		this.mvc.perform(post("/api/v1/auth/mfa/challenge").session(session).with(csrf()).param("code", "000000"))
			.andExpect(status().isUnauthorized());
		this.mvc.perform(get("/api/v1/admin/ping").session(session))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("MFA_REQUIRED"));
	}

	@Test
	void passwordPlusTotpSessionReachesAdminApi() throws Exception {
		MockHttpSession session = new MockHttpSession();
		login(session);
		this.mvc.perform(post("/api/v1/auth/mfa/challenge").session(session).with(csrf()).param("code", "123456"))
			.andExpect(status().isOk());
		this.mvc.perform(get("/api/v1/admin/ping").session(session)).andExpect(status().isOk());
	}

	@Test
	void roleIsStillEnforcedOnTopOfFactors() throws Exception {
		MockHttpSession session = new MockHttpSession();
		this.mvc.perform(post("/api/v1/auth/login").session(session).with(csrf())
			.param("username", "viewer@example.test").param("password", "pw")).andExpect(status().isOk());
		this.mvc.perform(post("/api/v1/auth/mfa/challenge").session(session).with(csrf()).param("code", "123456"))
			.andExpect(status().isOk());
		this.mvc.perform(get("/api/v1/admin/ping").session(session)).andExpect(status().isForbidden());
	}

	private void login(MockHttpSession session) throws Exception {
		this.mvc.perform(post("/api/v1/auth/login").session(session).with(csrf())
			.param("username", "admin@example.test").param("password", "pw")).andExpect(status().isOk());
	}

	@Configuration
	@EnableWebMvc
	@EnableWebSecurity
	static class SpikeConfig {

		@Bean
		PasswordEncoder passwordEncoder() {
			return PasswordEncoderFactories.createDelegatingPasswordEncoder();
		}

		@Bean
		UserDetailsService users(PasswordEncoder encoder) {
			return new InMemoryUserDetailsManager(
					User.withUsername("admin@example.test").password(encoder.encode("pw")).roles("ADMIN").build(),
					User.withUsername("viewer@example.test").password(encoder.encode("pw")).roles("VIEWER").build());
		}

		@Bean
		AuthenticationManager authenticationManager(UserDetailsService users, PasswordEncoder encoder) {
			DaoAuthenticationProvider provider = new DaoAuthenticationProvider(users);
			provider.setPasswordEncoder(encoder);
			return new ProviderManager(provider);
		}

		@Bean
		SecurityContextRepository securityContextRepository() {
			return new HttpSessionSecurityContextRepository();
		}

		@Bean
		SecurityFilterChain chain(HttpSecurity http, SecurityContextRepository repository) throws Exception {
			DefaultAuthorizationManagerFactory<Object> mfa = AuthorizationManagerFactories.multiFactor()
				.requireFactors(FactorGrantedAuthority.PASSWORD_AUTHORITY, TOTP_AUTHORITY)
				.build();
			AuthenticationEntryPoint unauthenticated = (request, response, ex) -> json(response, 401,
					"UNAUTHENTICATED");
			AuthenticationEntryPoint mfaRequired = (request, response, ex) -> json(response, 401, "MFA_REQUIRED");
			http.securityContext((c) -> c.securityContextRepository(repository))
				.authorizeHttpRequests((a) -> a
					.requestMatchers("/api/v1/auth/login").permitAll()
					.requestMatchers("/api/v1/auth/mfa/challenge").authenticated()
					.requestMatchers("/api/v1/admin/**").access(mfa.hasRole("ADMIN"))
					.anyRequest().denyAll())
				.exceptionHandling((e) -> e
					.authenticationEntryPoint(unauthenticated)
					.defaultDeniedHandlerForMissingAuthority(mfaRequired, TOTP_AUTHORITY));
			return http.build();
		}

		@Bean
		AuthController authController(AuthenticationManager manager, SecurityContextRepository repository) {
			return new AuthController(manager, repository);
		}

		@Bean
		AdminController adminController() {
			return new AdminController();
		}

		static void json(HttpServletResponse response, int status, String code) throws java.io.IOException {
			response.setStatus(status);
			response.setContentType(MediaType.APPLICATION_JSON_VALUE);
			response.getWriter().write("{\"code\":\"" + code + "\"}");
		}
	}

	@RestController
	static class AuthController {

		private final AuthenticationManager manager;

		private final SecurityContextRepository repository;

		AuthController(AuthenticationManager manager, SecurityContextRepository repository) {
			this.manager = manager;
			this.repository = repository;
		}

		@PostMapping("/api/v1/auth/login")
		void login(@RequestParam String username, @RequestParam String password, HttpServletRequest request,
				HttpServletResponse response) {
			Authentication result = this.manager.authenticate(
					UsernamePasswordAuthenticationToken.unauthenticated(username, password));
			save(result, request, response);
		}

		@PostMapping("/api/v1/auth/mfa/challenge")
		void challenge(@RequestParam String code, HttpServletRequest request, HttpServletResponse response)
				throws java.io.IOException {
			Authentication current = SecurityContextHolder.getContext().getAuthentication();
			if (!"123456".equals(code)) {
				TestSupport.json(response, 401, "INVALID_CODE");
				return;
			}
			List<GrantedAuthority> authorities = new ArrayList<>(current.getAuthorities());
			authorities.add(FactorGrantedAuthority.fromAuthority(TOTP_AUTHORITY));
			Authentication upgraded = UsernamePasswordAuthenticationToken.authenticated(current.getPrincipal(),
					null, authorities);
			save(upgraded, request, response);
		}

		private void save(Authentication authentication, HttpServletRequest request, HttpServletResponse response) {
			SecurityContext context = SecurityContextHolder.createEmptyContext();
			context.setAuthentication(authentication);
			SecurityContextHolder.setContext(context);
			this.repository.saveContext(context, request, response);
		}

	}

	@RestController
	static class AdminController {

		@org.springframework.web.bind.annotation.GetMapping("/api/v1/admin/ping")
		String ping() {
			return "pong";
		}

	}

	static final class TestSupport {

		static void json(HttpServletResponse response, int status, String code) throws java.io.IOException {
			SpikeConfig.json(response, status, code);
		}

	}

}
