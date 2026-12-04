package pt.layerone.membiq.imports;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.layerone.membiq.common.Db;

/** Every statement is scoped by {@code organization_id}; ids from requests are never trusted on their own. */
@Repository
class ImportRepository {

	record JobRecord(UUID id, String filename, String mode, String status, int totalRows, int acceptedRows,
			int rejectedRows, String summaryJson, Instant createdAt, Instant expiresAt, Instant completedAt) {
	}

	record StagedRow(int rowNumber, String action, String membershipNumber, String firstName, String lastName,
			String email, String status, LocalDate validUntil, String externalReference, boolean defaultedStatus,
			UUID targetMemberId, Instant targetUpdatedAt, List<String> changedFields) {
	}

	private static final String JOB_COLUMNS = """
			id, filename, mode, status, total_rows, accepted_rows, rejected_rows, result_summary::text as summary,
			created_at, expires_at, completed_at
			""";

	private final JdbcClient jdbc;

	ImportRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	private static JobRecord map(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
		return new JobRecord(Db.uuid(rs, "id"), rs.getString("filename"), rs.getString("mode"),
				rs.getString("status"), rs.getInt("total_rows"), rs.getInt("accepted_rows"), rs.getInt("rejected_rows"),
				rs.getString("summary"), Db.instant(rs, "created_at"), Db.instant(rs, "expires_at"),
				Db.instant(rs, "completed_at"));
	}

	UUID insertJob(UUID organizationId, UUID actor, String filename, String mode, int total, int accepted, int rejected,
			String summaryJson, Instant now, Instant expiresAt) {
		UUID id = UUID.randomUUID();
		this.jdbc.sql("""
				insert into import_job (id, organization_id, created_by, filename, mode, status, total_rows,
				    accepted_rows, rejected_rows, result_summary, created_at, expires_at)
				values (:id, :org, :actor, :filename, :mode, 'PREVIEWED', :total, :accepted, :rejected,
				    cast(:summary as jsonb), :now, :expires)
				""")
			.param("id", id)
			.param("org", organizationId)
			.param("actor", actor)
			.param("filename", filename)
			.param("mode", mode)
			.param("total", total)
			.param("accepted", accepted)
			.param("rejected", rejected)
			.param("summary", summaryJson)
			.param("now", Db.ts(now))
			.param("expires", Db.ts(expiresAt))
			.update();
		return id;
	}

	void insertRow(UUID organizationId, UUID jobId, StagedRow r) {
		this.jdbc.sql("""
				insert into import_row (job_id, organization_id, row_number, action, membership_number, first_name,
				    last_name, email, status, valid_until, external_reference, defaulted_status, target_member_id,
				    target_updated_at, changed_fields)
				values (:job, :org, :row, :action, :number, :first, :last, :email, :status, :until, :ext, :defaulted,
				    :target, :targetUpdated, cast(:changed as text[]))
				""")
			.param("job", jobId)
			.param("org", organizationId)
			.param("row", r.rowNumber())
			.param("action", r.action())
			.param("number", r.membershipNumber())
			.param("first", r.firstName())
			.param("last", r.lastName())
			.param("email", r.email())
			.param("status", r.status(), java.sql.Types.VARCHAR)
			.param("until", r.validUntil(), java.sql.Types.DATE)
			.param("ext", r.externalReference(), java.sql.Types.VARCHAR)
			.param("defaulted", r.defaultedStatus())
			.param("target", r.targetMemberId(), java.sql.Types.OTHER)
			.param("targetUpdated", Db.ts(r.targetUpdatedAt()), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
			.param("changed", "{" + String.join(",", r.changedFields()) + "}")
			.update();
	}

	Optional<JobRecord> findJob(UUID organizationId, UUID id) {
		return this.jdbc.sql("select " + JOB_COLUMNS + " from import_job where id = :id and organization_id = :org")
			.param("id", id)
			.param("org", organizationId)
			.query(ImportRepository::map)
			.optional();
	}

	/** Row lock: a second concurrent commit waits here and then sees the first one's outcome. */
	Optional<JobRecord> lockJob(UUID organizationId, UUID id) {
		return this.jdbc
			.sql("select " + JOB_COLUMNS + " from import_job where id = :id and organization_id = :org for update")
			.param("id", id)
			.param("org", organizationId)
			.query(ImportRepository::map)
			.optional();
	}

	List<StagedRow> rows(UUID organizationId, UUID jobId) {
		return this.jdbc.sql("""
				select row_number, action, membership_number, first_name, last_name, email, status, valid_until,
				       external_reference, defaulted_status, target_member_id, target_updated_at,
				       array_to_string(changed_fields, ',') as changed
				from import_row where job_id = :job and organization_id = :org order by row_number
				""")
			.param("job", jobId)
			.param("org", organizationId)
			.query((rs, n) -> new StagedRow(rs.getInt("row_number"), rs.getString("action"),
					rs.getString("membership_number"), rs.getString("first_name"), rs.getString("last_name"),
					rs.getString("email"), rs.getString("status"), rs.getObject("valid_until", LocalDate.class),
					rs.getString("external_reference"), rs.getBoolean("defaulted_status"),
					Db.uuid(rs, "target_member_id"), Db.instant(rs, "target_updated_at"),
					rs.getString("changed").isEmpty() ? List.<String>of() : List.of(rs.getString("changed").split(","))))
			.list();
	}

	void deleteRows(UUID organizationId, UUID jobId) {
		this.jdbc.sql("delete from import_row where job_id = :job and organization_id = :org")
			.param("job", jobId)
			.param("org", organizationId)
			.update();
	}

	void complete(UUID organizationId, UUID id, String summaryJson, Instant now) {
		this.jdbc.sql("""
				update import_job set status = 'COMPLETED', result_summary = cast(:summary as jsonb), completed_at = :now
				where id = :id and organization_id = :org
				""")
			.param("summary", summaryJson)
			.param("now", Db.ts(now))
			.param("id", id)
			.param("org", organizationId)
			.update();
	}

	void markFailed(UUID organizationId, UUID id, Instant now) {
		this.jdbc.sql("""
				update import_job set status = 'FAILED', completed_at = :now
				where id = :id and organization_id = :org and status = 'PREVIEWED'
				""")
			.param("now", Db.ts(now))
			.param("id", id)
			.param("org", organizationId)
			.update();
		deleteRows(organizationId, id);
	}

	/** Staged rows contain member data: they do not outlive their preview (all organisations). */
	int purgeExpired(Instant now) {
		return this.jdbc.sql("""
				delete from import_row r using import_job j
				where r.job_id = j.id and r.organization_id = j.organization_id
				  and j.status = 'PREVIEWED' and j.expires_at < :now
				""")
			.param("now", Db.ts(now))
			.update();
	}

}
