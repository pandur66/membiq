package pt.layerone.membiq.organization;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Clock;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.layerone.membiq.audit.AuditService;
import pt.layerone.membiq.common.ApiException;
import pt.layerone.membiq.identity.MembiqPrincipal;
import pt.layerone.membiq.organization.OrganizationRepository.OrganizationRecord;

/** Organisation settings. Every method takes the organisation id of the authenticated principal. */
@Service
public class OrganizationService {

	static final int MAX_LOGO_BYTES = 512 * 1024;

	static final int MAX_LOGO_PIXELS = 4_000_000;

	static final int MAX_LOGO_SIDE = 2000;

	private final OrganizationRepository repository;

	private final AuditService audit;

	private final Clock clock;

	OrganizationService(OrganizationRepository repository, AuditService audit, Clock clock) {
		this.repository = repository;
		this.audit = audit;
		this.clock = clock;
	}

	public record OrganizationView(UUID id, String name, String legalName, String slug, String primaryColor,
			String contactEmail, String websiteUrl, String partnerDirectoryUrl, String timezone, boolean hasLogo,
			String logoUrl) {
	}

	@Transactional(readOnly = true)
	public OrganizationView get(UUID organizationId) {
		return view(load(organizationId));
	}

	@Transactional
	public OrganizationView update(MembiqPrincipal actor, OrganizationDtos.UpdateRequest request) {
		OrganizationRecord current = load(actor.organizationId());
		List<String> changed = new ArrayList<>();
		String name = pick(request.name(), current.name(), "name", changed, false);
		String legalName = pick(request.legalName(), current.legalName(), "legalName", changed, true);
		String color = request.primaryColor() == null ? current.primaryColor() : request.primaryColor().toUpperCase();
		if (!color.equals(current.primaryColor())) {
			changed.add("primaryColor");
		}
		String contactEmail = pick(request.contactEmail(), current.contactEmail(), "contactEmail", changed, true);
		String website = pick(request.websiteUrl(), current.websiteUrl(), "websiteUrl", changed, true);
		String partnerUrl = pick(request.partnerDirectoryUrl(), current.partnerDirectoryUrl(), "partnerDirectoryUrl",
				changed, true);
		String timezone = pick(request.timezone(), current.timezone(), "timezone", changed, false);
		if (request.timezone() != null && !ZoneId.getAvailableZoneIds().contains(timezone)) {
			throw ApiException.badRequest("VALIDATION_ERROR", "Fuso horário inválido.");
		}
		if (!changed.isEmpty()) {
			this.repository.update(new OrganizationRecord(current.id(), name, legalName, current.slug(),
					current.logoAssetId(), color, contactEmail, website, partnerUrl, timezone, current.status(), null),
					this.clock.instant());
			this.audit.record(actor.organizationId(), actor.userId(), "ORGANIZATION_UPDATED", "ORGANIZATION",
					actor.organizationId(), Map.of("fields", changed));
		}
		return view(load(actor.organizationId()));
	}

	/** Validates, decodes safely and re-encodes as PNG (drops metadata and anything that is not pixels). */
	@Transactional
	public OrganizationView replaceLogo(MembiqPrincipal actor, byte[] upload) {
		byte[] png = sanitiseLogo(upload);
		this.repository.replaceLogo(actor.organizationId(), png, this.clock.instant());
		this.audit.record(actor.organizationId(), actor.userId(), "ORGANIZATION_UPDATED", "ORGANIZATION",
				actor.organizationId(), Map.of("fields", List.of("logo")));
		return view(load(actor.organizationId()));
	}

	@Transactional
	public void removeLogo(MembiqPrincipal actor) {
		this.repository.removeLogo(actor.organizationId(), this.clock.instant());
		this.audit.record(actor.organizationId(), actor.userId(), "ORGANIZATION_UPDATED", "ORGANIZATION",
				actor.organizationId(), Map.of("fields", List.of("logo")));
	}

	@Transactional(readOnly = true)
	public OrganizationRepository.Asset logo(UUID organizationId) {
		OrganizationRecord org = load(organizationId);
		if (org.logoAssetId() == null) {
			throw ApiException.notFound("Logótipo");
		}
		return this.repository.findAsset(organizationId, org.logoAssetId()).orElseThrow(() -> ApiException.notFound("Logótipo"));
	}

	static byte[] sanitiseLogo(byte[] data) {
		if (data == null || data.length == 0) {
			throw ApiException.badRequest("INVALID_IMAGE", "Selecione um ficheiro de imagem.");
		}
		if (data.length > MAX_LOGO_BYTES) {
			throw ApiException.badRequest("IMAGE_TOO_LARGE", "O logótipo não pode exceder 512 KB.");
		}
		boolean png = data.length > 8 && (data[0] & 0xFF) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G';
		boolean jpeg = data.length > 3 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8 && (data[2] & 0xFF) == 0xFF;
		if (!png && !jpeg) {
			throw ApiException.badRequest("INVALID_IMAGE", "Formato não suportado. Utilize PNG ou JPEG.");
		}
		try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
			Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
			if (!readers.hasNext()) {
				throw ApiException.badRequest("INVALID_IMAGE", "A imagem não é válida.");
			}
			ImageReader reader = readers.next();
			try {
				reader.setInput(in, true, true);
				int width = reader.getWidth(0);
				int height = reader.getHeight(0);
				if (width < 16 || height < 16 || width > MAX_LOGO_SIDE || height > MAX_LOGO_SIDE
						|| (long) width * height > MAX_LOGO_PIXELS) {
					throw ApiException.badRequest("INVALID_IMAGE_SIZE",
							"As dimensões do logótipo devem estar entre 16 e 2000 píxeis.");
				}
				BufferedImage image = reader.read(0);
				ByteArrayOutputStream out = new ByteArrayOutputStream();
				if (!ImageIO.write(image, "png", out)) {
					throw ApiException.badRequest("INVALID_IMAGE", "A imagem não é válida.");
				}
				return out.toByteArray();
			}
			finally {
				reader.dispose();
			}
		}
		catch (IOException | RuntimeException ex) {
			if (ex instanceof ApiException api) {
				throw api;
			}
			throw ApiException.badRequest("INVALID_IMAGE", "A imagem não é válida.");
		}
	}

	private OrganizationRecord load(UUID organizationId) {
		return this.repository.findById(organizationId).orElseThrow(() -> ApiException.notFound("Organização"));
	}

	/** Absent keeps the value; an empty string clears optional fields. */
	private static String pick(String requested, String current, String field, List<String> changed,
			boolean clearable) {
		if (requested == null) {
			return current;
		}
		String value = requested.strip();
		if (value.isEmpty()) {
			if (!clearable) {
				throw ApiException.badRequest("VALIDATION_ERROR", "O campo não pode estar vazio.");
			}
			value = null;
		}
		if (!java.util.Objects.equals(value, current)) {
			changed.add(field);
		}
		return value;
	}

	private static OrganizationView view(OrganizationRecord o) {
		boolean hasLogo = o.logoAssetId() != null;
		return new OrganizationView(o.id(), o.name(), o.legalName(), o.slug(), o.primaryColor(), o.contactEmail(),
				o.websiteUrl(), o.partnerDirectoryUrl(), o.timezone(), hasLogo,
				hasLogo ? "/api/v1/admin/organization/logo" : null);
	}

}
