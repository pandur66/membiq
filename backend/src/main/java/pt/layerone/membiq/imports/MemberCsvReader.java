package pt.layerone.membiq.imports;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import pt.layerone.membiq.common.ApiException;
import pt.layerone.membiq.member.MembershipStatus;

/**
 * Turns the uploaded bytes into validated rows (SPECIFICATION.md §4.2). Format problems that make the whole file
 * unusable (encoding, header, size) throw {@link ApiException}; problems of single rows become {@link RowIssue}s.
 * Messages are pt-PT; codes are stable. Values from the file are never echoed in messages.
 */
final class MemberCsvReader {

	static final List<String> COLUMNS = List.of("membership_number", "first_name", "last_name", "email", "status",
			"valid_until", "external_reference");

	private static final List<String> REQUIRED = List.of("membership_number", "first_name", "last_name", "email");

	private static final Pattern EMAIL = Pattern.compile("^[^@\\s,;<>\"]+@[^@\\s,;<>\"]+\\.[^@\\s,;<>\"]+$");

	/** A value problem on one row. {@code field} is null for row-wide problems. */
	record RowIssue(int row, String field, String code, String message) {
	}

	record Row(int number, String membershipNumber, String firstName, String lastName, String email,
			MembershipStatus status, LocalDate validUntil, String externalReference) {
	}

	record Result(List<Row> rows, List<RowIssue> errors, List<RowIssue> warnings, int totalRows) {
	}

	enum Delimiter {
		AUTO, COMMA, SEMICOLON
	}

	private final int maxRows;

	MemberCsvReader(int maxRows) {
		this.maxRows = maxRows;
	}

	Result read(byte[] bytes, Delimiter choice) {
		String text = decode(bytes);
		char delimiter = switch (choice) {
			case COMMA -> ',';
			case SEMICOLON -> ';';
			case AUTO -> CsvParser.detectDelimiter(text);
		};
		List<CsvParser.Record> records;
		try {
			records = CsvParser.parse(text, delimiter, this.maxRows + 1);
		}
		catch (CsvParser.TooManyRecordsException ex) {
			throw ApiException.badRequest("CSV_TOO_MANY_ROWS",
					"O ficheiro tem mais de " + this.maxRows + " linhas de dados. Divida-o em ficheiros mais pequenos.");
		}
		catch (CsvParser.MalformedCsvException ex) {
			throw ApiException.badRequest("CSV_MALFORMED",
					"O ficheiro CSV está mal formado perto da linha " + ex.recordNumber()
							+ " (aspas por fechar ou texto depois das aspas).");
		}
		if (records.isEmpty()) {
			throw ApiException.badRequest("CSV_EMPTY", "O ficheiro está vazio.");
		}
		List<RowIssue> warnings = new ArrayList<>();
		Map<String, Integer> columnIndex = header(records.get(0), warnings);
		List<RowIssue> errors = new ArrayList<>();
		List<Row> rows = new ArrayList<>();
		int dataRows = 0;
		int expectedFields = records.get(0).fields().size();
		for (CsvParser.Record record : records.subList(1, records.size())) {
			if (record.fields().stream().allMatch((f) -> f.isBlank())) {
				continue;
			}
			dataRows++;
			if (record.fields().size() != expectedFields) {
				errors.add(new RowIssue(record.number(), null, "COLUMN_COUNT_MISMATCH", "A linha tem "
						+ record.fields().size() + " colunas, mas o cabeçalho tem " + expectedFields + "."));
				continue;
			}
			validate(record, columnIndex, rows, errors);
		}
		if (dataRows == 0) {
			throw ApiException.badRequest("CSV_EMPTY", "O ficheiro só tem o cabeçalho: não há linhas de dados.");
		}
		return new Result(rows, errors, warnings, dataRows);
	}

	private static String decode(byte[] bytes) {
		int offset = (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB
				&& (bytes[2] & 0xFF) == 0xBF) ? 3 : 0;
		for (int i = offset; i < bytes.length; i++) {
			if (bytes[i] == 0) {
				throw ApiException.badRequest("FILE_NOT_TEXT", "O ficheiro não parece ser um CSV de texto.");
			}
		}
		try {
			return StandardCharsets.UTF_8.newDecoder()
				.onMalformedInput(CodingErrorAction.REPORT)
				.onUnmappableCharacter(CodingErrorAction.REPORT)
				.decode(ByteBuffer.wrap(bytes, offset, bytes.length - offset))
				.toString();
		}
		catch (CharacterCodingException ex) {
			throw ApiException.badRequest("CSV_INVALID_ENCODING",
					"O ficheiro não está em UTF-8. No Excel, escolha «Guardar como» e depois «CSV UTF-8 (delimitado por vírgulas)».");
		}
	}

