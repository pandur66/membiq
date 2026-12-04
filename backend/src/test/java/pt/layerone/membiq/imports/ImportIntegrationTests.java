package pt.layerone.membiq.imports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import pt.layerone.membiq.AbstractIntegrationTest;
import pt.layerone.membiq.identity.Role;
import tools.jackson.databind.JsonNode;

/** CSV import (plan D7, D8; ADR 0010): preview, commit, modes, limits, tenant isolation. Synthetic data only. */
class ImportIntegrationTests extends AbstractIntegrationTest {

	private static final String HEADER = "membership_number,first_name,last_name,email,status,valid_until,external_reference\r\n";

	private Org org;

	private MockHttpSession session;

	@BeforeEach
	void setUp() throws Exception {
		this.org = newOrg();
		this.session = fullSession(newUser(this.org, Role.ADMIN)).session();
	}

	/** 200 representative rows: leading zeros, accents, a quoted comma, some statuses and validity dates. */
	private static String file200(char delimiter) {
		String[] firstNames = { "João", "Conceição", "Ângela", "Rúben", "Inês", "Joaquim", "Zé", "Beatriz" };
		StringBuilder csv = new StringBuilder("﻿").append(String.join(String.valueOf(delimiter),
				"membership_number", "first_name", "last_name", "email", "status", "valid_until", "external_reference"))
			.append("\r\n");
		for (int i = 1; i <= 200; i++) {
			csv.append(String.format("%06d", i))
				.append(delimiter)
				.append(firstNames[i % firstNames.length])
				.append(delimiter)
				.append(i % 25 == 0 ? "\"Sá, Júnior\"" : "Apelido" + i)
				.append(delimiter)
				.append("socio" + i + "@example.test")
				.append(delimiter)
				.append(i % 10 == 0 ? "SUSPENDED" : "ACTIVE")
				.append(delimiter)
				.append(i % 4 == 0 ? "2027-12-31" : "")
				.append(delimiter)
				.append(i % 3 == 0 ? "REF-" + i : "")
				.append("\r\n");
		}
		return csv.toString();
	}

	private JsonNode preview(String csv, String mode) throws Exception {
		return body(previewImport(this.session, utf8(csv), mode, "AUTO").andExpect(status().isOk()));
	}

	private JsonNode commit(String id, boolean skip, boolean defaultActive) throws Exception {
		return body(postJson("/api/v1/admin/imports/commit", Map.of("importId", id, "confirm", true,
				"skipRejectedRows", skip, "confirmDefaultStatusActive", defaultActive), this.session)
			.andExpect(status().isOk()));
	}

	private long members() {
		return count("select count(*) from member where organization_id = ?", this.org.id());
	}

