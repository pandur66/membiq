package pt.layerone.membiq.identity;

import java.io.Serializable;
import java.util.UUID;

import org.springframework.security.core.AuthenticatedPrincipal;

/**
 * The authenticated administrator as stored in the session. The organisation comes from the user's
 * {@code organization_user} membership at login; it is never read from a request.
 * {@code getName()} is the stable UUID, so the email never becomes the identity key (plan D6).
 */
public record MembiqPrincipal(UUID userId, UUID organizationId, Role role, String email, String displayName,
		boolean mfaEnabled, int sessionVersion) implements AuthenticatedPrincipal, Serializable {

	@Override
	public String getName() {
		return this.userId.toString();
	}

	@Override
	public String toString() {
		return "MembiqPrincipal[" + this.userId + "]";
	}

}
