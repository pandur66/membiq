package pt.layerone.membiq.identity;

import pt.layerone.membiq.common.ApiException;

/** Length-based policy (NIST 800-63B style). The upper bound limits Argon2 work per request. */
public final class PasswordPolicy {

	public static final int MIN_LENGTH = 12;

	public static final int MAX_LENGTH = 128;

	private PasswordPolicy() {
	}

	public static void validate(String password) {
		if (password == null || password.length() < MIN_LENGTH || password.length() > MAX_LENGTH) {
			throw ApiException.badRequest("WEAK_PASSWORD",
					"A palavra-passe deve ter entre " + MIN_LENGTH + " e " + MAX_LENGTH + " caracteres.");
		}
	}

}
