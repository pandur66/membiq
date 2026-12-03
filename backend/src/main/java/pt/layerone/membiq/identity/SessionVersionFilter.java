package pt.layerone.membiq.identity;

import java.io.IOException;
import java.util.Optional;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Drops sessions whose user was disabled or whose credentials changed since login (password reset, MFA reset).
 * Not a Spring bean on purpose: it is added to the security filter chain only.
 */
final class SessionVersionFilter extends OncePerRequestFilter {

	private final UserRepository users;

	SessionVersionFilter(UserRepository users) {
		this.users = users;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !request.getRequestURI().startsWith("/api/");
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication != null && authentication.getPrincipal() instanceof MembiqPrincipal principal) {
			Optional<UserRepository.SessionState> state = this.users.sessionState(principal.userId());
			if (state.isEmpty() || !"ACTIVE".equals(state.get().status())
					|| state.get().sessionVersion() != principal.sessionVersion()) {
				SecurityContextHolder.clearContext();
				HttpSession session = request.getSession(false);
				if (session != null) {
					session.invalidate();
				}
			}
		}
		chain.doFilter(request, response);
	}

}
