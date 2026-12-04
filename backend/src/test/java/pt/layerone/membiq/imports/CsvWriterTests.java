package pt.layerone.membiq.imports;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class CsvWriterTests {

	@Test
	void neutralisesFormulaTriggersInEveryCell() {
		for (String dangerous : List.of("=1+1", "+cmd", "-2", "@SUM(A1)", "\tx")) {
			assertThat(CsvWriter.cell(dangerous, ',')).as(dangerous).startsWith("'").doesNotStartWith("=");
		}
		// A leading CR is neutralised too (the cell is then quoted because of the line break).
		assertThat(CsvWriter.cell("\rx", ',')).isEqualTo("\"'\rx\"");
		assertThat(CsvWriter.cell("Ana", ',')).isEqualTo("Ana");
		assertThat(CsvWriter.cell(null, ',')).isEmpty();
	}

	@Test
	void quotesDelimitersQuotesAndNewlines() {
		assertThat(CsvWriter.cell("a,b", ',')).isEqualTo("\"a,b\"");
		assertThat(CsvWriter.cell("a;b", ',')).isEqualTo("a;b");
		assertThat(CsvWriter.cell("a;b", ';')).isEqualTo("\"a;b\"");
		assertThat(CsvWriter.cell("say \"x\"", ',')).isEqualTo("\"say \"\"x\"\"\"");
		assertThat(CsvWriter.row(List.of("a", "=b"), ';')).isEqualTo("a;'=b\r\n");
	}

}
