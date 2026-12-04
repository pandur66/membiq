package pt.layerone.membiq.mail;

/**
 * Outgoing email port. Only a fake (non-production) and a disabled implementation exist: the real provider is not
 * chosen yet (docs/providers/email-setup.md) and will be another implementation of this interface. Implementations
 * must never log the body (it can contain single-use links) and must signal failures with {@link EmailSendException}
 * so the outbox can tell transient failures (retry) from permanent ones (stop).
 */
public interface EmailSender {

	/** @return the provider's message id when it gives one (recorded in the delivery history) */
	SendResult send(OutgoingEmail email);

	record SendResult(String providerMessageId) {

		public static SendResult withoutId() {
			return new SendResult(null);
		}

	}

	/**
	 * @param idempotencyKey stable per logical message (outbox job id); providers that support idempotency keys use it
	 * so a retry after an ambiguous failure does not deliver twice. May be null for fire-and-forget security mail.
	 */
	record OutgoingEmail(String to, String subject, String textBody, String idempotencyKey) {

		public OutgoingEmail(String to, String subject, String textBody) {
			this(to, subject, textBody, null);
		}

		@Override
		public String toString() {
			return "OutgoingEmail[subject=" + this.subject + "]";
		}

	}

}
