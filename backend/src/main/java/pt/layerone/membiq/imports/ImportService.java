package pt.layerone.membiq.imports;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import pt.layerone.membiq.audit.AuditService;
import pt.layerone.membiq.common.ApiException;
import pt.layerone.membiq.common.RateLimiter;
import pt.layerone.membiq.identity.MembiqPrincipal;
import pt.layerone.membiq.imports.ImportDtos.CommitRequest;
import pt.layerone.membiq.imports.ImportDtos.ImportView;
import pt.layerone.membiq.imports.ImportDtos.Issue;
import pt.layerone.membiq.imports.ImportDtos.PreviewRow;
import pt.layerone.membiq.imports.ImportDtos.Summary;
import pt.layerone.membiq.imports.ImportRepository.JobRecord;
import pt.layerone.membiq.imports.ImportRepository.StagedRow;
import pt.layerone.membiq.imports.MemberCsvReader.Row;
import pt.layerone.membiq.member.MemberService;
import pt.layerone.membiq.member.MemberService.ImportedMember;
import pt.layerone.membiq.member.MemberService.MemberView;
import pt.layerone.membiq.member.MembershipStatus;
import tools.jackson.databind.json.JsonMapper;

/**
 * Two-phase CSV import (SPECIFICATION.md §4.2, §9.4; plan D7, D8; ADR 0010). Preview validates and stages the accepted
 * rows; commit re-validates against the current data, applies everything in one transaction and deletes the staging.
 * The organisation is always the caller's own ({@link MembiqPrincipal}); job ids from requests are only ever looked
 * up together with it.
 */
@Service
public class ImportService {

	public enum Mode {
		CREATE_ONLY, UPDATE_MATCHING
	}

	private static final Logger log = LoggerFactory.getLogger(ImportService.class);

	private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of("text/csv", "text/plain", "application/csv",
			"application/vnd.ms-excel", "application/octet-stream");

	private final ImportRepository repository;

	private final MemberService members;

	private final AuditService audit;

	private final ImportProperties properties;

	private final TransactionTemplate tx;

	private final JsonMapper mapper;

	private final Clock clock;

	private final RateLimiter previewLimiter;

	private final RateLimiter commitLimiter;

	ImportService(ImportRepository repository, MemberService members, AuditService audit, ImportProperties properties,
			TransactionTemplate tx, JsonMapper mapper, Clock clock) {
		this.repository = repository;
		this.members = members;
		this.audit = audit;
		this.properties = properties;
		this.tx = tx;
		this.mapper = mapper;
		this.clock = clock;
		this.previewLimiter = new RateLimiter(30, java.time.Duration.ofHours(1), clock);
		this.commitLimiter = new RateLimiter(30, java.time.Duration.ofHours(1), clock);
	}

