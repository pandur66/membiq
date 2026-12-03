package pt.layerone.membiq;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Map;
import java.util.Random;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import pt.layerone.membiq.identity.Role;

class OrganizationIntegrationTests extends AbstractIntegrationTest {

	private static byte[] image(String format, int width, int height) throws Exception {
		BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ImageIO.write(img, format, out);
		return out.toByteArray();
	}

	private ResultActions upload(MockHttpSession session, byte[] bytes, String name) throws Exception {
		return mvc.perform(multipart(HttpMethod.PUT, "/api/v1/admin/organization/logo")
			.file(new MockMultipartFile("file", name, "application/octet-stream", bytes)).with(csrf()).session(session));
	}

	private MockHttpSession admin(Org org) throws Exception {
		return fullSession(newUser(org, Role.ADMIN)).session();
	}

	@Test
	void readsAndUpdatesOwnOrganisationAndAudits() throws Exception {
		Org org = newOrg();
		MockHttpSession session = admin(org);
		getJson("/api/v1/admin/organization", session).andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(org.id().toString())).andExpect(jsonPath("$.name").value(org.name()))
			.andExpect(jsonPath("$.primaryColor").value("#0B6E69")).andExpect(jsonPath("$.hasLogo").value(false));
		patchJson("/api/v1/admin/organization", Map.of("name", "Associação Nova", "legalName", "Associação Nova, CRL",
				"primaryColor", "#1a2b3c", "contactEmail", "geral@example.test", "websiteUrl", "https://example.test",
				"timezone", "Europe/Lisbon"), session)
			.andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Associação Nova"))
			.andExpect(jsonPath("$.primaryColor").value("#1A2B3C")).andExpect(jsonPath("$.legalName").value("Associação Nova, CRL"));
		// Empty string clears an optional field; absent keeps it.
		patchJson("/api/v1/admin/organization", Map.of("legalName", ""), session).andExpect(status().isOk())
			.andExpect(jsonPath("$.legalName").doesNotExist()).andExpect(jsonPath("$.name").value("Associação Nova"));
		assertThat(auditCount(org.id(), "ORGANIZATION_UPDATED")).isEqualTo(2);
		// An update that changes nothing is not audited.
		patchJson("/api/v1/admin/organization", Map.of("name", "Associação Nova"), session).andExpect(status().isOk());
		assertThat(auditCount(org.id(), "ORGANIZATION_UPDATED")).isEqualTo(2);
	}

	@Test
	void invalidValuesAreRejectedWithFieldErrors() throws Exception {
		MockHttpSession session = admin(newOrg());
		patchJson("/api/v1/admin/organization", Map.of("primaryColor", "red", "contactEmail", "nope",
				"websiteUrl", "javascript:alert(1)"), session)
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.fieldErrors.length()").value(3));
		patchJson("/api/v1/admin/organization", Map.of("name", "  "), session).andExpect(status().isBadRequest());
		patchJson("/api/v1/admin/organization", Map.of("timezone", "Mars/Olympus"), session).andExpect(status().isBadRequest());
	}

	@Test
	void logoIsValidatedReencodedAndServedAsPng() throws Exception {
		Org org = newOrg();
		MockHttpSession session = admin(org);
		upload(session, image("png", 64, 64), "logo.png").andExpect(status().isOk()).andExpect(jsonPath("$.hasLogo").value(true))
			.andExpect(jsonPath("$.logoUrl").value("/api/v1/admin/organization/logo"));
		byte[] served = getJson("/api/v1/admin/organization/logo", session).andExpect(status().isOk())
			.andReturn().getResponse().getContentAsByteArray();
		assertThat(served[0] & 0xFF).isEqualTo(0x89);
		assertThat((char) served[1]).isEqualTo('P');
		// JPEG input is accepted and stored as PNG; the previous asset is removed.
		upload(session, image("jpg", 40, 40), "logo.jpg").andExpect(status().isOk());
		assertThat(count("select count(*) from organization_asset where organization_id = ?", org.id())).isEqualTo(1);
		mvc.perform(delete("/api/v1/admin/organization/logo").with(csrf()).session(session)).andExpect(status().isNoContent());
		getJson("/api/v1/admin/organization/logo", session).andExpect(status().isNotFound());
		assertThat(count("select count(*) from organization_asset where organization_id = ?", org.id())).isZero();
	}

	@Test
	void unsafeOrOversizedLogosAreRejected() throws Exception {
		MockHttpSession session = admin(newOrg());
		byte[] svg = "<svg xmlns='http://www.w3.org/2000/svg'><script>alert(1)</script></svg>".getBytes();
		upload(session, svg, "logo.svg").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_IMAGE"));
		// A PNG header followed by garbage is not an image.
		byte[] fake = new byte[2000];
		new Random(1).nextBytes(fake);
		System.arraycopy(image("png", 20, 20), 0, fake, 0, 16);
		upload(session, fake, "fake.png").andExpect(status().isBadRequest());
		byte[] big = new byte[600 * 1024];
		System.arraycopy(image("png", 20, 20), 0, big, 0, 16);
		upload(session, big, "big.png").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("IMAGE_TOO_LARGE"));
		upload(session, image("png", 2100, 20), "wide.png").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_IMAGE_SIZE"));
		upload(session, image("png", 8, 8), "tiny.png").andExpect(status().isBadRequest());
		upload(session, new byte[0], "empty.png").andExpect(status().isBadRequest());
	}

	@Test
	void organisationsCannotSeeOrChangeEachOther() throws Exception {
		Org a = newOrg();
		Org b = newOrg();
		MockHttpSession sessionA = admin(a);
		MockHttpSession sessionB = admin(b);
		upload(sessionA, image("png", 64, 64), "logo.png").andExpect(status().isOk());
		// B never sees A's logo, even though one exists; B's own state is untouched.
		getJson("/api/v1/admin/organization/logo", sessionB).andExpect(status().isNotFound());
		getJson("/api/v1/admin/organization", sessionB).andExpect(jsonPath("$.id").value(b.id().toString()))
			.andExpect(jsonPath("$.hasLogo").value(false));
		// A client-supplied organisation id is ignored: the PATCH changes B only.
		patchJson("/api/v1/admin/organization?organizationId=" + a.id(),
				Map.of("name", "Nome de B", "organizationId", a.id().toString(), "id", a.id().toString()), sessionB)
			.andExpect(status().isOk());
		assertThat(organizations.findById(a.id()).orElseThrow().name()).isEqualTo(a.name());
		assertThat(organizations.findById(b.id()).orElseThrow().name()).isEqualTo("Nome de B");
		mvc.perform(delete("/api/v1/admin/organization/logo").with(csrf()).session(sessionB)).andExpect(status().isNoContent());
		assertThat(organizations.findById(a.id()).orElseThrow().logoAssetId()).isNotNull();
	}

}
