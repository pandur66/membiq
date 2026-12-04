package pt.layerone.membiq.invitation;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.layerone.membiq.common.Db;

@Repository
class InvitationRepository {

	record Consumed(UUID invitationId, UUID organizationId, UUID memberId) {
	}

	record ClaimView(UUID organizationId, UUID memberId, String organizationName, String primaryColor,
			String firstName, String lastName, String membershipNumber, LocalDate validUntil, Instant expiresAt) {
	}

	record Row(UUID memberId, String membershipNumber, String firstName, String lastName, String memberStatus,
			boolean hasEmail, String state, Instant expiresAt, Instant lastSentAt) {
	}

	record RowPage(List<Row> items, long total) {
	}

	private final JdbcClient jdbc;

	InvitationRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Revokes any usable link of the member (one link at a time) and returns how many were revoked. */
	int revokePending(UUID organizationId, UUID memberId, Instant now) {
		return this.jdbc.sql("""
				update invitation set status = 'REVOKED', revoked_at = :now
				where organization_id = :org and member_id = :member and status = 'PENDING'
				""")
			.param("now", Db.ts(now))
			.param("org", organizationId)
			.param("member", memberId)
			.update();
	}

	UUID insertPending(UUID organizationId, UUID memberId, String source, UUID createdBy, byte[] tokenHash,
			Instant expiresAt, Instant now) {
		UUID id = UUID.randomUUID();
		this.jdbc.sql("""
				insert into invitation (id, organization_id, member_id, token_hash, status, source, expires_at,
				    created_at, created_by)
				values (:id, :org, :member, :hash, 'PENDING', :source, :expires, :now, :by)
				""")
			.param("id", id)
			.param("org", organizationId)
			.param("member", memberId)
			.param("hash", tokenHash)
			.param("source", source)
			.param("expires", Db.ts(expiresAt))
			.param("now", Db.ts(now))
			.param("by", createdBy)
			.update();
		return id;
	}

	void revokeById(UUID organizationId, UUID invitationId, Instant now) {
		this.jdbc.sql("""
				update invitation set status = 'REVOKED', revoked_at = :now
				where id = :id and organization_id = :org and status = 'PENDING'
				""")
			.param("now", Db.ts(now))
			.param("id", invitationId)
			.param("org", organizationId)
			.update();
	}

	/**
	 * Single-use consumption in one statement: only a PENDING, unexpired invitation of a still ACTIVE member matches,
	 * and the status change is what makes a second attempt (or a concurrent one) fail.
	 */
	Optional<Consumed> consume(byte[] tokenHash, Instant now) {
		return this.jdbc.sql("""
				update invitation i set status = 'CONSUMED', consumed_at = :now
				from member m
				where i.token_hash = :hash and i.status = 'PENDING' and i.expires_at > :now
				  and m.id = i.member_id and m.organization_id = i.organization_id and m.status = 'ACTIVE'
				returning i.id, i.organization_id, i.member_id
				""")
			.param("hash", tokenHash)
			.param("now", Db.ts(now))
			.query((rs, n) -> new Consumed(Db.uuid(rs, "id"), Db.uuid(rs, "organization_id"), Db.uuid(rs, "member_id")))
			.optional();
	}

	void insertClaimSession(UUID organizationId, UUID memberId, UUID invitationId, byte[] tokenHash, Instant expiresAt,
			Instant now) {
		this.jdbc.sql("""
				insert into claim_session (id, organization_id, member_id, invitation_id, token_hash, expires_at, created_at)
				values (:id, :org, :member, :invitation, :hash, :expires, :now)
				""")
			.param("id", UUID.randomUUID())
			.param("org", organizationId)
			.param("member", memberId)
			.param("invitation", invitationId)
			.param("hash", tokenHash)
			.param("expires", Db.ts(expiresAt))
			.param("now", Db.ts(now))
			.update();
	}

	/** The claim session (live, member still ACTIVE) joined with what the preview shows. */
	Optional<ClaimView> findClaim(byte[] sessionHash, Instant now) {
		return this.jdbc.sql(CLAIM_SELECT + " where s.token_hash = :hash and s.expires_at > :now and m.status = 'ACTIVE'")
			.param("hash", sessionHash)
			.param("now", Db.ts(now))
			.query(InvitationRepository::claim)
			.optional();
	}

	Optional<ClaimView> findClaimByMember(UUID organizationId, UUID memberId, Instant expiresAt) {
		return this.jdbc.sql("""
				select o.id as organization_id, m.id as member_id, o.name as organization_name, o.primary_color,
				       m.first_name, m.last_name, m.membership_number, m.valid_until, cast(:expires as timestamptz) as expires_at
				from member m join organization o on o.id = m.organization_id
				where m.id = :member and m.organization_id = :org
				""")
			.param("member", memberId)
			.param("org", organizationId)
			.param("expires", Db.ts(expiresAt))
			.query(InvitationRepository::claim)
			.optional();
	}

