package pt.layerone.membiq.common;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Single-use / session tokens (spec §12.2): 256 random bits from a {@link SecureRandom}, URL-safe, and only the SHA-256
 * is ever stored. The raw value lives in an email link fragment, a request body or a cookie, and is never logged.
 */
public final class Tokens {

	private static final SecureRandom RANDOM = new SecureRandom();

	private Tokens() {
	}

	public static String generate() {
		byte[] raw = new byte[32];
		RANDOM.nextBytes(raw);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
	}

	public static byte[] hash(String token) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** Hex digest for keys that must not reveal the input (rate limiter keys). */
	public static String digestHex(String value) {
		return java.util.HexFormat.of().formatHex(hash(value));
	}

}
