package pt.layerone.membiq.pass;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Boundary to a Wallet provider (Apple PassKit, Google Wallet API). Milestone 3 ships only {@link FakeWalletProvider}
 * (explicitly fake, non-production) and {@link DisabledWalletProvider} (production, refuses). The real integrations
 * are M4 (Google) and M5 (Apple) and are not done until tested on a real device (AGENTS.md).
 *
 * <p>Implementations receive the raw QR payload only to embed it in the pass; it must never be logged or persisted
 * by the application (only its hash is stored).
 */
public interface WalletProvider {

	/** Names the implementation behind a pass ({@code FAKE}, later {@code GOOGLE_WALLET_API}, {@code APPLE_PASSKIT}). */
	String integration();

	/** Creates the pass/object at the provider. */
	IssuedPass issue(IssueRequest request);

	/** Returns the add-to-wallet link of a pass that already exists (retrying a failed download). */
	IssuedPass addLink(WalletType wallet, String providerPassId);

	/** Mirrors the backend state at the provider (the backend stays the source of truth, plan D13). */
	void sync(WalletType wallet, String providerPassId, PassState state);

	enum PassState {
		ACTIVE, EXPIRED, REVOKED
	}

	record IssueRequest(WalletType wallet, UUID passId, String serialNumber, String qrPayload, String organisationName,
			String memberDisplayName, String membershipNumber, LocalDate validUntil) {
	}

	record IssuedPass(String providerPassId, String addUrl) {
	}

	/** A provider failure with a stable, non-sensitive code. */
	class WalletProviderException extends RuntimeException {

		private final String code;

		public WalletProviderException(String code) {
			super(code, null, false, false);
			this.code = code;
		}

		public String code() {
			return this.code;
		}

	}

}