	private static final String CLAIM_SELECT = """
			select o.id as organization_id, m.id as member_id, o.name as organization_name, o.primary_color,
			       m.first_name, m.last_name, m.membership_number, m.valid_until, s.expires_at
			from claim_session s
			join member m on m.id = s.member_id and m.organization_id = s.organization_id
			join organization o on o.id = s.organization_id
			""";

	private static ClaimView claim(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
		return new ClaimView(Db.uuid(rs, "organization_id"), Db.uuid(rs, "member_id"), rs.getString("organization_name"),
				rs.getString("primary_color"), rs.getString("first_name"), rs.getString("last_name"),
				rs.getString("membership_number"), rs.getObject("valid_until", LocalDate.class),
				Db.instant(rs, "expires_at"));
	}

	/** Ends every claim session of the member (revocation/reissue): the cookie holders lose access at once. */
	int deleteSessions(UUID organizationId, UUID memberId) {
		return this.jdbc.sql("delete from claim_session where organization_id = :org and member_id = :member")
			.param("org", organizationId)
			.param("member", memberId)
			.update();
	}

	int purge(Instant now, Instant claimSessionsBefore) {
		return this.jdbc.sql("delete from claim_session where expires_at < :before")
			.param("before", Db.ts(claimSessionsBefore))
			.update();
	}

	/**
	 * Members of the organisation with the state of their latest invitation and email job, newest first by name.
	 * The state is derived in SQL so the filter and the page counts agree.
	 */
	RowPage rows(UUID organizationId, String query, String state, Instant now, int page, int size) {
		String search = (query == null || query.isBlank()) ? ""
				: " and (lower(m.first_name || ' ' || m.last_name) like :q escape '\\'"
						+ " or lower(m.last_name || ' ' || m.first_name) like :q escape '\\'"
						+ " or lower(m.membership_number) like :q escape '\\'"
						+ " or lower(coalesce(m.email, '')) like :q escape '\\')";
		String base = """
				with base as (
				  select m.id, m.membership_number, m.first_name, m.last_name, m.status as member_status,
				         (m.email is not null and m.email <> '') as has_email,
				         li.status as inv_status, li.expires_at as inv_expires, li.created_at as inv_created,
				         lj.status as job_status, lj.created_at as job_created
				  from member m
				  left join lateral (
				      select i.status, i.expires_at, i.created_at from invitation i
				      where i.organization_id = m.organization_id and i.member_id = m.id
				      order by i.created_at desc, i.id limit 1) li on true
				  left join lateral (
				      select j.status, j.created_at from outbox_job j
				      where j.organization_id = m.organization_id and j.member_id = m.id
				        and j.job_type = 'MEMBER_INVITATION_EMAIL'
				      order by j.created_at desc, j.id limit 1) lj on true
				  where m.organization_id = :org""" + search + """
				), s as (
				  select *, case
				    when job_status in ('QUEUED', 'PROCESSING') then 'QUEUED'
				    when job_status = 'FAILED' and (inv_created is null or job_created > inv_created) then 'FAILED'
				    when inv_status = 'PENDING' and inv_expires > :now then 'PENDING'
				    when inv_status = 'PENDING' then 'EXPIRED'
				    when inv_status is not null then inv_status
				    else 'NOT_INVITED' end as state
				  from base
				)
				""";
		String filter = state == null ? "" : " where state = :state";
		JdbcClient.StatementSpec count = this.jdbc.sql(base + "select count(*) from s" + filter)
			.param("org", organizationId)
			.param("now", Db.ts(now));
		JdbcClient.StatementSpec select = this.jdbc.sql(base + """
				select id, membership_number, first_name, last_name, member_status, has_email, state, inv_expires, inv_created
				from s""" + filter + " order by lower(last_name), lower(first_name), id limit :limit offset :offset")
			.param("org", organizationId)
			.param("now", Db.ts(now))
			.param("limit", size)
			.param("offset", (long) page * size);
		if (!search.isEmpty()) {
			String like = "%" + escapeLike(query.strip().toLowerCase()) + "%";
			count = count.param("q", like);
			select = select.param("q", like);
		}
		if (state != null) {
			count = count.param("state", state);
			select = select.param("state", state);
		}
		long total = count.query(Long.class).single();
		List<Row> items = select.query((rs, n) -> new Row(Db.uuid(rs, "id"), rs.getString("membership_number"),
				rs.getString("first_name"), rs.getString("last_name"), rs.getString("member_status"),
				rs.getBoolean("has_email"), rs.getString("state"), Db.instant(rs, "inv_expires"),
				Db.instant(rs, "inv_created")))
			.list();
		return new RowPage(items, total);
	}

	private static String escapeLike(String value) {
		return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
	}

}
