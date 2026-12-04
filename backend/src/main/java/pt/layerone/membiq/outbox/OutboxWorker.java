package pt.layerone.membiq.outbox;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pt.layerone.membiq.mail.EmailSendException;
import pt.layerone.membiq.outbox.OutboxHandler.Job;
import pt.layerone.membiq.outbox.OutboxHandler.PermanentJobException;

/**
 * Processes outbox jobs (spec §6.6): claims with {@code SKIP LOCKED}, runs the handler outside any database
 * transaction, retries transient failures with bounded exponential backoff, and ends in FAILED (visible to
 * administrators). Logs carry job ids and error codes only, never addresses, links or message content.
 */
@Component
public class OutboxWorker {

	private static final Logger log = LoggerFactory.getLogger(OutboxWorker.class);

	private final OutboxRepository repository;

	private final Map<String, OutboxHandler> handlers;

	private final OutboxProperties properties;

	private final Clock clock;

	OutboxWorker(OutboxRepository repository, List<OutboxHandler> handlers, OutboxProperties properties, Clock clock) {
		this.repository = repository;
		this.handlers = handlers.stream().collect(Collectors.toMap(OutboxHandler::jobType, Function.identity()));
		this.properties = properties;
		this.clock = clock;
	}

	/** Scheduled by the scheduler when {@code membiq.scheduling.enabled} is true (not in tests, which call {@link #runOnce()}). */
	@Scheduled(fixedDelayString = "PT5S", initialDelayString = "PT10S")
	void tick() {
		try {
			runOnce();
		}
		catch (RuntimeException ex) {
			log.error("Outbox tick failed ({})", ex.getClass().getSimpleName());
		}
	}

	/** @return the number of jobs processed in this pass */
	public int runOnce() {
		Instant now = this.clock.instant();
		List<Job> jobs = this.repository.claim(now, now.minus(this.properties.lockTimeout()),
				this.properties.batchSize());
		for (Job job : jobs) {
			process(job);
		}
		return jobs.size();
	}

	private void process(Job job) {
		OutboxHandler handler = this.handlers.get(job.jobType());
		if (handler == null) {
			this.repository.fail(job.id(), this.clock.instant(), "UNKNOWN_JOB_TYPE");
			return;
		}
		if (job.attempt() > this.properties.maxAttempts()) {
			// Taken over from a crashed worker too many times.
			this.repository.fail(job.id(), this.clock.instant(), "ATTEMPTS_EXHAUSTED");
			return;
		}
		try {
			handler.handle(job);
			this.repository.complete(job.id(), this.clock.instant());
		}
		catch (PermanentJobException ex) {
			this.repository.fail(job.id(), this.clock.instant(), ex.code());
		}
		catch (EmailSendException ex) {
			failure(job, ex.code(), ex.permanent());
		}
		catch (RuntimeException ex) {
			log.error("Outbox job {} failed unexpectedly ({})", job.id(), ex.getClass().getSimpleName());
			failure(job, "INTERNAL_ERROR", false);
		}
	}

	private void failure(Job job, String code, boolean permanent) {
		Instant now = this.clock.instant();
		if (permanent || job.attempt() >= this.properties.maxAttempts()) {
			this.repository.fail(job.id(), now, code);
			log.warn("Outbox job {} failed permanently ({}) after {} attempts", job.id(), code, job.attempt());
			return;
		}
		Instant next = now.plus(backoff(job.attempt()));
		this.repository.scheduleRetry(job.id(), next, code);
		log.info("Outbox job {} will be retried (attempt {} failed: {})", job.id(), job.attempt(), code);
	}

	Duration backoff(int attempt) {
		long factor = 1L << Math.min(20, Math.max(0, attempt - 1));
		Duration delay = this.properties.baseBackoff().multipliedBy(factor);
		return delay.compareTo(this.properties.maxBackoff()) > 0 ? this.properties.maxBackoff() : delay;
	}

}
