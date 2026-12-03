package pt.layerone.membiq.common;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/** API error body, SPECIFICATION.md §9.8. Never carries stack traces, SQL or provider details. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiError(String type, String title, int status, String detail, String instance, String code,
		List<FieldError> fieldErrors) {

	public static final String TYPE_BASE = "https://layerone.pt/problems/";

	public record FieldError(String field, String code, String message) {
	}

	public static ApiError of(int status, String code, String title, String detail, String instance,
			List<FieldError> fieldErrors) {
		return new ApiError(TYPE_BASE + code.toLowerCase().replace('_', '-'), title, status, detail, instance, code,
				fieldErrors);
	}

}
