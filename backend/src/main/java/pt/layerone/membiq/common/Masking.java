package pt.layerone.membiq.common;

/** Display masking for identifiers shown to people other than the member and the administrators (plan D18). */
public final class Masking {

	private Masking() {
	}

	/** {@code ••• + last three characters}, e.g. {@code •••142}. */
	public static String membershipNumber(String number) {
		return number.length() <= 3 ? "•••" : "•••" + number.substring(number.length() - 3);
	}

}
