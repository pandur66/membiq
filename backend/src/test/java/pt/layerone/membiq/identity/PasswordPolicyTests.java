package pt.layerone.membiq.identity;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import pt.layerone.membiq.common.ApiException;

class PasswordPolicyTests {

	@Test
	void enforcesLengthBounds() {
		assertThatThrownBy(() -> PasswordPolicy.validate(null)).isInstanceOf(ApiException.class);
		assertThatThrownBy(() -> PasswordPolicy.validate("x".repeat(11))).isInstanceOf(ApiException.class);
		assertThatThrownBy(() -> PasswordPolicy.validate("x".repeat(129))).isInstanceOf(ApiException.class);
		assertThatCode(() -> PasswordPolicy.validate("x".repeat(12))).doesNotThrowAnyException();
		assertThatCode(() -> PasswordPolicy.validate("x".repeat(128))).doesNotThrowAnyException();
	}

}
