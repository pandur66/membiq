package pt.layerone.membiq.invitation;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pt.layerone.membiq.invitation.InvitationDtos.ClaimPreview;
import pt.layerone.membiq.invitation.InvitationDtos.ConsumeRequest;
import pt.layerone.membiq.invitation.InvitationDtos.RequestLinkRequest;

/**
 * Public member endpoints (SPECIFICATION.md §9.5, adapted: the token travels in the request body, never in a path,
 * so it cannot reach access logs or echoed {@code instance} fields; ADR 0010). No administrator session is involved:
 * the claim session is its own cookie and grants nothing else.
 */
@RestController
@RequestMapping("/api/v1/public/claims")
class ClaimController {

	static final String COOKIE = InvitationService.CLAIM_COOKIE;

	private static final String COOKIE_PATH = "/api/v1/public/claims";

	private final InvitationService service;

	ClaimController(InvitationService service) {
		this.service = service;
	}

	@PostMapping("/consume")
	ClaimPreview consume(@Valid @RequestBody ConsumeRequest request, HttpServletRequest http,
			HttpServletResponse response) {
		InvitationService.Claim claim = this.service.consume(request.token(), http.getRemoteAddr());
		ResponseCookie cookie = ResponseCookie.from(COOKIE, claim.sessionToken())
			.httpOnly(true)
			.secure(true)
			.sameSite("Strict")
			.path(COOKIE_PATH)
			.maxAge(claim.sessionTtl())
			.build();
		response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
		return claim.preview();
	}

	@GetMapping("/session")
	ClaimPreview session(HttpServletRequest http) {
		String token = null;
		if (http.getCookies() != null) {
			for (Cookie cookie : http.getCookies()) {
				if (COOKIE.equals(cookie.getName())) {
					token = cookie.getValue();
				}
			}
		}
		return this.service.claimSession(token);
	}

	/** Always 202 whatever the data: no account or membership enumeration (plan D10). */
	@PostMapping("/request-link")
	@ResponseStatus(HttpStatus.ACCEPTED)
	void requestLink(@Valid @RequestBody RequestLinkRequest request, HttpServletRequest http) {
		this.service.requestNewLink(request.organizationSlug(), request.membershipNumber(), request.email(),
				http.getRemoteAddr());
	}

}
