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

	FakeEmailSender(@Value("${membiq.mail.fake.outbox-dir:}") String outboxDir) {
		this.outboxDir = outboxDir.isBlank() ? null : Path.of(outboxDir);
	}

	@Override
	public synchronized void send(OutgoingEmail email) {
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
	}

	public synchronized List<OutgoingEmail> sent() {
		return List.copyOf(this.sent);
	}

	public synchronized void clear() {
		this.sent.clear();
	}

}
