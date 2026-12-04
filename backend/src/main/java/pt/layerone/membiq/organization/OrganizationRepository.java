package pt.layerone.membiq.organization;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.layerone.membiq.common.Db;

@Repository
public class OrganizationRepository {

	public record OrganizationRecord(UUID id, String name, String legalName, String slug, UUID logoAssetId,
			String primaryColor, String contactEmail, String websiteUrl, String partnerDirectoryUrl, String timezone,
			String status, Instant updatedAt) {
	}

	private final JdbcClient jdbc;

	OrganizationRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public Optional<OrganizationRecord> findById(UUID id) {
		return this.jdbc.sql("""
				select id, name, legal_name, slug, logo_asset_id, primary_color, contact_email, website_url,
				       partner_directory_url, timezone, status, updated_at
				from organization where id = :id
				""")
			.param("id", id)
			.query((rs, n) -> new OrganizationRecord(Db.uuid(rs, "id"), rs.getString("name"),
					rs.getString("legal_name"), rs.getString("slug"), Db.uuid(rs, "logo_asset_id"),
					rs.getString("primary_color"), rs.getString("contact_email"), rs.getString("website_url"),
					rs.getString("partner_directory_url"), rs.getString("timezone"), rs.getString("status"),
					Db.instant(rs, "updated_at")))
			.optional();
	}

	/** Public flows (member requests a new link) address the organisation by its public slug, never by id. */
	public Optional<OrganizationRecord> findBySlug(String slug) {
		return this.jdbc.sql("select id from organization where slug = :slug and status = 'ACTIVE'")
			.param("slug", slug)
			.query((rs, n) -> Db.uuid(rs, "id"))
			.optional()
			.flatMap(this::findById);
	}

	public UUID insert(String name, String slug, Instant now) {
		UUID id = UUID.randomUUID();
		this.jdbc.sql("""
				insert into organization (id, name, slug, created_at, updated_at) values (:id, :name, :slug, :now, :now)
				""")
			.param("id", id)
			.param("name", name)
			.param("slug", slug)
			.param("now", Db.ts(now))
			.update();
		return id;
	}

	public boolean slugExists(String slug) {
		return Boolean.TRUE.equals(this.jdbc.sql("select exists (select 1 from organization where slug = :s)")
			.param("s", slug)
			.query(Boolean.class)
			.single());
	}

	public void update(OrganizationRecord o, Instant now) {
		this.jdbc.sql("""
				update organization set name = :name, legal_name = :legalName, primary_color = :color,
				    contact_email = :contactEmail, website_url = :website, partner_directory_url = :partnerUrl,
				    timezone = :tz, updated_at = :now
				where id = :id
				""")
			.param("name", o.name())
			.param("legalName", o.legalName())
			.param("color", o.primaryColor())
			.param("contactEmail", o.contactEmail())
			.param("website", o.websiteUrl())
			.param("partnerUrl", o.partnerDirectoryUrl())
			.param("tz", o.timezone())
			.param("now", Db.ts(now))
			.param("id", o.id())
			.update();
	}

	public record Asset(String contentType, byte[] data) {
	}

	/** Tenant-scoped: the asset must belong to the organisation. */
	public Optional<Asset> findAsset(UUID organizationId, UUID assetId) {
		return this.jdbc.sql("select content_type, data from organization_asset where id = :id and organization_id = :org")
			.param("id", assetId)
			.param("org", organizationId)
			.query((rs, n) -> new Asset(rs.getString("content_type"), rs.getBytes("data")))
			.optional();
	}

	/** Stores a new logo, points the organisation at it and removes the previous asset. */
	public UUID replaceLogo(UUID organizationId, byte[] png, Instant now) {
		UUID previous = findById(organizationId).map(OrganizationRecord::logoAssetId).orElse(null);
		UUID assetId = UUID.randomUUID();
		this.jdbc.sql("""
				insert into organization_asset (id, organization_id, content_type, data, created_at)
				values (:id, :org, 'image/png', :data, :now)
				""")
			.param("id", assetId)
			.param("org", organizationId)
			.param("data", png)
			.param("now", Db.ts(now))
			.update();
		setLogo(organizationId, assetId, previous, now);
		return assetId;
	}

	public void removeLogo(UUID organizationId, Instant now) {
		UUID previous = findById(organizationId).map(OrganizationRecord::logoAssetId).orElse(null);
		setLogo(organizationId, null, previous, now);
	}

	private void setLogo(UUID organizationId, UUID assetId, UUID previous, Instant now) {
		this.jdbc.sql("update organization set logo_asset_id = :asset, updated_at = :now where id = :org")
			.param("asset", assetId)
			.param("now", Db.ts(now))
			.param("org", organizationId)
			.update();
		if (previous != null) {
			this.jdbc.sql("delete from organization_asset where id = :id and organization_id = :org")
				.param("id", previous)
				.param("org", organizationId)
				.update();
		}
	}

}
