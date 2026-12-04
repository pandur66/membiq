package pt.layerone.membiq.validation;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.layerone.membiq.common.Db;

@Repository
class ValidationRepository {

	/** Everything the decision needs, from one lookup by token hash. */
	record Subject(UUID credentialId, String credentialStatus, Instant credentialExpiresAt, UUID passId,
			String passStatus, UUID organizationId, UUID memberId, String memberStatus, LocalDate validFrom,
			LocalDate validUntil, String firstName, String lastName, String membershipNumber,
			String organisationStatus, String timezone) {
	}

	record EventRow(UUID id, String result, String provider, Instant createdAt) {
	}

	record EventPage(List<EventRow> items, long total) {
	}

	private final JdbcClient jdbc;

	ValidationRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	Optional<Subject> findByTokenHash(byte[] tokenHash) {
		return this.jdbc.sql("""
				select c.id as credential_id, c.status as credential_status, c.expires_at as credential_expires_at,
				       p.id as pass_id, p.status as pass_status, m.organization_id, m.id as member_id,
				       m.status as member_status, m.valid_from, m.valid_until, m.first_name, m.last_name,
				       m.membership_number, o.status as organisation_status, o.timezone
				from validation_credential c
				join digital_pass p on p.id = c.digital_pass_id and p.organization_id = c.organization_id
				join member m on m.id = p.member_id and m.organization_id = p.organization_id
				join organization o on o.id = m.organization_id
				where c.token_hash = :hash
				""")
			.param("hash", tokenHash)
			.query((rs, n) -> new Subject(Db.uuid(rs, "credential_id"), rs.getString("credential_status"),
					Db.instant(rs, "credential_expires_at"), Db.uuid(rs, "pass_id"), rs.getString("pass_status"),
					Db.uuid(rs, "organization_id"), Db.uuid(rs, "member_id"), rs.getString("member_status"),
					rs.getObject("valid_from", LocalDate.class), rs.getObject("valid_until", LocalDate.class),
					rs.getString("first_name"), rs.getString("last_name"), rs.getString("membership_number"),
					rs.getString("organisation_status"), rs.getString("timezone")))
			.optional();
	}

	void recordEvent(Subject s, String result, Instant now) {
		this.jdbc.sql("""
				insert into validation_event (id, organization_id, member_id, digital_pass_id, validation_credential_id,
				    result, created_at)
				values (:id, :org, :member, :pass, :credential, :result, :now)
				""")
			.param("id", UUID.randomUUID())
			.param("org", s.organizationId())
			.param("member", s.memberId())
			.param("pass", s.passId())
			.param("credential", s.credentialId())
			.param("result", result)
			.param("now", Db.ts(now))
			.update();
		this.jdbc.sql("update validation_credential set last_used_at = :now where id = :id and organization_id = :org")
			.param("now", Db.ts(now))
			.param("id", s.credentialId())
			.param("org", s.organizationId())
			.update();
	}

	EventPage events(UUID organizationId, UUID memberId, int page, int size) {
		long total = this.jdbc.sql("select count(*) from validation_event where organization_id = :org and member_id = :member")
			.param("org", organizationId)
			.param("member", memberId)
			.query(Long.class)
			.single();
		List<EventRow> items = this.jdbc.sql("""
				select e.id, e.result, p.provider, e.created_at
				from validation_event e
				join digital_pass p on p.id = e.digital_pass_id and p.organization_id = e.organization_id
				where e.organization_id = :org and e.member_id = :member
				order by e.seq desc limit :limit offset :offset
				""")
			.param("org", organizationId)
			.param("member", memberId)
			.param("limit", size)
			.param("offset", (long) page * size)
			.query((rs, n) -> new EventRow(Db.uuid(rs, "id"), rs.getString("result"), rs.getString("provider"),
					Db.instant(rs, "created_at")))
			.list();
		return new EventPage(items, total);
	}

}
