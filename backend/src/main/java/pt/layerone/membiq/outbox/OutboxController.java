package pt.layerone.membiq.outbox;

import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pt.layerone.membiq.audit.Page;
import pt.layerone.membiq.common.ApiException;
import pt.layerone.membiq.identity.CurrentUser;
import pt.layerone.membiq.outbox.OutboxRepository.JobView;

/** Delivery history of the caller's organisation. */
@RestController
@RequestMapping("/api/v1/admin/outbox")
class OutboxController {

	private static final Pattern STATUS = Pattern.compile("QUEUED|PROCESSING|COMPLETED|FAILED");

	private final OutboxAdminService service;

	private final CurrentUser currentUser;

	OutboxController(OutboxAdminService service, CurrentUser currentUser) {
		this.service = service;
		this.currentUser = currentUser;
	}

	@GetMapping
	Page<JobView> history(@RequestParam(required = false) String status,
			@RequestParam(defaultValue = "0") @Min(0) int page,
			@RequestParam(defaultValue = "25") @Min(1) @Max(100) int size) {
		if (status != null && !STATUS.matcher(status).matches()) {
			throw ApiException.badRequest("VALIDATION_ERROR", "Estado de envio desconhecido.");
		}
		return this.service.history(this.currentUser.require().organizationId(), status, page, size);
	}

	@PostMapping("/{jobId}/retry")
	ResponseEntity<Void> retry(@PathVariable UUID jobId) {
		this.service.retry(this.currentUser.require(), jobId);
		return ResponseEntity.noContent().build();
	}

}
