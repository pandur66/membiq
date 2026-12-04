package pt.layerone.membiq.identity;

import java.util.Map;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderNotFoundException;
import org.springframework.security.authorization.AuthorizationManagerFactories;
import org.springframework.security.authorization.AuthorizationManagerFactory;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import pt.layerone.membiq.common.ApiErrorWriter;

/**
 * Security filter chain (plan D4/D5, ADR 0002, ADR 0009): server-side session, {@code csrf.spa()}, Argon2id, and a
 * TOTP factor required on every admin API call when MFA is required or the user is enrolled.
 */
@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
@EnableMethodSecurity
class SecurityConfig {

	/**
	 * Argon2id with the OWASP minimum profile (m=19 MiB, t=2, p=1, 16-byte salt, 32-byte hash). Hashes are stored as
	 * {@code {argon2}...} so parameters can be raised later without breaking existing hashes.
	 */
	@Bean
	PasswordEncoder passwordEncoder() {
		Argon2PasswordEncoder argon2 = new Argon2PasswordEncoder(16, 32, 1, 19_456, 2);
		return new DelegatingPasswordEncoder("argon2", Map.of("argon2", argon2));
	}

	/** Passwords are verified by {@link AuthenticationService}; this stops Boot generating a default user/password. */
	@Bean
	AuthenticationManager authenticationManager() {
		return (authentication) -> {
			throw new ProviderNotFoundException("Authentication is handled by AuthenticationService");
		};
	}

	@Bean
	SecurityContextRepository securityContextRepository() {
		return new HttpSessionSecurityContextRepository();
	}

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, SecurityContextRepository contextRepository,
			MembiqSecurityProperties properties, ApiErrorWriter errors, UserRepository users) throws Exception {
		AuthorizationManagerFactory<RequestAuthorizationContext> admin = AuthorizationManagerFactories
			.<RequestAuthorizationContext>multiFactor()
			.requireFactors(FactorGrantedAuthority.PASSWORD_AUTHORITY, Factors.TOTP_AUTHORITY)
			.when((authentication) -> properties.mfaRequired()
					|| (authentication.getPrincipal() instanceof MembiqPrincipal p && p.mfaEnabled()))
			.build();

		AuthenticationEntryPoint unauthenticated = (request, response, ex) -> errors.write(request, response, 401,
				"UNAUTHENTICATED", "Autenticação necessária", "Inicie sessão para continuar.");
		AuthenticationEntryPoint mfaRequired = (request, response, ex) -> errors.write(request, response, 401,
				"MFA_REQUIRED", "Segundo fator necessário", "Conclua a verificação de dois fatores para continuar.");
		// One explicit handler: an explicit accessDeniedHandler overrides defaultDeniedHandlerForMissingAuthority
		// (verified in M1), and we need it anyway to answer CSRF and role failures in the §9.8 format.
		AccessDeniedHandler denied = (request, response, ex) -> {
			Authentication current = SecurityContextHolder.getContext().getAuthentication();
			if (ex instanceof CsrfException) {
				errors.write(request, response, 403, "CSRF_INVALID", "Pedido recusado",
						"O pedido foi recusado por motivos de segurança. Atualize a página e tente novamente.");
			}
			else if (missingSecondFactor(current, properties)) {
				mfaRequired.commence(request, response, null);
			}
			else {
				errors.write(request, response, 403, "FORBIDDEN", "Acesso negado",
						"Não tem permissão para esta operação.");
			}
		};

		http.csrf((csrf) -> csrf.spa())
			.securityContext((context) -> context.securityContextRepository(contextRepository))
			.addFilterAfter(new SessionVersionFilter(users), SecurityContextHolderFilter.class)
			.headers((headers) -> headers
				.contentSecurityPolicy((csp) -> csp.policyDirectives("default-src 'self'; img-src 'self' data:; "
						+ "style-src 'self'; script-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'"))
				.referrerPolicy((referrer) -> referrer.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
				.frameOptions((frame) -> frame.deny()))
			.logout((logout) -> logout.logoutUrl("/api/v1/auth/logout")
				.logoutSuccessHandler((request, response, authentication) -> response.setStatus(204))
				.deleteCookies("MEMBIQ_SESSION"))
			.authorizeHttpRequests((authorize) -> authorize
				.requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
				.requestMatchers(HttpMethod.GET, "/api/v1/auth/session").permitAll()
				.requestMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/auth/password/forgot",
						"/api/v1/auth/password/reset").permitAll()
				// Enrolment and challenge need only the password factor: that is how the second factor is obtained.
				.requestMatchers("/api/v1/auth/mfa/**").authenticated()
				.requestMatchers("/api/v1/admin/**", "/v3/api-docs/**").access(admin.hasAnyRole("OWNER", "ADMIN"))
				// Member-facing flows (invitation link, claim session, new-link request): no administrator session.
				.requestMatchers(HttpMethod.POST, "/api/v1/public/claims/consume", "/api/v1/public/claims/request-link",
						"/api/v1/public/claims/wallet-link", "/api/v1/public/validation")
				.permitAll()
				.requestMatchers(HttpMethod.GET, "/api/v1/public/claims/session").permitAll()
				.requestMatchers("/api/**").denyAll()
				// Everything else is static content / SPA routes (hosting arrives later); other actuator
				// endpoints are not exposed and answer 404.
				.anyRequest().permitAll())
			.exceptionHandling((exceptions) -> exceptions.authenticationEntryPoint(unauthenticated)
				.accessDeniedHandler(denied));
		return http.build();
	}

	/** A signed-in administrator who still has to present (or enrol) the TOTP factor. */
	private static boolean missingSecondFactor(Authentication authentication, MembiqSecurityProperties properties) {
		if (authentication == null || !(authentication.getPrincipal() instanceof MembiqPrincipal principal)) {
			return false;
		}
		boolean hasTotp = authentication.getAuthorities()
			.stream()
			.anyMatch((a) -> Factors.TOTP_AUTHORITY.equals(a.getAuthority()));
		return !hasTotp && (properties.mfaRequired() || principal.mfaEnabled());
	}

}
