package pt.layerone.membiq.common;

import org.springframework.http.HttpStatus;

/** A deliberate, user-presentable failure. {@code detail} is pt-PT copy and must not contain secrets or internals. */
public class ApiException extends RuntimeException {

	private final HttpStatus status;

	private final String code;

	private final String title;

	public ApiException(HttpStatus status, String code, String title, String detail) {
		super(detail);
		this.status = status;
		this.code = code;
		this.title = title;
	}

	public HttpStatus status() {
		return this.status;
	}

	public String code() {
		return this.code;
	}

	public String title() {
		return this.title;
	}

	public static ApiException notFound(String what) {
		return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Não encontrado", what + " não encontrado.");
	}

	public static ApiException badRequest(String code, String detail) {
		return new ApiException(HttpStatus.BAD_REQUEST, code, "Pedido inválido", detail);
	}

	public static ApiException conflict(String code, String detail) {
		return new ApiException(HttpStatus.CONFLICT, code, "Conflito", detail);
	}

}
