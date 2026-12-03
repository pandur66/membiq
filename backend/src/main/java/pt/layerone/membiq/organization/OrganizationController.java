package pt.layerone.membiq.organization;

import jakarta.validation.Valid;
import java.io.IOException;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import pt.layerone.membiq.identity.CurrentUser;

/** The organisation is always the caller's own (from the session): there is no organisation id in any path. */
@RestController
@RequestMapping("/api/v1/admin/organization")
class OrganizationController {

	private final OrganizationService service;

	private final CurrentUser currentUser;

	OrganizationController(OrganizationService service, CurrentUser currentUser) {
		this.service = service;
		this.currentUser = currentUser;
	}

	@GetMapping
	OrganizationService.OrganizationView get() {
		return this.service.get(this.currentUser.require().organizationId());
	}

	@PatchMapping
	OrganizationService.OrganizationView update(@Valid @RequestBody OrganizationDtos.UpdateRequest request) {
		return this.service.update(this.currentUser.require(), request);
	}

	@PutMapping(path = "/logo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	OrganizationService.OrganizationView uploadLogo(@RequestParam("file") MultipartFile file) throws IOException {
		return this.service.replaceLogo(this.currentUser.require(), file.getBytes());
	}

	@DeleteMapping("/logo")
	ResponseEntity<Void> deleteLogo() {
		this.service.removeLogo(this.currentUser.require());
		return ResponseEntity.noContent().build();
	}

	@GetMapping("/logo")
	ResponseEntity<byte[]> logo() {
		OrganizationRepository.Asset asset = this.service.logo(this.currentUser.require().organizationId());
		return ResponseEntity.ok()
			.contentType(MediaType.parseMediaType(asset.contentType()))
			.cacheControl(CacheControl.noStore())
			.body(asset.data());
	}

}