	public ImportView preview(MembiqPrincipal actor, MultipartFile file, Mode mode, MemberCsvReader.Delimiter delimiter) {
		this.previewLimiter.check("preview:" + actor.userId());
		byte[] bytes = readUpload(file);
		String filename = sanitiseFilename(file.getOriginalFilename());
		MemberCsvReader.Result parsed = new MemberCsvReader(this.properties.maxRows()).read(bytes, delimiter);
		UUID org = actor.organizationId();

		List<Issue> errors = new ArrayList<>();
		parsed.errors().forEach((e) -> errors.add(issue(e)));
		List<Issue> warnings = new ArrayList<>();
		parsed.warnings().forEach((w) -> warnings.add(issue(w)));
		Set<Integer> rejected = new TreeSet<>();
		errors.forEach((e) -> rejected.add(e.row()));

		// The same membership number twice in one file is ambiguous: every occurrence is rejected (ADR 0010).
		Map<String, List<Integer>> byNumber = new HashMap<>();
		parsed.rows().forEach((r) -> byNumber.computeIfAbsent(r.membershipNumber(), (k) -> new ArrayList<>()).add(r.number()));
		Set<Integer> duplicated = new HashSet<>();
		byNumber.values().stream().filter((l) -> l.size() > 1).forEach(duplicated::addAll);
		for (int row : duplicated) {
			errors.add(new Issue(row, "membership_number", "DUPLICATE_IN_FILE",
					"O número de associado aparece em mais do que uma linha do ficheiro."));
			rejected.add(row);
		}
		List<Row> candidates = parsed.rows().stream().filter((r) -> !duplicated.contains(r.number())).toList();

		Map<String, MemberView> existing = new HashMap<>();
		this.members.findByMembershipNumbers(org, candidates.stream().map(Row::membershipNumber).toList())
			.forEach((m) -> existing.put(m.membershipNumber(), m));

		List<StagedRow> staged = new ArrayList<>();
		for (Row row : candidates) {
			MemberView current = existing.get(row.membershipNumber());
			if (mode == Mode.CREATE_ONLY) {
				if (current != null) {
					errors.add(new Issue(row.number(), "membership_number", "MEMBERSHIP_NUMBER_EXISTS",
							"Já existe um associado com este número (modo «só criar»)."));
					rejected.add(row.number());
				}
				else {
					staged.add(stage(row, "CREATE", row.status() == null, null, null, List.of()));
				}
				continue;
			}
			if (current == null) {
				errors.add(new Issue(row.number(), "membership_number", "MEMBERSHIP_NUMBER_NOT_FOUND",
						"Não existe um associado com este número (modo «atualizar existentes»)."));
				rejected.add(row.number());
				continue;
			}
			List<String> changed = changedFields(current, row);
			String problem = updateProblem(current, row);
			if (problem != null) {
				String field = problem.equals("INVALID_VALIDITY_PERIOD") ? "valid_until" : "status";
				errors.add(new Issue(row.number(), field, problem, problem.equals("INVALID_VALIDITY_PERIOD")
						? "A data de fim é anterior à data de início do associado."
						: "Esta mudança de estado não é permitida. Reintegrar um associado cessado exige um motivo: faça-o na ficha do associado."));
				rejected.add(row.number());
				continue;
			}
			staged.add(stage(row, changed.isEmpty() ? "UNCHANGED" : "UPDATE", false, current.id(), current.updatedAt(),
					changed));
		}

		warnings.addAll(sharedEmailWarnings(org, candidates, existing));

		int create = (int) staged.stream().filter((r) -> r.action().equals("CREATE")).count();
		int update = (int) staged.stream().filter((r) -> r.action().equals("UPDATE")).count();
		int unchanged = (int) staged.stream().filter((r) -> r.action().equals("UNCHANGED")).count();
		int defaulted = (int) staged.stream().filter(StagedRow::defaultedStatus).count();
		errors.sort(java.util.Comparator.comparingInt(Issue::row).thenComparing(Issue::code));
		warnings.sort(java.util.Comparator.comparingInt(Issue::row).thenComparing(Issue::code));
		Summary summary = new Summary(create, update, unchanged, defaulted, errors, warnings);

		Instant now = this.clock.instant();
		UUID id = this.tx.execute((status) -> {
			UUID jobId = this.repository.insertJob(org, actor.userId(), filename, mode.name(), parsed.totalRows(),
					staged.size(), rejected.size(), this.mapper.writeValueAsString(summary), now,
					now.plus(this.properties.previewTtl()));
			staged.forEach((r) -> this.repository.insertRow(org, jobId, r));
			return jobId;
		});
		return get(org, id);
	}

	public ImportView get(UUID organizationId, UUID importId) {
		JobRecord job = this.repository.findJob(organizationId, importId)
			.orElseThrow(() -> ApiException.notFound("Importação"));
		return view(organizationId, job);
	}

	public ImportView commit(MembiqPrincipal actor, CommitRequest request) {
		this.commitLimiter.check("commit:" + actor.userId());
		UUID org = actor.organizationId();
		try {
			return this.tx.execute((status) -> doCommit(actor, request));
		}
		catch (MemberService.ImportConflictException ex) {
			this.tx.executeWithoutResult((s) -> this.repository.markFailed(org, request.importId(), this.clock.instant()));
			throw new ApiException(HttpStatus.CONFLICT, "IMPORT_STALE", "Pré-visualização desatualizada",
					"Os dados mudaram desde a pré-visualização. Nada foi importado: carregue o ficheiro de novo.");
		}
	}

