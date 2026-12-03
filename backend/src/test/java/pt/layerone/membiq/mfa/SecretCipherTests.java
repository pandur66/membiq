package pt.layerone.membiq.mfa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Base64;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import pt.layerone.membiq.identity.MembiqSecurityProperties;

class SecretCipherTests {

	private static MembiqSecurityProperties props(String key) {
		return new MembiqSecurityProperties(true, 5, Duration.ofMinutes(15), Duration.ofMinutes(30),
				Duration.ofHours(72), key, "https://example.test");
	}

	private static String key(int bytes) {
		return Base64.getEncoder().encodeToString(new byte[bytes]);
	}

	@Test
	void roundTripsAndUsesAFreshIvEachTime() {
		SecretCipher cipher = new SecretCipher(props(key(32)));
		UUID user = UUID.randomUUID();
		byte[] secret = "twenty-byte-secret!!".getBytes();
		byte[] first = cipher.encrypt(user, secret);
		assertThat(cipher.decrypt(user, first)).isEqualTo(secret);
		assertThat(cipher.encrypt(user, secret)).isNotEqualTo(first);
		assertThat(new String(first, java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain(new String(secret, java.nio.charset.StandardCharsets.ISO_8859_1));
	}

	@Test
	void ciphertextIsBoundToTheUserRow() {
		SecretCipher cipher = new SecretCipher(props(key(32)));
		byte[] stored = cipher.encrypt(UUID.randomUUID(), new byte[20]);
		assertThatThrownBy(() -> cipher.decrypt(UUID.randomUUID(), stored)).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void tamperedCiphertextIsRejected() {
		SecretCipher cipher = new SecretCipher(props(key(32)));
		UUID user = UUID.randomUUID();
		byte[] stored = cipher.encrypt(user, new byte[20]);
		stored[stored.length - 1] ^= 1;
		assertThatThrownBy(() -> cipher.decrypt(user, stored)).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void missingOrWrongSizedKeyFailsFast() {
		assertThatThrownBy(() -> new SecretCipher(props(""))).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> new SecretCipher(props(key(16)))).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("32 bytes");
	}

}
