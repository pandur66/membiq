package pt.layerone.membiq.common;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory, per-instance fixed-window limiter (plan D14, ADR 0005). Counters reset on restart and are not shared
 * between instances; keys are hashed identifiers (never log or persist them).
 */
public class RateLimiter {

	private record Window(Instant start, int count) {
	}

	private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

	private final int limit;

	private final Duration window;

	private final Clock clock;

	public RateLimiter(int limit, Duration window, Clock clock) {
		this.limit = limit;
		this.window = window;
		this.clock = clock;
	}

	/** Counts one attempt for {@code key}; throws when the window budget is exhausted. */
	public void check(String key) {
		Instant now = this.clock.instant();
		long[] retry = { 0 };
		this.windows.compute(key, (k, current) -> {
			Window w = (current == null || !now.isBefore(current.start().plus(this.window))) ? new Window(now, 0)
					: current;
			if (w.count() >= this.limit) {
				retry[0] = Math.max(1, Duration.between(now, w.start().plus(this.window)).toSeconds() + 1);
				return w;
			}
			return new Window(w.start(), w.count() + 1);
		});
		if (retry[0] > 0) {
			throw new RateLimitExceededException(retry[0]);
		}
		if (this.windows.size() > 10_000) {
			this.windows.entrySet().removeIf((e) -> !now.isBefore(e.getValue().start().plus(this.window)));
		}
	}

	public void reset() {
		this.windows.clear();
	}

}