	private ImportView doCommit(MembiqPrincipal actor, CommitRequest request) {
		UUID org = actor.organizationId();
		JobRecord job = this.repository.lockJob(org, request.importId())
			.orElseThrow(() -> ApiException.notFound("Importação"));
		if (job.status().equals("COMPLETED")) {
			return view(org, job); // a repeated commit returns the original outcome (idempotent)
		}
		if (!job.status().equals("PREVIEWED")) {
			throw ApiException.conflict("IMPORT_CONFLICT", "Esta importação já não pode ser confirmada.");
		}
		Instant now = this.clock.instant();
		if (!now.isBefore(job.expiresAt())) {
			throw ApiException.conflict("IMPORT_EXPIRED", "A pré-visualização expirou. Carregue o ficheiro de novo.");
		}
		Summary summary = readSummary(job);
		if (!request.confirmed()) {
			throw ApiException.badRequest("CONFIRMATION_REQUIRED", "Confirme a importação para continuar.");
		}
		if (job.rejectedRows() > 0 && !request.skipsRejected()) {
			throw ApiException.badRequest("REJECTED_ROWS_NOT_ACKNOWLEDGED", "Há " + job.rejectedRows()
					+ " linhas rejeitadas. Corrija o ficheiro ou confirme que pretende ignorá-las.");
		}
		if (summary.defaultedStatusRows() > 0 && !request.confirmsDefaultStatus()) {
			throw ApiException.badRequest("DEFAULT_STATUS_NOT_CONFIRMED", summary.defaultedStatusRows()
					+ " linhas não têm estado. Confirme que entram como Ativo.");
		}
		List<StagedRow> rows = this.repository.rows(org, job.id());
		if (rows.stream().noneMatch((r) -> !r.action().equals("UNCHANGED"))) {
			throw ApiException.badRequest("NOTHING_TO_IMPORT", "Não há alterações para importar.");
		}
		Map<String, MemberView> existing = new HashMap<>();
		this.members.findByMembershipNumbers(org, rows.stream().map(StagedRow::membershipNumber).toList())
			.forEach((m) -> existing.put(m.membershipNumber(), m));
		for (StagedRow row : rows) {
			MemberView current = existing.get(row.membershipNumber());
			ImportedMember data = new ImportedMember(row.membershipNumber(), row.firstName(), row.lastName(),
					row.email(), row.validUntil(), row.externalReference());
			MembershipStatus status = row.status() == null ? null : MembershipStatus.valueOf(row.status());
			switch (row.action()) {
				case "CREATE" -> {
					if (current != null) {
						throw new MemberService.ImportConflictException();
					}
					this.members.importCreate(actor, data, status == null ? MembershipStatus.ACTIVE : status);
				}
				case "UPDATE" -> {
					if (current == null || !current.id().equals(row.targetMemberId())
							|| !Objects.equals(current.updatedAt(), row.targetUpdatedAt())) {
						throw new MemberService.ImportConflictException();
					}
					this.members.importUpdate(actor, current, data, status);
				}
				default -> {
					if (current == null || !Objects.equals(current.updatedAt(), row.targetUpdatedAt())) {
						throw new MemberService.ImportConflictException();
					}
				}
			}
		}
		this.repository.deleteRows(org, job.id());
		this.repository.complete(org, job.id(), toJson(summary), now);
		this.audit.record(org, actor.userId(), "IMPORT_COMMITTED", "IMPORT_JOB", job.id(),
				Map.of("mode", job.mode(), "totalRows", job.totalRows(), "createdRows", summary.createRows(),
						"updatedRows", summary.updateRows(), "unchangedRows", summary.unchangedRows(), "skippedRows",
						job.rejectedRows()));
		return view(org, this.repository.findJob(org, job.id()).orElseThrow());
	}

	/** Deletes staged rows of expired previews. Called by a scheduled task. */
	public int purgeExpired() {
		int purged = this.repository.purgeExpired(this.clock.instant());
		if (purged > 0) {
			log.info("Purged {} staged import rows of expired previews", purged);
		}
		return purged;
	}

	// ---- helpers

	private static StagedRow stage(Row row, String action, boolean defaulted, UUID targetId, Instant targetUpdated,
			List<String> changed) {
		return new StagedRow(row.number(), action, row.membershipNumber(), row.firstName(), row.lastName(), row.email(),
				row.status() == null ? null : row.status().name(), row.validUntil(), row.externalReference(), defaulted,
				targetId, targetUpdated, changed);
	}

	private static List<String> changedFields(MemberView current, Row row) {
		List<String> changed = new ArrayList<>();
		if (!current.firstName().equals(row.firstName())) {
			changed.add("firstName");
		}
		if (!current.lastName().equals(row.lastName())) {
			changed.add("lastName");
		}
		if (!Objects.equals(current.email(), row.email())) {
			changed.add("email");
		}
		// Blank optional cells leave the value as it is (ADR 0010): they never clear data.
		if (row.validUntil() != null && !row.validUntil().equals(current.validUntil())) {
			changed.add("validUntil");
		}
		if (row.externalReference() != null && !row.externalReference().equals(current.externalReference())) {
			changed.add("externalReference");
		}
		if (row.status() != null && row.status() != current.status()) {
			changed.add("status");
		}
		return changed;
	}

