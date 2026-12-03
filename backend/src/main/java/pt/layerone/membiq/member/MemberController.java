package pt.layerone.membiq.member;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pt.layerone.membiq.audit.Page;
import pt.layerone.membiq.identity.CurrentUser;

/** SPECIFICATION.md §9.3. The organisation is the caller's own, taken from the session in {@link CurrentUser}. */
@RestController
@RequestMapping("/api/v1/admin/members")
class MemberController {

	private final MemberService service;

	private final CurrentUser currentUser;

	MemberController(MemberService service, CurrentUser currentUser) {
		this.service = service;
		this.currentUser = currentUser;
	}

	@GetMapping
	Page<MemberService.MemberView> list(@RequestParam(required = false) @Size(max = 100) String q,
			@RequestParam(required = false) MembershipStatus status,
			@RequestParam(defaultValue = "lastName") String sort,
			@RequestParam(defaultValue = "asc") String direction,
			@RequestParam(defaultValue = "0") @Min(0) int page,
			@RequestParam(defaultValue = "25") @Min(1) @Max(100) int size) {
		return this.service.search(this.currentUser.require().organizationId(), q, status, sort,
				"desc".equalsIgnoreCase(direction), page, size);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	MemberService.MemberView create(@Valid @RequestBody MemberDtos.CreateRequest request) {
		return this.service.create(this.currentUser.require(), request);
	}

	@GetMapping("/{memberId}")
	MemberService.MemberView get(@PathVariable UUID memberId) {
		return this.service.get(this.currentUser.require().organizationId(), memberId);
	}

	@PatchMapping("/{memberId}")
	MemberService.MemberView update(@PathVariable UUID memberId, @Valid @RequestBody MemberDtos.UpdateRequest request) {
		return this.service.update(this.currentUser.require(), memberId, request);
	}

	@GetMapping("/{memberId}/events")
	List<MemberService.EventView> events(@PathVariable UUID memberId) {
		return this.service.events(this.currentUser.require().organizationId(), memberId);
	}

	@PostMapping("/{memberId}/activate")
	MemberService.MemberView activate(@PathVariable UUID memberId,
			@Valid @RequestBody(required = false) MemberDtos.TransitionRequest request) {
		return transition(memberId, MembershipStatus.ACTIVE, request);
	}

	@PostMapping("/{memberId}/suspend")
	MemberService.MemberView suspend(@PathVariable UUID memberId,
			@Valid @RequestBody(required = false) MemberDtos.TransitionRequest request) {
		return transition(memberId, MembershipStatus.SUSPENDED, request);
	}

	@PostMapping("/{memberId}/terminate")
	MemberService.MemberView terminate(@PathVariable UUID memberId,
			@Valid @RequestBody(required = false) MemberDtos.TransitionRequest request) {
		return transition(memberId, MembershipStatus.TERMINATED, request);
	}

	@PostMapping("/{memberId}/expire")
	MemberService.MemberView expire(@PathVariable UUID memberId,
			@Valid @RequestBody(required = false) MemberDtos.TransitionRequest request) {
		return transition(memberId, MembershipStatus.EXPIRED, request);
	}

	private MemberService.MemberView transition(UUID memberId, MembershipStatus target,
			MemberDtos.TransitionRequest request) {
		return this.service.transition(this.currentUser.require(), memberId, target,
				request == null ? null : request.reason());
	}

}
