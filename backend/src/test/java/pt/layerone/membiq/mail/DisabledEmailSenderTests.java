package pt.layerone.membiq.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class DisabledEmailSenderTests {

	@Test
	void refusesPermanentlyInsteadOfPretendingToSend() {
		assertThatThrownBy(() -> new DisabledEmailSender().send(new EmailSender.OutgoingEmail("a@example.test", "s", "b")))
			.isInstanceOfSatisfying(EmailSendException.class, (ex) -> {
				assertThat(ex.permanent()).isTrue();
				assertThat(ex.code()).isEqualTo("EMAIL_PROVIDER_NOT_CONFIGURED");
				assertThat(ex.getMessage()).doesNotContain("@");
			});
	}

}
