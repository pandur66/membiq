package pt.layerone.membiq.mfa;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.OptionalLong;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

/**
 * RFC 6238 TOTP (HMAC-SHA1, 6 digits, 30 s step) with a +/-1 step tolerance. SHA-1 and these parameters are what
 * Google Authenticator, Microsoft Authenticator, 1Password, etc. support interoperably.
 */
@Component
public class TotpService {

	static final int STEP_SECONDS = 30;

	static final int DIGITS = 6;

	static final int WINDOW = 1;

	private final SecureRandom random = new SecureRandom();

	public byte[] newSecret() {
		byte[] secret = new byte[20];
		this.random.nextBytes(secret);
		return secret;
	}

	public String toBase32(byte[] secret) {
		return Base32.encode(secret);
	}

	public String otpauthUri(String issuer, String account, byte[] secret) {
		return "otpauth://totp/" + enc(issuer) + ":" + enc(account) + "?secret=" + Base32.encode(secret) + "&issuer="
				+ enc(issuer) + "&algorithm=SHA1&digits=" + DIGITS + "&period=" + STEP_SECONDS;
	}

	public long stepAt(Instant instant) {
		return Math.floorDiv(instant.getEpochSecond(), STEP_SECONDS);
	}

	public String code(byte[] secret, long step) {
		try {
			Mac mac = Mac.getInstance("HmacSHA1");
			mac.init(new SecretKeySpec(secret, "HmacSHA1"));
			byte[] hash = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
			int offset = hash[hash.length - 1] & 0x0F;
			int binary = ((hash[offset] & 0x7F) << 24) | ((hash[offset + 1] & 0xFF) << 16)
					| ((hash[offset + 2] & 0xFF) << 8) | (hash[offset + 3] & 0xFF);
			int otp = binary % (int) Math.pow(10, DIGITS);
			return String.format("%0" + DIGITS + "d", otp);
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("HmacSHA1 unavailable", ex);
		}
	}

	/** Returns the matching time step within the tolerance window, comparing every candidate in constant time. */
	public OptionalLong matchStep(byte[] secret, String submitted, Instant now) {
		if (submitted == null || !submitted.matches("\\d{" + DIGITS + "}")) {
			return OptionalLong.empty();
		}
		long current = stepAt(now);
		long matched = -1;
		byte[] given = submitted.getBytes(StandardCharsets.US_ASCII);
		for (long step = current - WINDOW; step <= current + WINDOW; step++) {
			boolean equal = MessageDigest.isEqual(code(secret, step).getBytes(StandardCharsets.US_ASCII), given);
			if (equal) {
				matched = step;
			}
		}
		return matched < 0 ? OptionalLong.empty() : OptionalLong.of(matched);
	}

	private static String enc(String value) {
		return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
	}

}
