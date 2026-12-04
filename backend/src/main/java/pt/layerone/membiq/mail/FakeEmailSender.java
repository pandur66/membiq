package pt.layerone.membiq.mail;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Explicit fake for development and tests (AGENTS.md: no faked integrations without saying so). Messages are kept in
 * memory and, when {@code membiq.mail.fake.outbox-dir} is set, written to files there. Never logged.
 */
@Component
@Profile("!prod")
public class FakeEmailSender implements EmailSender {

	private static final int MAX_KEPT = 100;

	private final List<OutgoingEmail> sent = new ArrayList<>();

	private final Path outboxDir;

	private EmailSendException failure;

	FakeEmailSender(@Value("${membiq.mail.fake.outbox-dir:}") String outboxDir) {
		this.outboxDir = outboxDir.isBlank() ? null : Path.of(outboxDir);
	}

	@Override
	public synchronized SendResult send(OutgoingEmail email) {
		if (this.failure != null) {
			throw this.failure;
		}
		this.sent.add(email);
		if (this.sent.size() > MAX_KEPT) {
			this.sent.remove(0);
		}
		if (this.outboxDir != null) {
			try {
				Files.createDirectories(this.outboxDir);
				Files.writeString(this.outboxDir.resolve(System.currentTimeMillis() + "-" + UUID.randomUUID() + ".txt"),
						"To: " + email.to() + "\nSubject: " + email.subject() + "\n\n" + email.textBody() + "\n",
						StandardCharsets.UTF_8);
			}
			catch (IOException ex) {
				throw new UncheckedIOException(ex);
			}
		}
		return new SendResult("fake-" + UUID.randomUUID());
	}

	/** Test hook: makes every send fail with the given exception until {@link #failWith} is called with null. */
	public synchronized void failWith(EmailSendException failure) {
		this.failure = failure;
	}

	public synchronized List<OutgoingEmail> sent() {
		return List.copyOf(this.sent);
	}

	public synchronized void clear() {
		this.failure = null;
		this.sent.clear();
	}

}
