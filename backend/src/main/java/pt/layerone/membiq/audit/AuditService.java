package pt.layerone.membiq.audit;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import pt.layerone.membiq.common.Db;
import tools.jackson.databind.json.JsonMapper;

/**
 * Appends audit events. Metadata keys are allowlisted (SPECIFICATION.md §8.1): passwords, tokens, email contents and
 * personal data must never be recorded, so an unknown key is a programming error and fails loudly.
 */
@Service
public class AuditService {

	/** Allowed metadata keys. Values are short enumerations or field names, never free text from users. */
	static final Set<String> ALLOWED_KEYS = Set.of("previousStatus", "newStatus", "role", "fields", "outcome",
			"targetUserId", "recoveryCodesRemaining", "mode", "totalRows", "createdRows", "updatedRows",
			"unchangedRows", "skippedRows", "queued", "skipped", "provider", "integration", "revoked", "invitation",
			"expired", "synced");

	private final JdbcClient jdbc;

	private final JsonMapper mapper;

	private final Clock clock;

	public AuditService(JdbcClient jdbc, JsonMapper mapper, Clock clock) {
		this.jdbc = jdbc;
		this.mapper = mapper;
		this.clock = clock;
	}

	public void record(UUID organizationId, UUID actorUserId, String action, String entityType, UUID entityId,
			Map<String, Object> metadata) {
		for (String key : metadata.keySet()) {
			if (!ALLOWED_KEYS.contains(key)) {
				throw new IllegalArgumentException("Audit metadata key not allowlisted: " + key);
			}
		}
		this.jdbc.sql("""
				insert into audit_event (id, organization_id, actor_user_id, action, entity_type, entity_id, metadata, created_at)
				values (:id, :org, :actor, :action, :entityType, :entityId, cast(:metadata as jsonb), :createdAt)
				""")
			.param("id", UUID.randomUUID())
			.param("org", organizationId)
			.param("actor", actorUserId)
			.param("action", action)
			.param("entityType", entityType)
			.param("entityId", entityId)
			.param("metadata", this.mapper.writeValueAsString(metadata))
			.param("createdAt", Db.ts(this.clock.instant()))
			.update();
	}

	public record AuditEventView(UUID id, UUID actorUserId, String action, String entityType, UUID entityId,
			Map<String, Object> metadata, java.time.Instant createdAt) {
	}

	/** Always scoped to {@code organizationId}, which callers take from the authenticated membership. */
	public Page<AuditEventView> list(UUID organizationId, int page, int size) {
		long total = this.jdbc.sql("select count(*) from audit_event where organization_id = :org")
			.param("org", organizationId)
			.query(Long.class)
			.single();
		List<AuditEventView> items = this.jdbc.sql("""
				select id, actor_user_id, action, entity_type, entity_id, metadata::text as metadata, created_at
				from audit_event where organization_id = :org
				order by seq desc limit :limit offset :offset
				""")
			.param("org", organizationId)
			.param("limit", size)
			.param("offset", (long) page * size)
			.query((rs, n) -> new AuditEventView(Db.uuid(rs, "id"), Db.uuid(rs, "actor_user_id"),
					rs.getString("action"), rs.getString("entity_type"), Db.uuid(rs, "entity_id"),
					parse(rs.getString("metadata")), Db.instant(rs, "created_at")))
			.list();
		return new Page<>(items, page, size, total);
	}

	@SuppressWarnings("unchecked")
	private Map<String, Object> parse(String json) {
		return this.mapper.readValue(json, Map.class);
	}

}
