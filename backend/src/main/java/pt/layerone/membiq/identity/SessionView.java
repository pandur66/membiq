package pt.layerone.membiq.identity;

public record SessionView(boolean authenticated, String displayName, String email, Role role,
		String organizationName, MfaState mfa) {

	/** What the SPA must do next. */
	public enum MfaState {

		NOT_REQUIRED, ENROLMENT_REQUIRED, CHALLENGE_REQUIRED, VERIFIED

	}

	public static SessionView anonymous() {
		return new SessionView(false, null, null, null, null, null);
	}

}
