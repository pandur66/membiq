package pt.layerone.membiq.identity;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.layerone.membiq.common.Db;

@Repository
public class UserRepository {

	public record UserRecord(UUID id, String email, String passwordHash, String displayName, String status,
			boolean mfaEnabled, int failedAttempts, Instant lockedUntil, int sessionVersion) {

		public boolean active() {
			return "ACTIVE".equals(this.status);
		}

	}

	public record Membership(UUID organizationId, Role role) {
	}

	public record OrgUser(UUID userId, String email, String displayName, Role role, String status,
			boolean mfaEnabled) {
	}

	private final JdbcClient jdbc;

	UserRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	private static final String COLUMNS = """
			id, email, password_hash, display_name, status, mfa_enabled, failed_attempts, locked_until, session_version
			""";

	private static UserRecord map(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
		return new UserRecord(Db.uuid(rs, "id"), rs.getString("email"), rs.getString("password_hash"),
				rs.getString("display_name"), rs.getString("status"), rs.getBoolean("mfa_enabled"),
				rs.getInt("failed_attempts"), Db.instant(rs, "locked_until"), rs.getInt("session_version"));
	}

	public Optional<UserRecord> findByEmail(String email) {
		return this.jdbc.sql("select " + COLUMNS + " from app_user where lower(email) = lower(:email)")
			.param("email", email)
			.query(UserRepository::map)
			.optional();
	}

	public Optional<UserRecord> findById(UUID id) {
		return this.jdbc.sql("select " + COLUMNS + " from app_user where id = :id")
			.param("id", id)
			.query(UserRepository::map)
			.optional();
	}

	public Optional<Membership> findMembership(UUID userId) {
		return this.jdbc.sql("select organization_id, role from organization_user where user_id = :u")
			.param("u", userId)
			.query((rs, n) -> new Membership(Db.uuid(rs, "organization_id"), Role.valueOf(rs.getString("role"))))
			.optional();
	}

	public UUID insertUser(String email, String passwordHash, String displayName, Instant now) {
		UUID id = UUID.randomUUID();
		this.jdbc.sql("""
				insert into app_user (id, email, password_hash, display_name, created_at, updated_at)
				values (:id, :email, :hash, :name, :now, :now)
				""")
			.param("id", id)
			.param("email", email.strip())
			.param("hash", passwordHash)
			.param("name", displayName)
			.param("now", Db.ts(now))
			.update();
		return id;
	}

	public void insertMembership(UUID organizationId, UUID userId, Role role, Instant now) {
		this.jdbc.sql("""
				insert into organization_user (id, organization_id, user_id, role, created_at)
				values (:id, :org, :user, :role, :now)
				""")
			.param("id", UUID.randomUUID())
			.param("org", organizationId)
			.param("user", userId)
			.param("role", role.name())
			.param("now", Db.ts(now))
			.update();
	}

	/**
	 * Atomically records a failed credential or MFA attempt. When the counter reaches {@code max} the account is locked
	 * until {@code lockUntil} and the counter restarts. Returns the lock expiry if the account is now locked.
	 */
	public Optional<Instant> registerFailure(UUID userId, int max, Instant lockUntil, Instant now) {
		Instant locked = this.jdbc.sql("""
				update app_user set
				    failed_attempts = case when failed_attempts + 1 >= :max then 0 else failed_attempts + 1 end,
				    locked_until = case when failed_attempts + 1 >= :max then :lockUntil else locked_until end,
				    updated_at = :now
				where id = :id
				returning locked_until
				""")
			.param("max", max)
			.param("lockUntil", Db.ts(lockUntil))
			.param("now", Db.ts(now))
			.param("id", userId)
			.query((rs, n) -> Db.instant(rs, "locked_until"))
			.optional()
			.orElse(null);
		return locked != null && locked.isAfter(now) ? Optional.of(locked) : Optional.empty();
	}

	public void registerSuccess(UUID userId, Instant now, boolean login) {
		this.jdbc.sql("""
				update app_user set failed_attempts = 0, locked_until = null, updated_at = :now,
				    last_login_at = case when :login then :now else last_login_at end
				where id = :id
				""")
			.param("now", Db.ts(now))
			.param("login", login)
			.param("id", userId)
			.update();
	}

	/** Replaces the password, clears lockout and invalidates every existing session of the user. */
	public void updatePassword(UUID userId, String passwordHash, Instant now) {
		this.jdbc.sql("""
				update app_user set password_hash = :hash, failed_attempts = 0, locked_until = null,
				    session_version = session_version + 1, updated_at = :now
				where id = :id
				""")
			.param("hash", passwordHash)
			.param("now", Db.ts(now))
			.param("id", userId)
			.update();
	}

	public void setMfaEnabled(UUID userId, boolean enabled, boolean bumpSessionVersion, Instant now) {
		this.jdbc.sql("""
				update app_user set mfa_enabled = :enabled, updated_at = :now,
				    session_version = session_version + case when :bump then 1 else 0 end
				where id = :id
				""")
			.param("enabled", enabled)
			.param("bump", bumpSessionVersion)
			.param("now", Db.ts(now))
			.param("id", userId)
			.update();
	}

	public record SessionState(String status, int sessionVersion) {
	}

	public Optional<SessionState> sessionState(UUID userId) {
		return this.jdbc.sql("select status, session_version from app_user where id = :id")
			.param("id", userId)
			.query((rs, n) -> new SessionState(rs.getString("status"), rs.getInt("session_version")))
			.optional();
	}

	public List<OrgUser> listByOrganization(UUID organizationId) {
		return this.jdbc.sql("""
				select u.id, u.email, u.display_name, u.status, u.mfa_enabled, ou.role
				from organization_user ou join app_user u on u.id = ou.user_id
				where ou.organization_id = :org order by lower(u.display_name), u.id
				""")
			.param("org", organizationId)
			.query((rs, n) -> new OrgUser(Db.uuid(rs, "id"), rs.getString("email"), rs.getString("display_name"),
					Role.valueOf(rs.getString("role")), rs.getString("status"), rs.getBoolean("mfa_enabled")))
			.list();
	}

	/** Tenant-scoped lookup: empty when the user is not a member of {@code organizationId}. */
	public Optional<OrgUser> findInOrganization(UUID organizationId, UUID userId) {
		return listByOrganization(organizationId).stream().filter((u) -> u.userId().equals(userId)).findFirst();
	}

	public boolean ownerExists() {
		return Boolean.TRUE.equals(this.jdbc.sql("select exists (select 1 from organization_user where role = 'OWNER')")
			.query(Boolean.class)
			.single());
	}

}
