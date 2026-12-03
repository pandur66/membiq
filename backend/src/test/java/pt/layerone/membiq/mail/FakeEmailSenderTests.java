package pt.layerone.membiq.mail;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FakeEmailSenderTests {

	@Test
	void keepsMessagesInMemoryAndBoundsTheirNumber() {
		FakeEmailSender sender = new FakeEmailSender("");
		for (int i = 0; i < 120; i++) {
			sender.send(new EmailSender.OutgoingEmail("a" + i + "@example.test", "s", "body"));
		}
		assertThat(sender.sent()).hasSize(100);
		assertThat(sender.sent().getLast().to()).isEqualTo("a119@example.test");
		sender.clear();
		assertThat(sender.sent()).isEmpty();
	}

	@Test
	void writesFilesOnlyWhenAnOutboxDirectoryIsConfigured(@TempDir Path dir) throws Exception {
		Path outbox = dir.resolve("outbox");
		new FakeEmailSender(outbox.toString())
			.send(new EmailSender.OutgoingEmail("ana@example.test", "Assunto", "ligação https://x/#token=abc"));
		try (var files = Files.list(outbox)) {
			var written = files.toList();
			assertThat(written).hasSize(1);
			assertThat(Files.readString(written.get(0))).contains("To: ana@example.test", "Subject: Assunto", "#token=abc");
		}
		assertThat(Files.exists(dir.resolve("none"))).isFalse();
	}

	@Test
	void toStringNeverExposesTheBody() {
		var email = new EmailSender.OutgoingEmail("ana@example.test", "Assunto", "secret-link-token");
		assertThat(email.toString()).doesNotContain("secret-link-token").doesNotContain("ana@example.test");
	}

}
