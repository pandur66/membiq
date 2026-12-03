package pt.layerone.membiq.mail;

/**
 * Outgoing email port. A real provider arrives with M2; until then only the fake (non-production) or the disabled
 * implementation exist. Implementations must never log the body: it can contain single-use links.
 */
public interface EmailSender {

	void send(OutgoingEmail email);

	record OutgoingEmail(String to, String subject, String textBody) {

		@Override
		public String toString() {
			return "OutgoingEmail[subject=" + this.subject + "]";
		}

	}

}
