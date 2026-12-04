package pt.layerone.membiq.pass;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Explicit fake for development and tests: it is NOT Apple Wallet or Google Wallet and the UI says so. It keeps what it
 * "issued" in memory (the QR payload is needed by tests and manual runs, like {@code FakeEmailSender}'s messages) and,
 * when {@code membiq.wallet.fake.output-dir} is set, writes one file per pass there. Never logged. Not available in
 * the {@code prod} profile.
 */
@Component
@Profile("!prod")
public class FakeWalletProvider implements WalletProvider {

	public static final String INTEGRATION = "FAKE";

	/** What the fake holds for one pass. */
	public record FakePass(WalletType wallet, String providerPassId, String serialNumber, String qrPayload,
			PassState state) {
	}

	private final Map<String, FakePass> passes = new LinkedHashMap<>();

	private final Path outputDir;

	private WalletProviderException failure;

	FakeWalletProvider(@Value("${membiq.wallet.fake.output-dir:}") String outputDir) {
		this.outputDir = outputDir.isBlank() ? null : Path.of(outputDir);
	}

	@Override
	public String integration() {
		return INTEGRATION;
	}

	@Override
	public synchronized IssuedPass issue(IssueRequest request) {
		failIfRequested();
		String id = "fake-" + request.wallet().name().toLowerCase() + "-" + UUID.randomUUID();
		FakePass pass = new FakePass(request.wallet(), id, request.serialNumber(), request.qrPayload(), PassState.ACTIVE);
		this.passes.put(id, pass);
		write(pass);
		return new IssuedPass(id, addUrl(pass));
	}

	@Override
	public synchronized IssuedPass addLink(WalletType wallet, String providerPassId) {
		failIfRequested();
		FakePass pass = this.passes.get(providerPassId);
		if (pass == null) {
			// Lost on restart: the fake has no durable memory. A real provider would still know the object.
			throw new WalletProviderException("FAKE_PASS_UNKNOWN");
		}
		return new IssuedPass(providerPassId, addUrl(pass));
	}

	@Override
	public synchronized void sync(WalletType wallet, String providerPassId, PassState state) {
		failIfRequested();
		FakePass pass = this.passes.get(providerPassId);
		if (pass != null) {
			FakePass updated = new FakePass(pass.wallet(), pass.providerPassId(), pass.serialNumber(), pass.qrPayload(),
					state);
			this.passes.put(providerPassId, updated);
			write(updated);
		}
	}

	private static String addUrl(FakePass pass) {
		return "https://fake-wallet.invalid/" + pass.wallet().name().toLowerCase() + "/" + pass.providerPassId();
	}

	private void failIfRequested() {
		if (this.failure != null) {
			throw this.failure;
		}
	}

	private void write(FakePass pass) {
		if (this.outputDir == null) {
			return;
		}
		try {
			Files.createDirectories(this.outputDir);
			Files.writeString(this.outputDir.resolve(pass.providerPassId() + ".txt"),
					"wallet=" + pass.wallet() + "\nstate=" + pass.state() + "\nqr=" + pass.qrPayload() + "\n",
					StandardCharsets.UTF_8);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	// ---- test and manual-run hooks

	/** Makes every call fail with this exception until called with null. */
	public synchronized void failWith(WalletProviderException failure) {
		this.failure = failure;
	}

	public synchronized List<FakePass> issued() {
		return new ArrayList<>(this.passes.values());
	}

	public synchronized FakePass bySerial(String serialNumber) {
		return this.passes.values().stream().filter((p) -> p.serialNumber().equals(serialNumber)).findFirst().orElse(null);
	}

	/** The QR payload (a {@code https://host/v#token} URL) of the most recently issued pass for the wallet, or null. */
	public synchronized String latestQrPayload(WalletType wallet) {
		return this.passes.values()
			.stream()
			.filter((p) -> p.wallet() == wallet)
			.reduce((first, second) -> second)
			.map(FakePass::qrPayload)
			.orElse(null);
	}

	public synchronized void clear() {
		this.failure = null;
		this.passes.clear();
	}

}
