package pt.layerone.membiq.pass;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Production placeholder until M4/M5: refuses explicitly instead of pretending a card was added to a wallet. */
@Component
@Profile("prod")
class DisabledWalletProvider implements WalletProvider {

	static final String CODE = "WALLET_PROVIDER_NOT_CONFIGURED";

	@Override
	public String integration() {
		return "DISABLED";
	}

	@Override
	public IssuedPass issue(IssueRequest request) {
		throw new WalletProviderException(CODE);
	}

	@Override
	public IssuedPass addLink(WalletType wallet, String providerPassId) {
		throw new WalletProviderException(CODE);
	}

	@Override
	public void sync(WalletType wallet, String providerPassId, PassState state) {
		throw new WalletProviderException(CODE);
	}

}