	/** @return a stable error code when the row cannot be applied to the existing member, else null */
	private static String updateProblem(MemberView current, Row row) {
		LocalDate until = row.validUntil() != null ? row.validUntil() : current.validUntil();
		if (current.validFrom() != null && until != null && current.validFrom().isAfter(until)) {
			return "INVALID_VALIDITY_PERIOD";
		}
		if (row.status() != null && row.status() != current.status()
				&& (!current.status().canTransitionTo(row.status()) || current.status().requiresReasonTo(row.status()))) {
			return "STATUS_TRANSITION_NOT_ALLOWED";
		}
		return null;
	}

	/** Shared emails are warnings, never rejections (plan D7). */
	private List<Issue> sharedEmailWarnings(UUID org, List<Row> rows, Map<String, MemberView> existingByNumber) {
		Map<String, List<Row>> byEmail = new HashMap<>();
		rows.forEach((r) -> byEmail.computeIfAbsent(r.email().toLowerCase(Locale.ROOT), (k) -> new ArrayList<>()).add(r));
		Map<String, Set<String>> numbersInDb = new HashMap<>();
		this.members.findByEmails(org, byEmail.keySet())
			.forEach((m) -> numbersInDb.computeIfAbsent(m.email().toLowerCase(Locale.ROOT), (k) -> new LinkedHashSet<>())
				.add(m.membershipNumber()));
		List<Issue> warnings = new ArrayList<>();
		for (Map.Entry<String, List<Row>> entry : byEmail.entrySet()) {
			for (Row row : entry.getValue()) {
				boolean sharedInFile = entry.getValue().size() > 1;
				Set<String> others = new LinkedHashSet<>(numbersInDb.getOrDefault(entry.getKey(), Set.of()));
				others.remove(row.membershipNumber());
				if (sharedInFile || !others.isEmpty()) {
					warnings.add(new Issue(row.number(), "email", "SHARED_EMAIL",
							"Este email é partilhado com outro associado. Cada associado recebe o seu próprio convite."));
				}
			}
		}
		return warnings;
	}

	private ImportView view(UUID org, JobRecord job) {
		Summary summary = readSummary(job);
		List<PreviewRow> rows = job.status().equals("PREVIEWED")
				? this.repository.rows(org, job.id())
					.stream()
					.map((r) -> new PreviewRow(r.rowNumber(), r.action(), r.membershipNumber(), r.firstName(),
							r.lastName(), r.status(), r.changedFields()))
					.toList()
				: List.of();
		return new ImportView(job.id(), job.filename(), job.mode(), job.status(), job.totalRows(), job.acceptedRows(),
				job.rejectedRows(), summary.createRows(), summary.updateRows(), summary.unchangedRows(),
				summary.defaultedStatusRows(), job.createdAt(), job.expiresAt(), job.completedAt(), summary.errors(),
				summary.warnings(), rows);
	}

	private Summary readSummary(JobRecord job) {
		return this.mapper.readValue(job.summaryJson(), Summary.class);
	}

	private String toJson(Summary summary) {
		return this.mapper.writeValueAsString(summary);
	}

	private static Issue issue(MemberCsvReader.RowIssue i) {
		return new Issue(i.row(), i.field(), i.code(), i.message());
	}

	private byte[] readUpload(MultipartFile file) {
		if (file == null || file.isEmpty()) {
			throw ApiException.badRequest("CSV_EMPTY", "Escolha um ficheiro CSV com dados.");
		}
		if (file.getSize() > this.properties.maxBytes()) {
			throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "PAYLOAD_TOO_LARGE", "Ficheiro demasiado grande",
					"O ficheiro excede o tamanho máximo de " + (this.properties.maxBytes() / 1024) + " KB.");
		}
		String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
		String type = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT).split(";")[0].strip();
		if (!name.endsWith(".csv") || (!type.isEmpty() && !ALLOWED_CONTENT_TYPES.contains(type))) {
			throw ApiException.badRequest("FILE_TYPE_NOT_ALLOWED", "Só são aceites ficheiros .csv.");
		}
		try {
			return file.getBytes();
		}
		catch (java.io.IOException ex) {
			throw ApiException.badRequest("CSV_UNREADABLE", "Não foi possível ler o ficheiro.");
		}
	}

	/** Only the base name, without control characters, so it is safe to store and show. */
	static String sanitiseFilename(String original) {
		String name = original == null ? "" : original.replace('\\', '/');
		name = name.substring(name.lastIndexOf('/') + 1).replaceAll("\\p{Cntrl}", "").strip();
		if (name.isEmpty()) {
			return "ficheiro.csv";
		}
		return name.length() > 200 ? name.substring(0, 200) : name;
	}

}
