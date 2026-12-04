package pt.layerone.membiq.imports;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;

public final class ImportDtos {

	private ImportDtos() {
	}

	/** Row-level problem (SPECIFICATION.md §4.2: row number and reason). No value from the file is echoed. */
	public record Issue(int row, String field, String code, String message) {
	}

	public record PreviewRow(int row, String action, String membershipNumber, String firstName, String lastName,
			String status, List<String> changedFields) {
	}

	/** {@code rows} is filled while the job is PREVIEWED only: afterwards the staged data no longer exists. */
	public record ImportView(UUID id, String filename, String mode, String status, int totalRows, int acceptedRows,
			int rejectedRows, int createRows, int updateRows, int unchangedRows, int defaultedStatusRows,
			Instant createdAt, Instant expiresAt, Instant completedAt, List<Issue> errors, List<Issue> warnings,
			List<PreviewRow> rows) {
	}

	/** Stored in {@code import_job.result_summary}: counts and issues only, never member data. */
	record Summary(int createRows, int updateRows, int unchangedRows, int defaultedStatusRows, List<Issue> errors,
			List<Issue> warnings) {
	}

	/** Flags are wrappers so an omitted flag means "not confirmed" instead of a parse error. */
	public record CommitRequest(@NotNull(message = "Indique a importação.") UUID importId, Boolean confirm,
			Boolean skipRejectedRows, Boolean confirmDefaultStatusActive) {

		boolean confirmed() {
			return Boolean.TRUE.equals(this.confirm);
		}

		boolean skipsRejected() {
			return Boolean.TRUE.equals(this.skipRejectedRows);
		}

		boolean confirmsDefaultStatus() {
			return Boolean.TRUE.equals(this.confirmDefaultStatusActive);
		}

	}

}
