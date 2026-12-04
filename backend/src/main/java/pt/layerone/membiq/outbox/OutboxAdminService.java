package pt.layerone.membiq.outbox;

import java.time.Clock;
import java.util.Map;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.layerone.membiq.audit.AuditService;
import pt.layerone.membiq.audit.Page;
import pt.layerone.membiq.common.ApiException;
import pt.layerone.membiq.identity.MembiqPrincipal;
import pt.layerone.membiq.outbox.OutboxRepository.JobView;

/** Administrator view of the outbox (delivery history) and manual retry of FAILED jobs. Tenant-scoped. */
@Service
public class OutboxAdminService {

	private final OutboxRepository repository;

	private final AuditService audit;

	private final Clock clock;

	OutboxAdminService(OutboxRepository repository, AuditService audit, Clock clock) {
		this.repository = repository;
		this.audit = audit;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public Page<JobView> history(UUID organizationId, String status, int page, int size) {
		OutboxRepository.Counts result = this.repository.history(organizationId, status, page, size);
		return new Page<>(result.items(), page, size, result.total());
	}

	@Transactional
	public void retry(MembiqPrincipal actor, UUID jobId) {
		String status = this.repository.statusOf(actor.organizationId(), jobId)
			.orElseThrow(() -> ApiException.notFound("Envio"));
		if (!status.equals("FAILED")) {
			throw ApiException.conflict("NOT_FAILED", "Só é possível tentar novamente envios que falharam.");
		}
		try {
			if (!this.repository.requeueFailed(actor.organizationId(), jobId, this.clock.instant())) {
				throw ApiException.conflict("NOT_FAILED", "Só é possível tentar novamente envios que falharam.");
			}
		}
		catch (DuplicateKeyException ex) {
			throw ApiException.conflict("ALREADY_QUEUED", "O associado já tem um envio em curso.");
		}
		this.audit.record(actor.organizationId(), actor.userId(), "OUTBOX_JOB_RETRIED", "OUTBOX_JOB", jobId,
				Map.of("outcome", "REQUEUED"));
	}

}
