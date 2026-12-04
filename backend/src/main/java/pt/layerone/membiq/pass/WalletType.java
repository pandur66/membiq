package pt.layerone.membiq.pass;

import java.util.Locale;
import java.util.Optional;

/** The wallet a pass is issued for (SPECIFICATION.md §8.1 {@code DigitalPass.provider}). */
public enum WalletType {

	APPLE, GOOGLE;

	public static Optional<WalletType> parse(String value) {
		if (value == null) {
			return Optional.empty();
		}
		try {
			return Optional.of(valueOf(value.strip().toUpperCase(Locale.ROOT)));
		}
		catch (IllegalArgumentException ex) {
			return Optional.empty();
		}
	}

}
