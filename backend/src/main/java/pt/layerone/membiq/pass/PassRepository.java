package pt.layerone.membiq.pass;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.layerone.membiq.common.Db;

/** Plain SQL; every statement takes {@code organization_id} (AGENTS.md M1 conventions). */
@Repository
class PassRepository {

	record PassRow(UUID id, UUID organizationId, UUID memberId, WalletType provider, String integration, String status,
			String serialNumber, String providerPassId) {
	}

	record PassDetail(UUID id, WalletType provider, String integration, String status, Instant issuedAt,
			Instant revokedAt, Instant lastProviderSyncAt, String providerErrorCode, String credentialStatus,
			Instant credentialCreatedAt, Instant credentialLastUsedAt) {
	}

	/** A pass whose wallet state differs from what the member's current status requires. */
	record SyncCandidate(UUID id, UUID organizationId, WalletType provider, String providerPassId, String status,
			String memberStatus) {
	}

	private final JdbcClient jdbc;

	PassRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	Optional<PassRow> findLive(UUID organizationId, UUID memberId, WalletType provider) {
		return this.jdbc.sql(SELECT + """
				where organization_id = :org and member_id = :member and provider = :provider
				  and status in ('PENDING', 'ACTIVE', 'EXPIRED')
				""")
			.param("org", organizationId)
			.param("member", memberId)
			.param("provider", provider.name())
			.query(PassRepository::row)
			.optional();
	}

	List<PassRow> findLiveForMember(UUID organizationId, UUID memberId) {
		return this.jdbc.sql(SELECT + """
				where organization_id = :org and member_id = :member and status in ('PENDING', 'ACTIVE', 'EXPIRED')
				order by issued_at, id for update
				""")
			.param("org", organizationId)
			.param("member", memberId)
			.query(PassRepository::row)
			.list();
	}

	/** Inserts a PENDING pass; empty when the member already has a live pass for the wallet (concurrent claim). */
	Optional<UUID> insertPending(UUID organizationId, UUID memberId, WalletType provider, String integration,
			String serialNumber, Instant now) {
		UUID id = UUID.randomUUID();
		int rows = this.jdbc.sql("""
				insert into digital_pass (id, organization_id, member_id, provider, integration, status, serial_number,
				    issued_at, updated_at)
				values (:id, :org, :member, :provider, :integration, 'PENDING', :serial, :now, :now)
				on conflict do nothing
				""")
			.param("id", id)
			.param("org", organizationId)
			.param("member", memberId)
			.param("provider", provider.name())
			.param("integration", integration)
			.param("serial", serialNumber)
			.param("now", Db.ts(now))
			.update();
		return rows == 1 ? Optional.of(id) : Optional.empty();
	}

	void insertCredential(UUID organizationId, UUID passId, byte[] tokenHash, Instant now) {
		this.jdbc.sql("""
				insert into validation_credential (id, organization_id, digital_pass_id, token_hash, status, created_at)
				values (:id, :org, :pass, :hash, 'ACTIVE', :now)
				""")
			.param("id", UUID.randomUUID())
			.param("org", organizationId)
			.param("pass", passId)
			.param("hash", tokenHash)
			.param("now", Db.ts(now))
			.update();
	}

	void markActive(UUID organizationId, UUID passId, String providerPassId, Instant now) {
		this.jdbc.sql("""
				update digital_pass set status = 'ACTIVE', provider_pass_id = :ppid, provider_error_code = null,
				    last_provider_sync_at = :now, updated_at = :now
				where id = :id and organization_id = :org
				""")
			.param("ppid", providerPassId)
			.param("now", Db.ts(now))
			.param("id", passId)
			.param("org", organizationId)
			.update();
	}

	void markError(UUID organizationId, UUID passId, String code, Instant now) {
		this.jdbc.sql("""
				update digital_pass set status = 'ERROR', provider_error_code = :code, updated_at = :now
				where id = :id and organization_id = :org
				""")
			.param("code", code)
			.param("now", Db.ts(now))
			.param("id", passId)
			.param("org", organizationId)
			.update();
		revokeCredentials(organizationId, passId, now);
	}

	/** Revokes the pass and its credentials in the same transaction: the QR stops validating immediately. */
	void revoke(UUID organizationId, UUID passId, String errorCode, Instant now) {
		this.jdbc.sql("""
				update digital_pass set status = 'REVOKED', revoked_at = :now, updated_at = :now,
				    provider_error_code = :code
				where id = :id and organization_id = :org and status in ('PENDING', 'ACTIVE', 'EXPIRED')
				""")
			.param("now", Db.ts(now))
			.param("code", errorCode)
			.param("id", passId)
			.param("org", organizationId)
			.update();
		revokeCredentials(organizationId, passId, now);
	}

