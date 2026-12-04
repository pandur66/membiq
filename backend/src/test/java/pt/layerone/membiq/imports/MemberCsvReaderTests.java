package pt.layerone.membiq.imports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import pt.layerone.membiq.common.ApiException;
import pt.layerone.membiq.member.MembershipStatus;

class MemberCsvReaderTests {

	private static final String HEADER = "membership_number,first_name,last_name,email,status,valid_until,external_reference\n";

	private final MemberCsvReader reader = new MemberCsvReader(50);

	private static byte[] bytes(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}

	private MemberCsvReader.Result read(String text) {
		return this.reader.read(bytes(text), MemberCsvReader.Delimiter.AUTO);
	}

	private static String code(Runnable action) {
		return ((ApiException) catchThrowable(action)).code();
	}

	private static Throwable catchThrowable(Runnable action) {
		try {
			action.run();
			return null;
		}
		catch (RuntimeException ex) {
			return ex;
		}
	}

	@Test
	void readsRowsKeepingLeadingZerosAccentsAndTrimmingWhitespace() {
		var result = read(HEADER + "  000123 , João ,Conceição, joao@example.test ,suspended,2027-12-31,REF-1\n");
		assertThat(result.errors()).isEmpty();
		var row = result.rows().get(0);
		assertThat(row.membershipNumber()).isEqualTo("000123");
		assertThat(row.firstName()).isEqualTo("João");
		assertThat(row.lastName()).isEqualTo("Conceição");
		assertThat(row.email()).isEqualTo("joao@example.test");
		assertThat(row.status()).isEqualTo(MembershipStatus.SUSPENDED);
		assertThat(row.validUntil()).hasToString("2027-12-31");
		assertThat(row.number()).isEqualTo(2);
	}

	@Test
	void acceptsBomAndSemicolonDelimiterAndOptionalColumnsMissing() {
		byte[] body = bytes("﻿Membership_Number;FIRST_NAME;last_name;Email\n7;Ana;Silva;ana@example.test\n");
		var result = this.reader.read(body, MemberCsvReader.Delimiter.AUTO);
		assertThat(result.errors()).isEmpty();
		assertThat(result.rows()).hasSize(1);
		assertThat(result.rows().get(0).status()).isNull();
	}

	@Test
	void rejectsNonUtf8WithAHelpfulMessage() {
		byte[] latin1 = (HEADER + "1,João,Silva,a@example.test,,,\n").getBytes(Charset.forName("windows-1252"));
		ApiException ex = (ApiException) catchThrowable(() -> this.reader.read(latin1, MemberCsvReader.Delimiter.AUTO));
		assertThat(ex.code()).isEqualTo("CSV_INVALID_ENCODING");
		assertThat(ex.getMessage()).contains("UTF-8");
	}

	@Test
	void rejectsBinaryEmptyAndHeaderOnlyFilesAndBadHeaders() {
		assertThat(code(() -> this.reader.read(new byte[] { 'a', 0, 'b' }, MemberCsvReader.Delimiter.AUTO))).isEqualTo("FILE_NOT_TEXT");
		assertThat(code(() -> read(""))).isEqualTo("CSV_EMPTY");
		assertThat(code(() -> read(HEADER))).isEqualTo("CSV_EMPTY");
		assertThat(code(() -> read("membership_number,first_name\n1,A\n"))).isEqualTo("CSV_MISSING_COLUMNS");
		assertThat(code(() -> read("membership_number,membership_number,first_name,last_name,email\n"))).isEqualTo("CSV_DUPLICATE_COLUMN");
		assertThatThrownBy(() -> read("a,b,c\n\"x")).isInstanceOf(ApiException.class);
	}

	@Test
	void unknownColumnsAreIgnoredWithAWarning() {
		var result = read("membership_number,first_name,last_name,email,date_of_birth\n1,A,B,a@example.test,1990-01-01\n");
		assertThat(result.rows()).hasSize(1);
		assertThat(result.warnings()).extracting(MemberCsvReader.RowIssue::code).containsExactly("COLUMN_IGNORED");
	}

	@Test
	void reportsEveryRowProblemWithRowFieldAndStableCode() {
		var result = read(HEADER
				+ ",A,B,a@example.test,,,\n" // 2 missing number
				+ "2,,B,a@example.test,,,\n" // 3 missing first name
				+ "3,A,B,not-an-email,,,\n" // 4
				+ "4,A,B,a@example.test,SLEEPING,,\n" // 5
				+ "5,A,B,a@example.test,,31/12/2027,\n" // 6
				+ "6,A,B,a@example.test,,2027-02-30,\n" // 7
				+ "=7,A,B,a@example.test,,,\n" // 8 formula
				+ "8,A,B,a@example.test\n" // 9 column count
				+ "9," + "x".repeat(121) + ",B,a@example.test,,,\n" // 10 too long
				+ "10,A,B,a@example.test,,,\n"); // 11 fine
		assertThat(result.rows()).hasSize(1);
		assertThat(result.totalRows()).isEqualTo(10);
		assertThat(result.errors()).extracting((e) -> e.row() + ":" + e.field() + ":" + e.code()).containsExactly(
				"2:membership_number:REQUIRED_FIELD", "3:first_name:REQUIRED_FIELD", "4:email:INVALID_EMAIL",
				"5:status:INVALID_STATUS", "6:valid_until:INVALID_DATE", "7:valid_until:INVALID_DATE",
				"8:membership_number:SUSPICIOUS_VALUE", "9:null:COLUMN_COUNT_MISMATCH", "10:first_name:TOO_LONG");
		assertThat(result.errors()).allSatisfy((e) -> assertThat(e.message()).isNotBlank());
	}

	@Test
	void enforcesTheRowLimit() {
		StringBuilder csv = new StringBuilder(HEADER);
		for (int i = 0; i < 51; i++) {
			csv.append(i).append(",A,B,a@example.test,,,\n");
		}
		assertThat(code(() -> read(csv.toString()))).isEqualTo("CSV_TOO_MANY_ROWS");
		assertThat(read(csv.substring(0, csv.lastIndexOf("50,"))).rows()).hasSize(50);
	}

}
