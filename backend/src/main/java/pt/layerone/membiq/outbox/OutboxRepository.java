package pt.layerone.membiq.outbox;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.layerone.membiq.common.Db;
import pt.layerone.membiq.outbox.OutboxHandler.Job;

/** Outbox persistence. Reads and writes that come from requests always carry the organisation. */
@Repository
public class OutboxRepository {

	public record AttemptView(int attemptNo, String outcome, String errorCode, Instant createdAt) {
	}

	public record JobView(UUID id, UUID memberId, String membershipNumber, String memberName, String template,
			String status, int attemptCount, String lastErrorCode, Instant createdAt, Instant availableAt,
			Instant completedAt, List<AttemptView> attempts) {
	}

	private final JdbcClient jdbc;

	OutboxRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Inserts a job unless one with the same deduplication key exists or the member already has one in flight.
	 *
	 * @return the new job id, or empty when nothing was inserted
	 */
	public Optional<UUID> enqueue(UUID organizationId, String jobType, String deduplicationKey, UUID memberId,
			String payloadJson, UUID requestedBy, Instant now) {
		UUID id = UUID.randomUUID();
		int rows = this.jdbc.sql("""
				insert into outbox_job (id, organization_id, job_type, deduplication_key, member_id, payload, status,
				    attempt_count, available_at, requested_by, created_at)
				values (:id, :org, :type, :dedup, :member, cast(:payload as jsonb), 'QUEUED', 0, :now, :by, :now)
				on conflict do nothing
				""")
			.param("id", id)
			.param("org", organizationId)
			.param("type", jobType)
			.param("dedup", deduplicationKey)
			.param("member", memberId)
			.param("payload", payloadJson)
			.param("by", requestedBy)
			.param("now", Db.ts(now))
			.update();
		return rows == 1 ? Optional.of(id) : Optional.empty();
	}

	public boolean existsByDeduplicationKey(UUID organizationId, String deduplicationKey) {
		return Boolean.TRUE.equals(this.jdbc
			.sql("select exists (select 1 from outbox_job where organization_id = :org and deduplication_key = :key)")
			.param("org", organizationId)
			.param("key", deduplicationKey)
			.query(Boolean.class)
			.single());
	}

	/**
	 * Claims up to {@code limit} due jobs. {@code FOR UPDATE SKIP LOCKED} makes concurrent workers (other instances)
	 * receive disjoint jobs; jobs stuck in PROCESSING since before {@code staleBefore} are taken over.
	 */
	List<Job> claim(Instant now, Instant staleBefore, int limit) {
		return this.jdbc.sql("""
				with due as (
				    select id from outbox_job
				    where (status = 'QUEUED' and available_at <= :now) or (status = 'PROCESSING' and locked_at < :stale)
				    order by available_at, created_at
				    limit :limit
				    for update skip locked
				)
				update outbox_job j set status = 'PROCESSING', locked_at = :now, attempt_count = j.attempt_count + 1
				from due where j.id = due.id
				returning j.id, j.organization_id, j.job_type, j.member_id, j.payload::text as payload, j.attempt_count
				""")
			.param("now", Db.ts(now))
			.param("stale", Db.ts(staleBefore))
			.param("limit", limit)
			.query((rs, n) -> new Job(Db.uuid(rs, "id"), Db.uuid(rs, "organization_id"), rs.getString("job_type"),
					Db.uuid(rs, "member_id"), rs.getString("payload"), rs.getInt("attempt_count")))
			.list();
	}

	void complete(UUID jobId, Instant now) {
		this.jdbc.sql("""
				update outbox_job set status = 'COMPLETED', completed_at = :now, locked_at = null, last_error_code = null
				where id = :id
				""")
			.param("now", Db.ts(now))
			.param("id", jobId)
			.update();
	}

	void scheduleRetry(UUID jobId, Instant availableAt, String errorCode) {
		this.jdbc.sql("""
				update outbox_job set status = 'QUEUED', available_at = :at, locked_at = null, last_error_code = :code
				where id = :id
				""")
			.param("at", Db.ts(availableAt))
			.param("code", errorCode)
			.param("id", jobId)
			.update();
	}

	void fail(UUID jobId, Instant now, String errorCode) {
		this.jdbc.sql("""
				update outbox_job set status = 'FAILED', completed_at = :now, locked_at = null, last_error_code = :code
				where id = :id
				""")
			.param("now", Db.ts(now))
			.param("code", errorCode)
			.param("id", jobId)
			.update();
	}

