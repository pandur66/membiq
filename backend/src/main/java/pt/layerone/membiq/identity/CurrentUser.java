package pt.layerone.membiq.identity;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import pt.layerone.membiq.common.ApiException;

/** Single place where controllers obtain the tenant context: from the authenticated session, never from a request. */
@Component
public class CurrentUser {

	public MembiqPrincipal require() {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication != null && authentication.getPrincipal() instanceof MembiqPrincipal principal) {
			return principal;
		}
		throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Autenticação necessária",
				"Inicie sessão para continuar.");
	}

}
