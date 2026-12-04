package pt.layerone.membiq.outbox;

import java.util.UUID;

/** Does the work of one job type. Handlers must be idempotent: delivery is at-least-once (spec §6.6). */
public interface OutboxHandler {

	String jobType();

	/**
	 * @throws pt.layerone.membiq.mail.EmailSendException classified transient/permanent by the sender
	 * @throws PermanentJobException when retrying cannot help
	 */
	void handle(Job job);

	/** A claimed job. {@code attempt} is 1 for the first try. */
	record Job(UUID id, UUID organizationId, String jobType, UUID memberId, String payloadJson, int attempt) {
	}

	/** Stop retrying and show the job as FAILED with this stable code. */
	class PermanentJobException extends RuntimeException {

		private final String code;

		public PermanentJobException(String code) {
			super(code, null, false, false);
			this.code = code;
		}

		public String code() {
			return this.code;
		}

	}

}
