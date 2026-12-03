package pt.layerone.membiq.member;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.layerone.membiq.audit.AuditService;
import pt.layerone.membiq.audit.Page;
import pt.layerone.membiq.common.ApiException;
import pt.layerone.membiq.identity.MembiqPrincipal;
import pt.layerone.membiq.member.MemberRepository.MemberRecord;

@Service
public class MemberService {

	public record MemberView(UUID id, String membershipNumber, String firstName, String lastName, String email,
			MembershipStatus status, LocalDate validFrom, LocalDate validUntil, String externalReference,
			Instant createdAt, Instant updatedAt) {
	}

	public record EventView(UUID id, String eventType, String previousStatus, String newStatus, String reason,
			UUID performedBy, Instant createdAt) {
	}

	private final MemberRepository repository;

	private final AuditService audit;

	private final Clock clock;

	MemberService(MemberRepository repository, AuditService audit, Clock clock) {
		this.repository = repository;
		this.audit = audit;
		this.clock = clock;
	}

	@Transactional
	public MemberView create(MembiqPrincipal actor, MemberDtos.CreateRequest request) {
		validateDates(request.validFrom(), request.validUntil());
		Instant now = this.clock.instant();
		MemberRecord draft = new MemberRecord(null, request.membershipNumber().strip(), request.firstName().strip(),
				request.lastName().strip(), blankToNull(request.email()), MembershipStatus.ACTIVE, request.validFrom(),
				request.validUntil(), blankToNull(request.externalReference()), null, null);
		UUID id;
		try {
			id = this.repository.insert(actor.organizationId(), draft, actor.userId(), now);
		}
		catch (DuplicateKeyException ex) {
			throw duplicateNumber();
		}
		this.repository.insertEvent(actor.organizationId(), id, "MEMBER_CREATED", null, MembershipStatus.ACTIVE, null,
				actor.userId(), now);
		this.audit.record(actor.organizationId(), actor.userId(), "MEMBER_CREATED", "MEMBER", id,
				Map.of("newStatus", MembershipStatus.ACTIVE.name()));
		return view(find(actor.organizationId(), id));
	}

	@Transactional(readOnly = true)
	public MemberView get(UUID organizationId, UUID memberId) {
		return view(find(organizationId, memberId));
	}

	@Transactional(readOnly = true)
	public Page<MemberView> search(UUID organizationId, String query, MembershipStatus status, String sort,
			boolean descending, int page, int size) {
		MemberRepository.SearchResult result = this.repository.search(organizationId, query, status, sort,
				descending, page, size);
		return new Page<>(result.items().stream().map(MemberService::view).toList(), page, size, result.total());
	}

	@Transactional
	public MemberView update(MembiqPrincipal actor, UUID memberId, MemberDtos.UpdateRequest request) {
		MemberRecord current = find(actor.organizationId(), memberId);
		List<String> changed = new ArrayList<>();
		String number = required(request.membershipNumber(), current.membershipNumber(), "membershipNumber", changed);
		String first = required(request.firstName(), current.firstName(), "firstName", changed);
		String last = required(request.lastName(), current.lastName(), "lastName", changed);
		String email = optional(request.email(), current.email(), "email", changed);
		String external = optional(request.externalReference(), current.externalReference(), "externalReference",
				changed);
		LocalDate from = request.validFrom() == null ? current.validFrom() : request.validFrom().orElse(null);
		LocalDate until = request.validUntil() == null ? current.validUntil() : request.validUntil().orElse(null);
		if (!Objects.equals(from, current.validFrom())) {
			changed.add("validFrom");
		}
		if (!Objects.equals(until, current.validUntil())) {
			changed.add("validUntil");
		}
		validateDates(from, until);
		if (!changed.isEmpty()) {
			Instant now = this.clock.instant();
			try {
				this.repository.update(actor.organizationId(), new MemberRecord(memberId, number, first, last, email,
						current.status(), from, until, external, null, null), actor.userId(), now);
			}
			catch (DuplicateKeyException ex) {
				throw duplicateNumber();
			}
			this.audit.record(actor.organizationId(), actor.userId(), "MEMBER_UPDATED", "MEMBER", memberId,
					Map.of("fields", changed));
		}
		return view(find(actor.organizationId(), memberId));
	}

