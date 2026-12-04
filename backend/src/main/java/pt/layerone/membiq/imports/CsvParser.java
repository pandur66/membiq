package pt.layerone.membiq.imports;

import java.util.ArrayList;
import java.util.List;

/**
 * Minimal RFC 4180 reader: quoted fields, doubled quotes, delimiters and line breaks inside quotes, CRLF/LF/CR record
 * ends. Blank records are skipped but still counted, so {@link Record#number()} matches the row number a spreadsheet
 * shows (header = 1). Stops with {@link TooManyRecordsException} instead of buffering an unbounded file.
 */
final class CsvParser {

	record Record(int number, List<String> fields) {
	}

	static final class TooManyRecordsException extends RuntimeException {

		TooManyRecordsException() {
			super("too many records", null, false, false);
		}

	}

	static final class MalformedCsvException extends RuntimeException {

		private final int recordNumber;

		MalformedCsvException(int recordNumber) {
			super("malformed csv", null, false, false);
			this.recordNumber = recordNumber;
		}

		int recordNumber() {
			return this.recordNumber;
		}

	}

	private CsvParser() {
	}

	/** Picks the delimiter that splits the header line (outside quotes) into more fields; comma wins ties. */
	static char detectDelimiter(String text) {
		int commas = 0;
		int semicolons = 0;
		boolean quoted = false;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == '"') {
				quoted = !quoted;
			}
			else if (!quoted && (c == '\n' || c == '\r')) {
				break;
			}
			else if (!quoted && c == ',') {
				commas++;
			}
			else if (!quoted && c == ';') {
				semicolons++;
			}
		}
		return semicolons > commas ? ';' : ',';
	}

	/** @param maxRecords maximum number of non-blank records (header included); blank records cost nothing */
	static List<Record> parse(String text, char delimiter, int maxRecords) {
		List<Record> records = new ArrayList<>();
		List<String> fields = new ArrayList<>();
		StringBuilder field = new StringBuilder();
		boolean quoted = false;
		boolean fieldWasQuoted = false;
		boolean recordHasContent = false;
		int number = 1;
		int length = text.length();
		for (int i = 0; i < length; i++) {
			char c = text.charAt(i);
			if (quoted) {
				if (c == '"') {
					if (i + 1 < length && text.charAt(i + 1) == '"') {
						field.append('"');
						i++;
					}
					else {
						quoted = false;
					}
				}
				else {
					field.append(c);
				}
				continue;
			}
			if (c == '"') {
				if (field.length() > 0 && !fieldWasQuoted) {
					throw new MalformedCsvException(number); // a quote in the middle of an unquoted field
				}
				quoted = true;
				fieldWasQuoted = true;
				recordHasContent = true;
			}
			else if (c == delimiter) {
				fields.add(field.toString());
				field.setLength(0);
				fieldWasQuoted = false;
				recordHasContent = true;
			}
			else if (c == '\n' || c == '\r') {
				if (c == '\r' && i + 1 < length && text.charAt(i + 1) == '\n') {
					i++;
				}
				number = endRecord(records, fields, field, recordHasContent, number, maxRecords);
				fieldWasQuoted = false;
				recordHasContent = false;
			}
			else {
				if (fieldWasQuoted) {
					throw new MalformedCsvException(number); // text after the closing quote
				}
				field.append(c);
				recordHasContent = true;
			}
		}
		if (quoted) {
			throw new MalformedCsvException(number);
		}
		if (recordHasContent || field.length() > 0) {
			endRecord(records, fields, field, true, number, maxRecords);
		}
		return records;
	}

	private static int endRecord(List<Record> records, List<String> fields, StringBuilder field, boolean hasContent,
			int number, int maxRecords) {
		if (hasContent) {
			if (records.size() >= maxRecords) {
				throw new TooManyRecordsException();
			}
			fields.add(field.toString());
			records.add(new Record(number, List.copyOf(fields)));
		}
		fields.clear();
		field.setLength(0);
		return number + 1;
	}

}
