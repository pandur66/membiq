package pt.layerone.membiq.imports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class CsvParserTests {

	@Test
	void parsesQuotedFieldsEmbeddedDelimitersAndNewlines() {
		var records = CsvParser.parse("a,b,c\r\n\"x, y\",\"he said \"\"hi\"\"\",\"line1\nline2\"\r\n", ',', 100);
		assertThat(records).hasSize(2);
		assertThat(records.get(1).fields()).containsExactly("x, y", "he said \"hi\"", "line1\nline2");
	}

	@Test
	void numbersRecordsLikeASpreadsheetAndSkipsBlankOnes() {
		var records = CsvParser.parse("h1,h2\n\n1,2\n\n\n3,4", ',', 100);
		assertThat(records).extracting(CsvParser.Record::number).containsExactly(1, 3, 6);
	}

	@Test
	void acceptsCrLfLfAndCrLineEndsAndNoTrailingNewline() {
		assertThat(CsvParser.parse("a;b\r1;2\n3;4\r\n5;6", ';', 100)).hasSize(4);
	}

	@Test
	void detectsTheDelimiterFromTheHeaderOutsideQuotes() {
		assertThat(CsvParser.detectDelimiter("a;b;c\n1,2,3")).isEqualTo(';');
		assertThat(CsvParser.detectDelimiter("a,b,c\n1;2;3")).isEqualTo(',');
		assertThat(CsvParser.detectDelimiter("\"a;b;c\",d\n")).isEqualTo(',');
		assertThat(CsvParser.detectDelimiter("single")).isEqualTo(',');
	}

	@Test
	void rejectsMalformedQuoting() {
		assertThatThrownBy(() -> CsvParser.parse("a,b\n\"open,2", ',', 100)).isInstanceOf(CsvParser.MalformedCsvException.class);
		assertThatThrownBy(() -> CsvParser.parse("a,b\nx\"y,2", ',', 100)).isInstanceOf(CsvParser.MalformedCsvException.class);
		assertThatThrownBy(() -> CsvParser.parse("a,b\n\"x\"y,2", ',', 100)).isInstanceOf(CsvParser.MalformedCsvException.class);
	}

	@Test
	void stopsAtTheRecordLimit() {
		StringBuilder csv = new StringBuilder("h\n");
		for (int i = 0; i < 11; i++) {
			csv.append(i).append('\n');
		}
		assertThat(CsvParser.parse(csv.toString(), ',', 12)).hasSize(12);
		assertThatThrownBy(() -> CsvParser.parse(csv.toString(), ',', 11)).isInstanceOf(CsvParser.TooManyRecordsException.class);
	}

}
