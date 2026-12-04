package pt.layerone.membiq.member;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.layerone.membiq.common.Db;

/** Every method takes {@code organizationId}: there is no query that can reach another tenant's rows (spec §6.5). */
@Repository
class MemberRepository {

	record MemberRecord(UUID id, String membershipNumber, String firstName, String lastName, String email,
			MembershipStatus status, LocalDate validFrom, LocalDate validUntil, String externalReference,
			Instant createdAt, Instant updatedAt) {
	}

	record EventRecord(UUID id, String eventType, String previousStatus, String newStatus, String reason,
			UUID performedBy, Instant createdAt) {
	}

	private static final String COLUMNS = """
			id, membership_number, first_name, last_name, email, status, valid_from, valid_until, external_reference,
			created_at, updated_at
			""";

	private static final Map<String, String> SORTS = Map.of("lastName", "lower(last_name)", "firstName",
			"lower(first_name)", "membershipNumber", "membership_number", "status", "status", "createdAt",
			"created_at");

	private final JdbcClient jdbc;

	MemberRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	private static MemberRecord map(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
		return new MemberRecord(Db.uuid(rs, "id"), rs.getString("membership_number"), rs.getString("first_name"),
				rs.getString("last_name"), rs.getString("email"), MembershipStatus.valueOf(rs.getString("status")),
				rs.getObject("valid_from", LocalDate.class), rs.getObject("valid_until", LocalDate.class),
				rs.getString("external_reference"), Db.instant(rs, "created_at"), Db.instant(rs, "updated_at"));
	}

	UUID insert(UUID organizationId, MemberRecord m, UUID actor, Instant now) {
		UUID id = UUID.randomUUID();
		this.jdbc.sql("""
				insert into member (id, organization_id, membership_number, first_name, last_name, email, status,
				    valid_from, valid_until, external_reference, created_at, updated_at, created_by, updated_by)
				values (:id, :org, :number, :first, :last, :email, :status, :from, :until, :ext, :now, :now, :actor, :actor)
				""")
			.param("id", id)
			.param("org", organizationId)
			.param("number", m.membershipNumber())
			.param("first", m.firstName())
			.param("last", m.lastName())
			.param("email", m.email())
			.param("status", m.status().name())
			.param("from", m.validFrom())
			.param("until", m.validUntil())
			.param("ext", m.externalReference())
			.param("now", Db.ts(now))
			.param("actor", actor)
			.update();
		return id;
	}

	Optional<MemberRecord> findById(UUID organizationId, UUID id) {
		return this.jdbc.sql("select " + COLUMNS + " from member where id = :id and organization_id = :org")
			.param("id", id)
			.param("org", organizationId)
			.query(MemberRepository::map)
			.optional();
	}

	List<MemberRecord> findByNumbers(UUID organizationId, java.util.Collection<String> numbers) {
		if (numbers.isEmpty()) {
			return List.of();
		}
		return this.jdbc
			.sql("select " + COLUMNS + " from member where organization_id = :org and membership_number in (:numbers)")
			.param("org", organizationId)
			.param("numbers", numbers)
			.query(MemberRepository::map)
			.list();
	}

	List<MemberRecord> findByIds(UUID organizationId, java.util.Collection<UUID> ids) {
		if (ids.isEmpty()) {
			return List.of();
		}
		return this.jdbc.sql("select " + COLUMNS + " from member where organization_id = :org and id in (:ids)")
			.param("org", organizationId)
			.param("ids", ids)
			.query(MemberRepository::map)
			.list();
	}

	List<MemberRecord> findByEmails(UUID organizationId, java.util.Collection<String> lowerCaseEmails) {
		if (lowerCaseEmails.isEmpty()) {
			return List.of();
		}
		return this.jdbc
			.sql("select " + COLUMNS + " from member where organization_id = :org and lower(email) in (:emails)")
			.param("org", organizationId)
			.param("emails", lowerCaseEmails)
			.query(MemberRepository::map)
			.list();
	}

	/** Applies imported values only if the row is still as previewed ({@code expectedUpdatedAt}); false when it is not. */
	boolean updateImported(UUID organizationId, UUID id, Instant expectedUpdatedAt, String first, String last,
			String email, LocalDate validUntil, String externalReference, UUID actor, Instant now) {
		return this.jdbc.sql("""
				update member set first_name = :first, last_name = :last, email = :email,
				    valid_until = coalesce(:until, valid_until),
				    external_reference = coalesce(:ext, external_reference),
				    updated_at = :now, updated_by = :actor
				where id = :id and organization_id = :org and updated_at = :expected
				""")
			.param("first", first)
			.param("last", last)
			.param("email", email)
			.param("until", validUntil, java.sql.Types.DATE)
			.param("ext", externalReference, java.sql.Types.VARCHAR)
			.param("now", Db.ts(now))
			.param("actor", actor)
			.param("id", id)
			.param("org", organizationId)
			.param("expected", Db.ts(expectedUpdatedAt))
			.update() == 1;
	}

