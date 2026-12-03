package pt.layerone.membiq.identity;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/users")
class UserAdminController {

	record CreateUserRequest(
			@NotBlank(message = "Indique o email.") @Email(message = "Indique um email válido.") @Size(max = 254) String email,
			@NotBlank(message = "Indique o nome.") @Size(max = 120) String displayName,
			@NotNull(message = "Indique a função.") Role role) {
	}

	private final UserAdminService service;

	private final CurrentUser currentUser;

	UserAdminController(UserAdminService service, CurrentUser currentUser) {
		this.service = service;
		this.currentUser = currentUser;
	}

	@GetMapping
	List<UserRepository.OrgUser> list() {
		return this.service.list(this.currentUser.require().organizationId());
	}

	@PostMapping
	@PreAuthorize("hasRole('OWNER')")
	@ResponseStatus(HttpStatus.CREATED)
	UserRepository.OrgUser create(@Valid @RequestBody CreateUserRequest request) {
		return this.service.create(this.currentUser.require(), request.email(), request.displayName(), request.role());
	}

	@PostMapping("/{userId}/mfa/reset")
	@PreAuthorize("hasRole('OWNER')")
	ResponseEntity<Void> resetMfa(@PathVariable UUID userId) {
		this.service.resetMfa(this.currentUser.require(), userId);
		return ResponseEntity.noContent().build();
	}

}
