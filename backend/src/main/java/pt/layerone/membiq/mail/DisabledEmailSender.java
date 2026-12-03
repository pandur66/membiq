package pt.layerone.membiq.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Production placeholder until the email provider exists (M2): drops the message and says so, without content. */
@Component
@Profile("prod")
class DisabledEmailSender implements EmailSender {

	private static final Logger log = LoggerFactory.getLogger(DisabledEmailSender.class);

	@Override
	public void send(OutgoingEmail email) {
		log.warn("Email provider not configured: message dropped (subject: {})", email.subject());
	}

}
