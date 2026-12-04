package pt.layerone.membiq.mail;

/** A failed hand-over to the email provider. The message carries only a stable code, never content or addresses. */
public class EmailSendException extends RuntimeException {

	private final boolean permanent;

	private final String code;

	public EmailSendException(String code, boolean permanent) {
		super(code);
		this.code = code;
		this.permanent = permanent;
	}

	public EmailSendException(String code, boolean permanent, Throwable cause) {
		super(code, cause);
		this.code = code;
		this.permanent = permanent;
	}

	/** Permanent failures (rejected address, provider not configured) are not retried. */
	public boolean permanent() {
		return this.permanent;
	}

	public String code() {
		return this.code;
	}

}