	@Test
	void importsA200RowFileWithSemicolonsBomAccentsAndLeadingZeros() throws Exception {
		JsonNode preview = preview(file200(';'), "CREATE_ONLY");
		assertThat(preview.get("status").asString()).isEqualTo("PREVIEWED");
		assertThat(preview.get("totalRows").asInt()).isEqualTo(200);
		assertThat(preview.get("acceptedRows").asInt()).isEqualTo(200);
		assertThat(preview.get("rejectedRows").asInt()).isZero();
		assertThat(preview.get("createRows").asInt()).isEqualTo(200);
		assertThat(preview.get("rows")).hasSize(200);
		assertThat(members()).as("preview must not create members").isZero();

		JsonNode done = commit(preview.get("id").asString(), false, false);
		assertThat(done.get("status").asString()).isEqualTo("COMPLETED");
		assertThat(members()).isEqualTo(200);
		assertThat(count("select count(*) from member where organization_id = ? and membership_number = '000007'", this.org.id())).isEqualTo(1);
		assertThat(count("select count(*) from member where organization_id = ? and last_name = 'Sá, Júnior'", this.org.id())).isEqualTo(8);
		assertThat(count("select count(*) from member where organization_id = ? and status = 'SUSPENDED'", this.org.id())).isEqualTo(20);
		assertThat(count("select count(*) from membership_event where organization_id = ? and event_type = 'MEMBER_CREATED'", this.org.id())).isEqualTo(200);
		assertThat(auditCount(this.org.id(), "IMPORT_COMMITTED")).isEqualTo(1);
		assertThat(count("select count(*) from import_row where organization_id = ?", this.org.id())).as("staged rows are deleted").isZero();
		// The completed job can still be read, without the staged rows.
		getJson("/api/v1/admin/imports/" + done.get("id").asString(), this.session).andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("COMPLETED")).andExpect(jsonPath("$.rows.length()").value(0))
			.andExpect(jsonPath("$.createRows").value(200));
	}

	@Test
	void sameFileWithCommasGivesTheSameResult() throws Exception {
		JsonNode preview = preview(file200(','), "CREATE_ONLY");
		assertThat(preview.get("acceptedRows").asInt()).isEqualTo(200);
	}

	@Test
	void reportsInvalidRowsWithDetailAndRequiresAcknowledgementToSkipThem() throws Exception {
		String csv = HEADER + "1,Ana,Silva,ana@example.test,ACTIVE,,\r\n" + "2,,Costa,rui@example.test,,,\r\n"
				+ "3,Rita,Costa,not-an-email,,,\r\n" + "4,Luís,Dias,luis@example.test,,31/12/2027,\r\n"
				+ "5,Eva,Reis,eva@example.test,ACTIVE,,\r\n";
		JsonNode preview = preview(csv, "CREATE_ONLY");
		assertThat(preview.get("acceptedRows").asInt()).isEqualTo(2);
		assertThat(preview.get("rejectedRows").asInt()).isEqualTo(3);
		List<String> errors = new ArrayList<>();
		preview.get("errors").forEach((e) -> errors.add(e.get("row").asInt() + ":" + e.get("field").asString() + ":" + e.get("code").asString()));
		assertThat(errors).containsExactly("3:first_name:REQUIRED_FIELD", "4:email:INVALID_EMAIL", "5:valid_until:INVALID_DATE");
		preview.get("errors").forEach((e) -> assertThat(e.get("message").asString()).isNotBlank());
		String id = preview.get("id").asString();

		postJson("/api/v1/admin/imports/commit", Map.of("importId", id, "confirm", false), this.session)
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CONFIRMATION_REQUIRED"));
		postJson("/api/v1/admin/imports/commit", Map.of("importId", id, "confirm", true), this.session)
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REJECTED_ROWS_NOT_ACKNOWLEDGED"));
		assertThat(members()).as("no silent partial import").isZero();

		commit(id, true, false);
		assertThat(members()).isEqualTo(2);
	}

	@Test
	void rowsWithoutStatusNeedExplicitConfirmationBeforeBecomingActive() throws Exception {
		JsonNode preview = preview(HEADER + "1,Ana,Silva,ana@example.test,,,\r\n2,Rui,Costa,rui@example.test,SUSPENDED,,\r\n", "CREATE_ONLY");
		assertThat(preview.get("defaultedStatusRows").asInt()).isEqualTo(1);
		String id = preview.get("id").asString();
		postJson("/api/v1/admin/imports/commit", Map.of("importId", id, "confirm", true), this.session)
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("DEFAULT_STATUS_NOT_CONFIRMED"));
		assertThat(members()).isZero();
		commit(id, false, true);
		assertThat(count("select count(*) from member where organization_id = ? and membership_number = '1' and status = 'ACTIVE'", this.org.id())).isEqualTo(1);
		assertThat(count("select count(*) from member where organization_id = ? and membership_number = '2' and status = 'SUSPENDED'", this.org.id())).isEqualTo(1);
	}

	@Test
	void createOnlyRejectsExistingNumbersAndDuplicatesInTheFileButOnlyWarnsAboutSharedEmail() throws Exception {
		postJson("/api/v1/admin/members", Map.of("membershipNumber", "10", "firstName", "Velho", "lastName", "Socio", "email", "familia@example.test"), this.session)
			.andExpect(status().isCreated());
		JsonNode preview = preview(HEADER + "10,Novo,Nome,novo@example.test,ACTIVE,,\r\n"
				+ "20,Ana,Um,familia@example.test,ACTIVE,,\r\n" + "21,Rui,Dois,familia@example.test,ACTIVE,,\r\n"
				+ "30,Dup,A,a@example.test,ACTIVE,,\r\n" + "30,Dup,B,b@example.test,ACTIVE,,\r\n", "CREATE_ONLY");
		Map<Integer, String> errors = new HashMap<>();
		preview.get("errors").forEach((e) -> errors.merge(e.get("row").asInt(), e.get("code").asString(), (a, b) -> a + "," + b));
		assertThat(errors).containsEntry(2, "MEMBERSHIP_NUMBER_EXISTS").containsEntry(5, "DUPLICATE_IN_FILE")
			.containsEntry(6, "DUPLICATE_IN_FILE").hasSize(3);
		List<Integer> warned = new ArrayList<>();
		preview.get("warnings").forEach((w) -> {
			assertThat(w.get("code").asString()).isEqualTo("SHARED_EMAIL");
			warned.add(w.get("row").asInt());
		});
		assertThat(warned).containsExactly(3, 4);
		assertThat(preview.get("acceptedRows").asInt()).isEqualTo(2); // the shared email did not reject rows
	}

	@Test
	void updateMatchingShowsChangesAppliesStatusRulesAndLeavesBlankOptionalCellsAlone() throws Exception {
		String ana = createMember("100", "Ana", "Silva", "ana@example.test");
		createMember("101", "Rui", "Costa", "rui@example.test");
		createMember("102", "Rita", "Dias", "rita@example.test");
		postJson("/api/v1/admin/members/" + createMember("103", "Eva", "Reis", "eva@example.test") + "/terminate", Map.of(), this.session)
			.andExpect(status().isOk());
		jdbc.sql("update member set external_reference = 'KEEP' where organization_id = :o and membership_number = '100'").param("o", this.org.id()).update();

		JsonNode preview = preview(HEADER + "100,Ana Maria,Silva,ana@example.test,,,\r\n" // name change, blank ref kept
				+ "101,Rui,Costa,rui@example.test,SUSPENDED,,\r\n" // status change
				+ "102,Rita,Dias,rita@example.test,,,\r\n" // unchanged
				+ "103,Eva,Reis,eva@example.test,ACTIVE,,\r\n" // reinstatement needs a reason: rejected
				+ "999,Nova,Pessoa,nova@example.test,ACTIVE,,\r\n", "UPDATE_MATCHING"); // not found
		Map<Integer, String> actions = new HashMap<>();
		Map<Integer, List<String>> changed = new HashMap<>();
		preview.get("rows").forEach((r) -> {
			actions.put(r.get("row").asInt(), r.get("action").asString());
			List<String> fields = new ArrayList<>();
			r.get("changedFields").forEach((f) -> fields.add(f.asString()));
			changed.put(r.get("row").asInt(), fields);
		});
		assertThat(actions).containsEntry(2, "UPDATE").containsEntry(3, "UPDATE").containsEntry(4, "UNCHANGED").hasSize(3);
		assertThat(changed.get(2)).containsExactly("firstName");
		assertThat(changed.get(3)).containsExactly("status");
		Map<Integer, String> errors = new HashMap<>();
		preview.get("errors").forEach((e) -> errors.put(e.get("row").asInt(), e.get("code").asString()));
		assertThat(errors).containsEntry(5, "STATUS_TRANSITION_NOT_ALLOWED").containsEntry(6, "MEMBERSHIP_NUMBER_NOT_FOUND");

		commit(preview.get("id").asString(), true, false);
		getJson("/api/v1/admin/members/" + ana, this.session).andExpect(jsonPath("$.firstName").value("Ana Maria"))
			.andExpect(jsonPath("$.externalReference").value("KEEP"));
		assertThat(count("select count(*) from member where organization_id = ? and membership_number = '101' and status = 'SUSPENDED'", this.org.id())).isEqualTo(1);
		assertThat(count("select count(*) from membership_event where organization_id = ? and event_type = 'STATUS_CHANGED' and reason = 'Importação CSV'", this.org.id())).isEqualTo(1);
		assertThat(count("select count(*) from member where organization_id = ? and membership_number = '999'", this.org.id())).isZero();
	}

	@Test
	void commitIsIdempotentAndAStalePreviewIsRefusedAsAWhole() throws Exception {
		JsonNode preview = preview(HEADER + "1,Ana,Silva,ana@example.test,ACTIVE,,\r\n2,Rui,Costa,rui@example.test,ACTIVE,,\r\n", "CREATE_ONLY");
		String id = preview.get("id").asString();
		commit(id, false, false);
		JsonNode again = commit(id, false, false);
		assertThat(again.get("status").asString()).isEqualTo("COMPLETED");
		assertThat(members()).isEqualTo(2);
		assertThat(auditCount(this.org.id(), "IMPORT_COMMITTED")).isEqualTo(1);

		// Stale: the member is created by someone else between preview and commit.
		JsonNode second = preview(HEADER + "50,Ana,Nova,nova@example.test,ACTIVE,,\r\n51,Rui,Nova,nova2@example.test,ACTIVE,,\r\n", "CREATE_ONLY");
		createMember("51", "Outro", "Pessoa", "outro@example.test");
		postJson("/api/v1/admin/imports/commit", Map.of("importId", second.get("id").asString(), "confirm", true), this.session)
			.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IMPORT_STALE"));
		assertThat(count("select count(*) from member where organization_id = ? and membership_number = '50'", this.org.id())).as("all-or-nothing").isZero();
		getJson("/api/v1/admin/imports/" + second.get("id").asString(), this.session).andExpect(jsonPath("$.status").value("FAILED"));
	}

	@Test
	void anExpiredPreviewCannotBeCommittedAndItsStagedRowsArePurged() throws Exception {
		JsonNode preview = preview(HEADER + "1,Ana,Silva,ana@example.test,ACTIVE,,\r\n", "CREATE_ONLY");
		this.clock.advance(Duration.ofHours(3));
		postJson("/api/v1/admin/imports/commit", Map.of("importId", preview.get("id").asString(), "confirm", true), this.session)
			.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IMPORT_EXPIRED"));
		assertThat(members()).isZero();
		assertThat(count("select count(*) from import_row where organization_id = ?", this.org.id())).isEqualTo(1);
		importService.purgeExpired();
		assertThat(count("select count(*) from import_row where organization_id = ?", this.org.id())).isZero();
	}

	@org.springframework.beans.factory.annotation.Autowired
	ImportService importService;

	@Test
	void validatesTheUpload() throws Exception {
		previewImport(this.session, "socios.csv", "text/csv", new byte[0], "CREATE_ONLY", "AUTO")
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CSV_EMPTY"));
		previewImport(this.session, "socios.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", utf8(HEADER), "CREATE_ONLY", "AUTO")
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("FILE_TYPE_NOT_ALLOWED"));
		previewImport(this.session, "socios.csv", "image/png", utf8(HEADER), "CREATE_ONLY", "AUTO")
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("FILE_TYPE_NOT_ALLOWED"));
		// Windows browsers label CSV files as application/vnd.ms-excel.
		previewImport(this.session, "socios.CSV", "application/vnd.ms-excel", utf8(HEADER + "1,A,B,a@example.test,,,\r\n"), "CREATE_ONLY", "AUTO")
			.andExpect(status().isOk());
		byte[] latin1 = (HEADER + "2,João,Silva,a@example.test,,,\r\n").getBytes(Charset.forName("windows-1252"));
		previewImport(this.session, "socios.csv", "text/csv", latin1, "CREATE_ONLY", "AUTO")
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CSV_INVALID_ENCODING"));
		previewImport(this.session, "socios.csv", "text/csv", new byte[] { 'a', 0, 'b' }, "CREATE_ONLY", "AUTO")
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("FILE_NOT_TEXT"));
		previewImport(this.session, "socios.csv", "text/csv", utf8("membership_number,first_name\r\n1,A\r\n"), "CREATE_ONLY", "AUTO")
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CSV_MISSING_COLUMNS"));
		StringBuilder big = new StringBuilder(HEADER);
		for (int i = 0; i < 2001; i++) {
			big.append(i).append(",A,B,a@example.test,,,\r\n");
		}
		previewImport(this.session, utf8(big.toString()), "CREATE_ONLY", "AUTO")
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CSV_TOO_MANY_ROWS"));
		byte[] huge = new byte[1_048_577];
		java.util.Arrays.fill(huge, (byte) 'a');
		previewImport(this.session, "socios.csv", "text/csv", huge, "CREATE_ONLY", "AUTO")
			.andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"));
		previewImport(this.session, utf8(HEADER + "1,A,B,a@example.test,,,\r\n"), "MERGE", "AUTO").andExpect(status().isBadRequest());
		assertThat(count("select count(*) from import_job where organization_id = ?", this.org.id())).isEqualTo(1);
	}

	@Test
	void templateIsHeaderOnlyUtf8WithBomAndOfferedWithBothDelimiters() throws Exception {
		byte[] comma = this.mvc.perform(get("/api/v1/admin/imports/template").session(this.session))
			.andExpect(status().isOk()).andExpect(header().string("Content-Disposition", containsString("attachment")))
			.andExpect(content().contentTypeCompatibleWith("text/csv")).andReturn().getResponse().getContentAsByteArray();
		assertThat(comma).startsWith(0xEF, 0xBB, 0xBF);
		assertThat(new String(comma, 3, comma.length - 3, StandardCharsets.UTF_8)).isEqualTo(HEADER);
		byte[] semicolon = this.mvc.perform(get("/api/v1/admin/imports/template?delimiter=semicolon").session(this.session))
			.andReturn().getResponse().getContentAsByteArray();
		assertThat(new String(semicolon, 3, semicolon.length - 3, StandardCharsets.UTF_8)).isEqualTo(HEADER.replace(',', ';'));
		// The template round-trips through the reader as an empty file.
		previewImport(this.session, comma, "CREATE_ONLY", "AUTO").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CSV_EMPTY"));
	}

	@Test
	void anotherOrganisationCannotReadOrCommitMyPreviewAndEndpointsNeedASession() throws Exception {
		JsonNode preview = preview(HEADER + "1,Ana,Silva,ana@example.test,ACTIVE,,\r\n", "CREATE_ONLY");
		String id = preview.get("id").asString();
		Org other = newOrg();
		MockHttpSession otherSession = fullSession(newUser(other, Role.OWNER)).session();
		getJson("/api/v1/admin/imports/" + id, otherSession).andExpect(status().isNotFound());
		postJson("/api/v1/admin/imports/commit", Map.of("importId", id, "confirm", true), otherSession).andExpect(status().isNotFound());
		postJson("/api/v1/admin/imports/commit", Map.of("importId", UUID.randomUUID(), "confirm", true), otherSession).andExpect(status().isNotFound());
		assertThat(count("select count(*) from member where organization_id = ?", other.id())).isZero();
		assertThat(members()).isZero();
		// The same number in two organisations: the other tenant's data never makes my row "exist".
		previewImport(otherSession, utf8(HEADER + "1,Outra,Pessoa,o@example.test,ACTIVE,,\r\n"), "CREATE_ONLY", "AUTO").andExpect(status().isOk());
		getJson("/api/v1/admin/imports/" + id, null).andExpect(status().isUnauthorized());
		postJson("/api/v1/admin/imports/commit", Map.of("importId", id, "confirm", true), null).andExpect(status().isUnauthorized());
		this.mvc.perform(get("/api/v1/admin/imports/template")).andExpect(status().isUnauthorized());
		previewImport(passwordSession(newUser(newOrg(), Role.ADMIN)), utf8(HEADER), "CREATE_ONLY", "AUTO").andExpect(status().isUnauthorized());
	}

	@Test
	void importedMembersFromAnotherOrganisationDoNotCollide() throws Exception {
		Org other = newOrg();
		MockHttpSession otherSession = fullSession(newUser(other, Role.OWNER)).session();
		body(previewImport(otherSession, utf8(HEADER + "1,Outra,Pessoa,o@example.test,ACTIVE,,\r\n"), "CREATE_ONLY", "AUTO").andExpect(status().isOk()));
		JsonNode preview = preview(HEADER + "1,Ana,Silva,ana@example.test,ACTIVE,,\r\n", "UPDATE_MATCHING");
		assertThat(preview.get("errors").get(0).get("code").asString()).isEqualTo("MEMBERSHIP_NUMBER_NOT_FOUND");
	}

	private String createMember(String number, String first, String last, String email) throws Exception {
		return body(postJson("/api/v1/admin/members", Map.of("membershipNumber", number, "firstName", first, "lastName", last, "email", email), this.session)
			.andExpect(status().isCreated())).get("id").asString();
	}

}
