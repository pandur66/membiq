package pt.layerone.membiq.identity;

/** Authority names of the authentication factors (plan D5, ADR 0002). */
public final class Factors {

	/** Custom factor: Spring Security 7 has no built-in TOTP factor. */
	public static final String TOTP_AUTHORITY = "FACTOR_TOTP";

	private Factors() {
	}

}
