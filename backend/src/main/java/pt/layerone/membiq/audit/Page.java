package pt.layerone.membiq.audit;

import java.util.List;

/** Generic page envelope used by list endpoints. */
public record Page<T>(List<T> items, int page, int size, long totalItems, int totalPages) {

	public Page(List<T> items, int page, int size, long totalItems) {
		this(items, page, size, totalItems, (int) Math.ceil((double) totalItems / size));
	}

}