	private void revokeCredentials(UUID organizationId, UUID passId, Instant now) {
		this.jdbc.sql("""
				update validation_credential set status = 'REVOKED', revoked_at = :now
				where digital_pass_id = :pass and organization_id = :org and status = 'ACTIVE'
				""")
			.param("now", Db.ts(now))
			.param("pass", passId)
			.param("org", organizationId)
			.update();
	}

	void recordSyncSuccess(UUID organizationId, UUID passId, String status, Instant now) {
		this.jdbc.sql("""
				update digital_pass set status = :status, provider_error_code = null, last_provider_sync_at = :now,
				    updated_at = :now
				where id = :id and organization_id = :org
				""")
			.param("status", status)
			.param("now", Db.ts(now))
			.param("id", passId)
			.param("org", organizationId)
			.update();
	}

	void recordSyncError(UUID organizationId, UUID passId, String code, Instant now) {
		this.jdbc.sql("""
				update digital_pass set provider_error_code = :code, updated_at = :now
				where id = :id and organization_id = :org
				""")
			.param("code", code)
			.param("now", Db.ts(now))
			.param("id", passId)
			.param("org", organizationId)
			.update();
	}

	/** The pass list of one member of the organisation, newest first, with the state of each pass's current credential. */
	List<PassDetail> details(UUID organizationId, UUID memberId) {
		return this.jdbc.sql("""
				select p.id, p.provider, p.integration, p.status, p.issued_at, p.revoked_at, p.last_provider_sync_at,
				       p.provider_error_code, c.status as credential_status, c.created_at as credential_created_at,
				       c.last_used_at as credential_last_used_at
				from digital_pass p
				left join lateral (
				    select vc.status, vc.created_at, vc.last_used_at from validation_credential vc
				    where vc.digital_pass_id = p.id and vc.organization_id = p.organization_id
				    order by vc.created_at desc, vc.id limit 1) c on true
				where p.organization_id = :org and p.member_id = :member
				order by p.issued_at desc, p.id
				""")
			.param("org", organizationId)
			.param("member", memberId)
			.query((rs, n) -> new PassDetail(Db.uuid(rs, "id"), WalletType.valueOf(rs.getString("provider")),
					rs.getString("integration"), rs.getString("status"), Db.instant(rs, "issued_at"),
					Db.instant(rs, "revoked_at"), Db.instant(rs, "last_provider_sync_at"),
					rs.getString("provider_error_code"), rs.getString("credential_status"),
					Db.instant(rs, "credential_created_at"), Db.instant(rs, "credential_last_used_at")))
			.list();
	}

	/**
	 * Passes whose wallet state must follow the member: ACTIVE passes of expired/terminated members become EXPIRED
	 * (the QR already fails validation; this mirrors it at the provider) and EXPIRED passes of reinstated members
	 * become ACTIVE again. SUSPENDED is left alone (reversible, validation is live). Rows are locked so concurrent
	 * instances do not both call the provider.
	 */
	List<SyncCandidate> syncCandidates(int limit) {
		return this.jdbc.sql("""
				select p.id, p.organization_id, p.provider, p.provider_pass_id, p.status, m.status as member_status
				from digital_pass p
				join member m on m.id = p.member_id and m.organization_id = p.organization_id
				where p.provider_pass_id is not null
				  and ((p.status = 'ACTIVE' and m.status in ('EXPIRED', 'TERMINATED'))
				    or (p.status = 'EXPIRED' and m.status = 'ACTIVE'))
				order by p.updated_at, p.id
				limit :limit
				for update of p skip locked
				""")
			.param("limit", limit)
			.query((rs, n) -> new SyncCandidate(Db.uuid(rs, "id"), Db.uuid(rs, "organization_id"),
					WalletType.valueOf(rs.getString("provider")), rs.getString("provider_pass_id"),
					rs.getString("status"), rs.getString("member_status")))
			.list();
	}

	private static final String SELECT = """
			select id, organization_id, member_id, provider, integration, status, serial_number, provider_pass_id
			from digital_pass\s""";

	private static PassRow row(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
		return new PassRow(Db.uuid(rs, "id"), Db.uuid(rs, "organization_id"), Db.uuid(rs, "member_id"),
				WalletType.valueOf(rs.getString("provider")), rs.getString("integration"), rs.getString("status"),
				rs.getString("serial_number"), rs.getString("provider_pass_id"));
	}

}
