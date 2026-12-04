package pt.layerone.membiq.validation;

import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pt.layerone.membiq.audit.Page;
import pt.layerone.membiq.identity.CurrentUser;

/**
 * Public validation API (spec §9.6, adapted per plan D11: the token travels in the request body, never in a path).
 * There is deliberately no listing, search or lookup-by-number endpoint.
 */
@RestController
class ValidationController {

	record ValidationRequest(@NotBlank @Size(max = 200) String token) {
	}

	private final ValidationService service;

	private final CurrentUser currentUser;

	ValidationController(ValidationService service, CurrentUser currentUser) {
		this.service = service;
		this.currentUser = currentUser;
	}

	@PostMapping("/api/v1/public/validation")
	ResponseEntity<ValidationService.Result> validate(@Valid @RequestBody ValidationRequest request,
			HttpServletRequest http) {
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noStore())
			.header("X-Robots-Tag", "noindex, nofollow")
			.body(this.service.validate(request.token(), http.getRemoteAddr()));
	}

	@GetMapping("/api/v1/admin/members/{memberId}/validations")
	Page<ValidationService.EventView> history(@PathVariable UUID memberId,
			@RequestParam(defaultValue = "0") @Min(0) int page,
			@RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
		return this.service.history(this.currentUser.require().organizationId(), memberId, page, size);
	}

}