	@Transactional
	public MemberView transition(MembiqPrincipal actor, UUID memberId, MembershipStatus target, String reason) {
		MemberRecord current = find(actor.organizationId(), memberId);
		String cleanReason = blankToNull(reason);
		if (!current.status().canTransitionTo(target)) {
			throw ApiException.conflict("INVALID_STATUS_TRANSITION",
					"Não é possível passar o associado de " + label(current.status()) + " para " + label(target) + ".");
		}
		if (current.status().requiresReasonTo(target) && cleanReason == null) {
			throw ApiException.badRequest("REASON_REQUIRED", "Indique o motivo para reintegrar um associado cessado.");
		}
		Instant now = this.clock.instant();
		this.repository.updateStatus(actor.organizationId(), memberId, target, actor.userId(), now);
		this.repository.insertEvent(actor.organizationId(), memberId, "STATUS_CHANGED", current.status(), target,
				cleanReason, actor.userId(), now);
		this.audit.record(actor.organizationId(), actor.userId(), "MEMBER_STATUS_CHANGED", "MEMBER", memberId,
				Map.of("previousStatus", current.status().name(), "newStatus", target.name()));
		return view(find(actor.organizationId(), memberId));
	}

	@Transactional(readOnly = true)
	public List<EventView> events(UUID organizationId, UUID memberId) {
		find(organizationId, memberId); // 404 for other tenants' members
		return this.repository.events(organizationId, memberId)
			.stream()
			.map((e) -> new EventView(e.id(), e.eventType(), e.previousStatus(), e.newStatus(), e.reason(),
					e.performedBy(), e.createdAt()))
			.toList();
	}

	/** Cross-tenant ids behave exactly like missing ids (404), never 403: existence is not disclosed. */
	private MemberRecord find(UUID organizationId, UUID memberId) {
		return this.repository.findById(organizationId, memberId).orElseThrow(() -> ApiException.notFound("Associado"));
	}

	private static void validateDates(LocalDate from, LocalDate until) {
		if (from != null && until != null && from.isAfter(until)) {
			throw ApiException.badRequest("INVALID_VALIDITY_PERIOD",
					"A data de início não pode ser posterior à data de fim.");
		}
	}

	private static ApiException duplicateNumber() {
		return new ApiException(HttpStatus.CONFLICT, "DUPLICATE_MEMBERSHIP_NUMBER", "Número de associado repetido",
				"Já existe um associado com este número nesta organização.");
	}

	private static String required(String requested, String current, String field, List<String> changed) {
		if (requested == null) {
			return current;
		}
		String value = requested.strip();
		if (value.isEmpty()) {
			throw ApiException.badRequest("VALIDATION_ERROR", "O campo " + field + " não pode estar vazio.");
		}
		if (!value.equals(current)) {
			changed.add(field);
		}
		return value;
	}

	private static String optional(String requested, String current, String field, List<String> changed) {
		if (requested == null) {
			return current;
		}
		String value = blankToNull(requested);
		if (!Objects.equals(value, current)) {
			changed.add(field);
		}
		return value;
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}

	private static String label(MembershipStatus status) {
		return switch (status) {
			case ACTIVE -> "Ativo";
			case SUSPENDED -> "Suspenso";
			case EXPIRED -> "Expirado";
			case TERMINATED -> "Cessado";
		};
	}

	private static MemberView view(MemberRecord m) {
		return new MemberView(m.id(), m.membershipNumber(), m.firstName(), m.lastName(), m.email(), m.status(),
				m.validFrom(), m.validUntil(), m.externalReference(), m.createdAt(), m.updatedAt());
	}

}
