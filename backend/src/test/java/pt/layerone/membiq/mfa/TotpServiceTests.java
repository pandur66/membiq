package pt.layerone.membiq.mfa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import org.junit.jupiter.api.Test;

class TotpServiceTests {

	private final TotpService totp = new TotpService();

	/** RFC 6238 Appendix B (SHA-1, secret "12345678901234567890"); the RFC lists 8 digits, we use the last 6. */
	@Test
	void matchesRfc6238TestVectors() {
		byte[] secret = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);
		long[][] vectors = { { 59, 287082 }, { 1111111109, 81804 }, { 1111111111, 50471 }, { 1234567890, 5924 },
				{ 2000000000, 279037 }, { 20000000000L, 353130 } };
		for (long[] vector : vectors) {
			long step = this.totp.stepAt(Instant.ofEpochSecond(vector[0]));
			assertThat(this.totp.code(secret, step)).isEqualTo(String.format("%06d", vector[1]));
		}
	}

	@Test
	void acceptsOneStepOfClockSkewButNotMore() {
		byte[] secret = this.totp.newSecret();
		Instant now = Instant.ofEpochSecond(1_800_000_000L);
		long step = this.totp.stepAt(now);
		assertThat(this.totp.matchStep(secret, this.totp.code(secret, step), now)).hasValue(step);
		assertThat(this.totp.matchStep(secret, this.totp.code(secret, step - 1), now)).hasValue(step - 1);
		assertThat(this.totp.matchStep(secret, this.totp.code(secret, step + 1), now)).hasValue(step + 1);
		assertThat(this.totp.matchStep(secret, this.totp.code(secret, step + 2), now)).isEmpty();
		assertThat(this.totp.matchStep(secret, this.totp.code(secret, step - 2), now)).isEmpty();
	}

	@Test
	void rejectsMalformedCodes() {
		byte[] secret = this.totp.newSecret();
		for (String bad : new String[] { null, "", "12345", "1234567", "abcdef", "12 456" }) {
			assertThat(this.totp.matchStep(secret, bad, Instant.now())).isEmpty();
		}
	}

	@Test
	void secretsAre160BitsAndDiffer() {
		assertThat(this.totp.newSecret()).hasSize(20).isNotEqualTo(this.totp.newSecret());
	}

	@Test
	void base32RoundTripsAndRejectsInvalidInput() {
		byte[] data = this.totp.newSecret();
		assertThat(Base32.decode(Base32.encode(data))).isEqualTo(data);
		assertThat(Base32.encode("foobar".getBytes(StandardCharsets.US_ASCII))).isEqualTo("MZXW6YTBOI"); // RFC 4648
		assertThatThrownBy(() -> Base32.decode("not*base32")).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void otpauthUriEncodesLabelAndCarriesParameters() {
		String uri = this.totp.otpauthUri("Membiq", "ana+x@example.test", new byte[] { 1, 2, 3, 4, 5 });
		assertThat(uri).startsWith("otpauth://totp/Membiq:ana%2Bx%40example.test?secret=")
			.contains("issuer=Membiq", "algorithm=SHA1", "digits=6", "period=30");
	}

}