	void update(UUID organizationId, MemberRecord m, UUID actor, Instant now) {
		int rows = this.jdbc.sql("""
				update member set membership_number = :number, first_name = :first, last_name = :last, email = :email,
				    valid_from = :from, valid_until = :until, external_reference = :ext, updated_at = :now,
				    updated_by = :actor
				where id = :id and organization_id = :org
				""")
			.param("number", m.membershipNumber())
			.param("first", m.firstName())
			.param("last", m.lastName())
			.param("email", m.email())
			.param("from", m.validFrom())
			.param("until", m.validUntil())
			.param("ext", m.externalReference())
			.param("now", Db.ts(now))
			.param("actor", actor)
			.param("id", m.id())
			.param("org", organizationId)
			.update();
		if (rows != 1) {
			throw new IllegalStateException("Member update affected " + rows + " rows");
		}
	}

	/**
	 * Expires ACTIVE members whose {@code valid_until} is before today in the organisation's time zone (the same rule as
	 * {@link MembershipValidity}). One statement, so concurrent runs never expire a member twice.
	 */
	List<UUID[]> expireOverdue(Instant now) {
		return this.jdbc.sql("""
				update member m set status = 'EXPIRED', updated_at = :now, updated_by = null
				from organization o
				where o.id = m.organization_id and m.status = 'ACTIVE' and m.valid_until is not null
				  and m.valid_until < (cast(:now as timestamptz) at time zone o.timezone)::date
				returning m.organization_id, m.id
				""")
			.param("now", Db.ts(now))
			.query((rs, n) -> new UUID[] { Db.uuid(rs, "organization_id"), Db.uuid(rs, "id") })
			.list();
	}

	void updateStatus(UUID organizationId, UUID id, MembershipStatus status, UUID actor, Instant now) {
		this.jdbc.sql("""
				update member set status = :status, updated_at = :now, updated_by = :actor
				where id = :id and organization_id = :org
				""")
			.param("status", status.name())
			.param("now", Db.ts(now))
			.param("actor", actor)
			.param("id", id)
			.param("org", organizationId)
			.update();
	}

	record SearchResult(List<MemberRecord> items, long total) {
	}

	SearchResult search(UUID organizationId, String query, MembershipStatus status, String sort, boolean descending,
			int page, int size) {
		StringBuilder where = new StringBuilder(" where organization_id = :org");
		Map<String, Object> params = new java.util.HashMap<>();
		params.put("org", organizationId);
		if (status != null) {
			where.append(" and status = :status");
			params.put("status", status.name());
		}
		if (query != null && !query.isBlank()) {
			where.append(" ").append("""
					and (lower(first_name || ' ' || last_name) like :q escape '\\'
					      or lower(last_name || ' ' || first_name) like :q escape '\\'
					      or lower(membership_number) like :q escape '\\'
					      or lower(coalesce(email, '')) like :q escape '\\')""");
			params.put("q", "%" + escapeLike(query.strip().toLowerCase()) + "%");
		}
		String orderColumn = SORTS.getOrDefault(sort, SORTS.get("lastName"));
		String order = " order by " + orderColumn + (descending ? " desc" : " asc") + ", id";

		JdbcClient.StatementSpec count = this.jdbc.sql("select count(*) from member" + where);
		params.forEach(count::param);
		long total = count.query(Long.class).single();

		JdbcClient.StatementSpec select = this.jdbc
			.sql("select " + COLUMNS + " from member" + where + order + " limit :limit offset :offset");
		params.forEach(select::param);
		select.param("limit", size).param("offset", (long) page * size);
		return new SearchResult(select.query(MemberRepository::map).list(), total);
	}

	static String escapeLike(String value) {
		return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
	}

	void insertEvent(UUID organizationId, UUID memberId, String eventType, MembershipStatus previous,
			MembershipStatus next, String reason, UUID actor, Instant now) {
		this.jdbc.sql("""
				insert into membership_event (id, organization_id, member_id, event_type, previous_status, new_status,
				    reason, performed_by, created_at)
				values (:id, :org, :member, :type, :previous, :next, :reason, :actor, :now)
				""")
			.param("id", UUID.randomUUID())
			.param("org", organizationId)
			.param("member", memberId)
			.param("type", eventType)
			.param("previous", previous == null ? null : previous.name())
			.param("next", next.name())
			.param("reason", reason)
			.param("actor", actor)
			.param("now", Db.ts(now))
			.update();
	}

	List<EventRecord> events(UUID organizationId, UUID memberId) {
		return this.jdbc.sql("""
				select id, event_type, previous_status, new_status, reason, performed_by, created_at
				from membership_event where organization_id = :org and member_id = :member
				order by seq desc
				""")
			.param("org", organizationId)
			.param("member", memberId)
			.query((rs, n) -> new EventRecord(Db.uuid(rs, "id"), rs.getString("event_type"),
					rs.getString("previous_status"), rs.getString("new_status"), rs.getString("reason"),
					Db.uuid(rs, "performed_by"), Db.instant(rs, "created_at")))
			.list();
	}

}
