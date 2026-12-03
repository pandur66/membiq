package pt.layerone.membiq.identity;

import java.util.List;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.layerone.membiq.common.ApiException;
import pt.layerone.membiq.mfa.MfaService;

/** Authentication endpoints, SPECIFICATION.md §9.1. Logout is handled by the security filter chain. */
@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

	record LoginRequest(@NotBlank(message = "Indique o email.") @Size(max = 254) String email,
			@NotBlank(message = "Indique a palavra-passe.") @Size(max = 128) String password) {
	}

	record ForgotRequest(@NotBlank(message = "Indique o email.") @Email(message = "Indique um email válido.") @Size(max = 254) String email) {
	}

	record ResetRequest(@NotBlank @Size(max = 200) String token, @NotBlank(message = "Indique a nova palavra-passe.") @Size(max = 1024) String newPassword) {
	}

	record CodeRequest(@NotBlank(message = "Indique o código.") @Size(max = 32) String code) {
	}

	record ConfirmResponse(List<String> recoveryCodes, SessionView session) {
	}

	record RecoveryCodesResponse(List<String> recoveryCodes) {
	}

	private final AuthenticationService authentication;

	private final PasswordResetService passwordReset;

	private final MfaService mfa;

	private final CurrentUser currentUser;

	AuthController(AuthenticationService authentication, PasswordResetService passwordReset, MfaService mfa,
			CurrentUser currentUser) {
		this.authentication = authentication;
		this.passwordReset = passwordReset;
		this.mfa = mfa;
		this.currentUser = currentUser;
	}

	/** Public: lets the SPA learn its state (and receive the CSRF cookie) before login. */
	@GetMapping("/session")
	SessionView session(Authentication current) {
		return this.authentication.describe(current);
	}

	@PostMapping("/login")
	SessionView login(@Valid @RequestBody LoginRequest request, HttpServletRequest http, HttpServletResponse response) {
		return this.authentication.login(request.email(), request.password(), http, response);
	}

	@PostMapping("/password/forgot")
	ResponseEntity<Void> forgot(@Valid @RequestBody ForgotRequest request, HttpServletRequest http) {
		this.passwordReset.requestReset(request.email(), http.getRemoteAddr());
		return ResponseEntity.accepted().build();
	}

	@PostMapping("/password/reset")
	ResponseEntity<Void> reset(@Valid @RequestBody ResetRequest request, HttpServletRequest http) {
		this.passwordReset.reset(request.token(), request.newPassword(), http.getRemoteAddr());
		return ResponseEntity.noContent().build();
	}

	@PostMapping("/mfa/challenge")
	SessionView challenge(@Valid @RequestBody CodeRequest request, HttpServletRequest http,
			HttpServletResponse response) {
		return this.authentication.challenge(request.code(), http, response);
	}

	@PostMapping("/mfa/enrolment")
	MfaService.Enrolment beginEnrolment() {
		return this.mfa.beginEnrolment(this.currentUser.require());
	}

	@PostMapping("/mfa/enrolment/confirm")
	ConfirmResponse confirmEnrolment(@Valid @RequestBody CodeRequest request, HttpServletRequest http,
			HttpServletResponse response) {
		MembiqPrincipal principal = this.currentUser.require();
		List<String> codes = this.mfa.confirmEnrolment(principal, request.code());
		MembiqPrincipal enrolled = new MembiqPrincipal(principal.userId(), principal.organizationId(),
				principal.role(), principal.email(), principal.displayName(), true, principal.sessionVersion());
		return new ConfirmResponse(codes, this.authentication.establish(enrolled, true, http, response));
	}

	/** Needs an already verified TOTP factor. */
	@PostMapping("/mfa/recovery-codes")
	RecoveryCodesResponse regenerateRecoveryCodes(Authentication current) {
		boolean verified = current.getAuthorities()
			.stream()
			.anyMatch((a) -> Factors.TOTP_AUTHORITY.equals(a.getAuthority()));
		if (!verified) {
			throw new ApiException(HttpStatus.UNAUTHORIZED, "MFA_REQUIRED", "Segundo fator necessário",
					"Conclua a verificação de dois fatores para continuar.");
		}
		return new RecoveryCodesResponse(this.mfa.regenerateRecoveryCodes(this.currentUser.require()));
	}

}
