package pt.layerone.membiq.imports;

import java.util.List;

/**
 * Every CSV the application emits goes through here (spec §12.1, OWASP CSV injection): cells starting with
 * {@code = + - @ TAB CR} are neutralised with a leading apostrophe, so a spreadsheet never evaluates them.
 */
public final class CsvWriter {

	private CsvWriter() {
	}

	public static String cell(String value, char delimiter) {
		String safe = value == null ? "" : neutralise(value);
		boolean needsQuotes = safe.indexOf(delimiter) >= 0 || safe.indexOf('"') >= 0 || safe.indexOf('\n') >= 0
				|| safe.indexOf('\r') >= 0;
		return needsQuotes ? '"' + safe.replace("\"", "\"\"") + '"' : safe;
	}

	public static String row(List<String> values, char delimiter) {
		StringBuilder line = new StringBuilder();
		for (int i = 0; i < values.size(); i++) {
			if (i > 0) {
				line.append(delimiter);
			}
			line.append(cell(values.get(i), delimiter));
		}
		return line.append("\r\n").toString();
	}

	static String neutralise(String value) {
		if (!value.isEmpty()) {
			char first = value.charAt(0);
			if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
				return "'" + value;
			}
		}
		return value;
	}

}