	/** One row per attempt; the recipient address is not stored. */
	public void recordDelivery(UUID organizationId, UUID jobId, UUID memberId, String template, int attemptNo,
			String outcome, String providerMessageId, String errorCode, Instant now) {
		this.jdbc.sql("""
				insert into email_delivery (id, organization_id, outbox_job_id, member_id, template, attempt_no, outcome,
				    provider_message_id, error_code, created_at)
				values (:id, :org, :job, :member, :template, :attempt, :outcome, :message, :error, :now)
				""")
			.param("id", UUID.randomUUID())
			.param("org", organizationId)
			.param("job", jobId)
			.param("member", memberId)
			.param("template", template)
			.param("attempt", attemptNo)
			.param("outcome", outcome)
			.param("message", providerMessageId)
			.param("error", errorCode)
			.param("now", Db.ts(now))
			.update();
	}

	public record Counts(long total, List<JobView> items) {
	}

	/** Tenant-scoped history with the attempts of each job. */
	public Counts history(UUID organizationId, String status, int page, int size) {
		String where = " where j.organization_id = :org" + (status == null ? "" : " and j.status = :status");
		JdbcClient.StatementSpec count = this.jdbc.sql("select count(*) from outbox_job j" + where)
			.param("org", organizationId);
		if (status != null) {
			count = count.param("status", status);
		}
		long total = count.query(Long.class).single();
		JdbcClient.StatementSpec select = this.jdbc.sql("""
				select j.id, j.member_id, m.membership_number, m.first_name || ' ' || m.last_name as member_name,
				       coalesce(j.payload->>'template', 'MEMBER_INVITATION') as template, j.status, j.attempt_count,
				       j.last_error_code, j.created_at, j.available_at, j.completed_at
				from outbox_job j
				join member m on m.id = j.member_id and m.organization_id = j.organization_id
				""" + where + " order by j.created_at desc, j.id limit :limit offset :offset")
			.param("org", organizationId)
			.param("limit", size)
			.param("offset", (long) page * size);
		if (status != null) {
			select = select.param("status", status);
		}
		List<JobView> base = select.query((rs, n) -> new JobView(Db.uuid(rs, "id"), Db.uuid(rs, "member_id"),
				rs.getString("membership_number"), rs.getString("member_name"), rs.getString("template"),
				rs.getString("status"), rs.getInt("attempt_count"), rs.getString("last_error_code"),
				Db.instant(rs, "created_at"), Db.instant(rs, "available_at"), Db.instant(rs, "completed_at"), List.of()))
			.list();
		Map<UUID, List<AttemptView>> attempts = new HashMap<>();
		if (!base.isEmpty()) {
			this.jdbc.sql("""
					select outbox_job_id, attempt_no, outcome, error_code, created_at from email_delivery
					where organization_id = :org and outbox_job_id in (:jobs) order by seq
					""")
				.param("org", organizationId)
				.param("jobs", base.stream().map(JobView::id).toList())
				.query((rs, n) -> Map.entry(Db.uuid(rs, "outbox_job_id"), new AttemptView(rs.getInt("attempt_no"),
						rs.getString("outcome"), rs.getString("error_code"), Db.instant(rs, "created_at"))))
				.list()
				.forEach((e) -> attempts.computeIfAbsent(e.getKey(), (k) -> new ArrayList<>()).add(e.getValue()));
		}
		return new Counts(total, base.stream()
			.map((j) -> new JobView(j.id(), j.memberId(), j.membershipNumber(), j.memberName(), j.template(),
					j.status(), j.attemptCount(), j.lastErrorCode(), j.createdAt(), j.availableAt(), j.completedAt(),
					attempts.getOrDefault(j.id(), List.of())))
			.toList());
	}

	/** @return empty when the job does not exist in this organisation; otherwise its current status */
	public Optional<String> statusOf(UUID organizationId, UUID jobId) {
		return this.jdbc.sql("select status from outbox_job where id = :id and organization_id = :org")
			.param("id", jobId)
			.param("org", organizationId)
			.query(String.class)
			.optional();
	}

	/** Puts a FAILED job back in the queue (administrator action). @return false when it was not FAILED */
	public boolean requeueFailed(UUID organizationId, UUID jobId, Instant now) {
		return this.jdbc.sql("""
				update outbox_job set status = 'QUEUED', attempt_count = 0, available_at = :now, completed_at = null,
				    last_error_code = null
				where id = :id and organization_id = :org and status = 'FAILED'
				""")
			.param("now", Db.ts(now))
			.param("id", jobId)
			.param("org", organizationId)
			.update() == 1;
	}

}
