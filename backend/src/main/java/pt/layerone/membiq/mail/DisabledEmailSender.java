package pt.layerone.membiq.mail;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Production placeholder until an email provider is chosen and configured. It refuses explicitly instead of
 * pretending to send: through the outbox a dropped message would otherwise be recorded as delivered.
 */
@Component
@Profile("prod")
class DisabledEmailSender implements EmailSender {

	static final String CODE = "EMAIL_PROVIDER_NOT_CONFIGURED";

	@Override
	public SendResult send(OutgoingEmail email) {
		throw new EmailSendException(CODE, true);
	}

}