	private static Map<String, Integer> header(CsvParser.Record header, List<RowIssue> warnings) {
		Map<String, Integer> index = new HashMap<>();
		List<String> fields = header.fields();
		for (int i = 0; i < fields.size(); i++) {
			String name = fields.get(i).strip().toLowerCase(Locale.ROOT);
			if (COLUMNS.contains(name)) {
				if (index.putIfAbsent(name, i) != null) {
					throw ApiException.badRequest("CSV_DUPLICATE_COLUMN", "A coluna «" + name + "» aparece mais de uma vez.");
				}
			}
			else {
				// Only known columns are imported (data minimisation); the unknown one is reported and ignored.
				warnings.add(new RowIssue(header.number(), null, "COLUMN_IGNORED",
						"A coluna n.º " + (i + 1) + " não faz parte do modelo e foi ignorada."));
			}
		}
		List<String> missing = REQUIRED.stream().filter((c) -> !index.containsKey(c)).toList();
		if (!missing.isEmpty()) {
			throw ApiException.badRequest("CSV_MISSING_COLUMNS",
					"Faltam colunas obrigatórias no cabeçalho: " + String.join(", ", missing) + ".");
		}
		return index;
	}

	private static void validate(CsvParser.Record record, Map<String, Integer> index, List<Row> rows,
			List<RowIssue> errors) {
		int number = record.number();
		int before = errors.size();
		String membershipNumber = text(record, index, "membership_number", 64, true, number, errors);
		String first = text(record, index, "first_name", 120, true, number, errors);
		String last = text(record, index, "last_name", 120, true, number, errors);
		String email = text(record, index, "email", 254, true, number, errors);
		String external = text(record, index, "external_reference", 120, false, number, errors);
		if (email != null && !EMAIL.matcher(email).matches()) {
			errors.add(new RowIssue(number, "email", "INVALID_EMAIL", "O email não é válido."));
		}
		MembershipStatus status = null;
		String rawStatus = cell(record, index, "status");
		if (rawStatus != null && !rawStatus.isEmpty()) {
			try {
				status = MembershipStatus.valueOf(rawStatus.toUpperCase(Locale.ROOT));
			}
			catch (IllegalArgumentException ex) {
				errors.add(new RowIssue(number, "status", "INVALID_STATUS",
						"O estado deve ser ACTIVE, SUSPENDED, EXPIRED ou TERMINATED."));
			}
		}
		LocalDate validUntil = null;
		String rawDate = cell(record, index, "valid_until");
		if (rawDate != null && !rawDate.isEmpty()) {
			try {
				validUntil = LocalDate.parse(rawDate);
			}
			catch (DateTimeParseException ex) {
				errors.add(new RowIssue(number, "valid_until", "INVALID_DATE",
						"A data deve ter o formato AAAA-MM-DD (por exemplo 2027-12-31)."));
			}
		}
		if (errors.size() == before) {
			rows.add(new Row(number, membershipNumber, first, last, email, status, validUntil, external));
		}
	}

	private static String cell(CsvParser.Record record, Map<String, Integer> index, String column) {
		Integer i = index.get(column);
		return i == null ? null : record.fields().get(i).strip();
	}

	/** Reads, trims and checks a text cell; records the problem (and remembers the field) instead of throwing. */
	private static String text(CsvParser.Record record, Map<String, Integer> index, String column, int max,
			boolean required, int number, List<RowIssue> errors) {
		String value = cell(record, index, column);
		if (value == null || value.isEmpty()) {
			if (required) {
				errors.add(new RowIssue(number, column, "REQUIRED_FIELD", "Campo obrigatório em falta."));
			}
			return null;
		}
		if (value.length() > max) {
			errors.add(new RowIssue(number, column, "TOO_LONG", "O valor excede " + max + " caracteres."));
			return null;
		}
		char first = value.charAt(0);
		if (first == '=' || first == '@') {
			// Stored values may be exported later: formula-like cells are refused outright.
			errors.add(new RowIssue(number, column, "SUSPICIOUS_VALUE",
					"O valor não pode começar por «=» ou «@»."));
			return null;
		}
		for (int i = 0; i < value.length(); i++) {
			if (Character.isISOControl(value.charAt(i))) {
				errors.add(new RowIssue(number, column, "INVALID_CHARACTER", "O valor contém caracteres de controlo."));
					return null;
			}
		}
		return value;
	}

}
