package pt.layerone.membiq.identity;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;

import org.junit.jupiter.api.Test;

class ProductionGuardTests {

	private static ProductionGuard guard(boolean mfaRequired, String baseUrl) {
		return new ProductionGuard(new MembiqSecurityProperties(mfaRequired, 5, Duration.ofMinutes(15),
				Duration.ofMinutes(30), Duration.ofHours(72), "key", baseUrl));
	}

	@Test
	void productionRefusesToStartWithMfaDisabled() {
		assertThatThrownBy(() -> guard(false, "https://membiq.example.test").verify())
			.isInstanceOf(IllegalStateException.class).hasMessageContaining("mfa-required");
	}

	@Test
	void productionRefusesInsecureLinks() {
		assertThatThrownBy(() -> guard(true, "http://membiq.example.test").verify())
			.isInstanceOf(IllegalStateException.class).hasMessageContaining("https");
	}

	@Test
	void productionAcceptsSecureConfiguration() {
		assertThatCode(() -> guard(true, "https://membiq.example.test").verify()).doesNotThrowAnyException();
	}

}
