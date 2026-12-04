package pt.layerone.membiq.common;

import java.util.List;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Maps every failure to the §9.8 error format. Unexpected errors are logged server-side and returned generically. */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

	@ExceptionHandler(ApiException.class)
	ResponseEntity<ApiError> handleApi(ApiException ex, HttpServletRequest request) {
		return respond(ex.status().value(), ex.code(), ex.title(), ex.getMessage(), request.getRequestURI(), List.of(),
				null);
	}

	@ExceptionHandler(RateLimitExceededException.class)
	ResponseEntity<ApiError> handleRateLimit(RateLimitExceededException ex, HttpServletRequest request) {
		return respond(429, "RATE_LIMITED", "Demasiados pedidos",
				"Demasiados pedidos. Tente novamente dentro de alguns instantes.", request.getRequestURI(), List.of(),
				ex.retryAfterSeconds());
	}

	@ExceptionHandler(AccessDeniedException.class)
	ResponseEntity<ApiError> handleDenied(AccessDeniedException ex, HttpServletRequest request) {
		return respond(403, "FORBIDDEN", "Acesso negado", "Não tem permissão para esta operação.",
				request.getRequestURI(), List.of(), null);
	}

	@ExceptionHandler(AuthenticationException.class)
	ResponseEntity<ApiError> handleAuthentication(AuthenticationException ex, HttpServletRequest request) {
		return respond(401, "UNAUTHENTICATED", "Autenticação necessária", "Inicie sessão para continuar.",
				request.getRequestURI(), List.of(), null);
	}

	/** Safety net for AOP-based validation ({@code @Validated}); the controllers rely on MVC's own method validation. */
	@ExceptionHandler(jakarta.validation.ConstraintViolationException.class)
	ResponseEntity<ApiError> handleConstraintViolation(jakarta.validation.ConstraintViolationException ex,
			HttpServletRequest request) {
		List<ApiError.FieldError> errors = ex.getConstraintViolations()
			.stream()
			.map((v) -> new ApiError.FieldError(v.getPropertyPath().toString(), "INVALID_VALUE", v.getMessage()))
			.toList();
		return respond(400, "VALIDATION_ERROR", "Dados inválidos", "Um ou mais campos são inválidos.",
				request.getRequestURI(), errors, null);
	}

	@ExceptionHandler(Exception.class)
	ResponseEntity<ApiError> handleUnexpected(Exception ex, HttpServletRequest request) {
		// The message is deliberately not echoed: it may contain SQL or internal details.
		log.error("Unhandled exception on {} {}", request.getMethod(), request.getRequestURI(), ex);
		return respond(500, "INTERNAL_ERROR", "Erro interno", "Ocorreu um erro inesperado. Tente novamente mais tarde.",
				request.getRequestURI(), List.of(), null);
	}

	@Override
	protected ResponseEntity<Object> handleMaxUploadSizeExceededException(
			org.springframework.web.multipart.MaxUploadSizeExceededException ex, HttpHeaders headers,
			HttpStatusCode status, WebRequest request) {
		return body(413, "PAYLOAD_TOO_LARGE", "Ficheiro demasiado grande", "O ficheiro excede o tamanho máximo permitido.",
				request, List.of(), headers);
	}

	@Override
	protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		List<ApiError.FieldError> errors = ex.getParameterValidationResults()
			.stream()
			.flatMap((r) -> r.getResolvableErrors()
				.stream()
				.map((e) -> new ApiError.FieldError(r.getMethodParameter().getParameterName(), "INVALID_VALUE",
						e.getDefaultMessage())))
			.toList();
		return body(400, "VALIDATION_ERROR", "Dados inválidos", "Um ou mais campos são inválidos.", request, errors,
				headers);
	}

	@Override
	protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		List<ApiError.FieldError> errors = ex.getBindingResult()
			.getFieldErrors()
			.stream()
			.map((e) -> new ApiError.FieldError(e.getField(), toCode(e.getCode()), e.getDefaultMessage()))
			.toList();
		return body(400, "VALIDATION_ERROR", "Dados inválidos", "Um ou mais campos são inválidos.", request, errors,
				headers);
	}

	@Override
	protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
			HttpStatusCode statusCode, WebRequest request) {
		int status = statusCode.value();
		HttpStatus resolved = HttpStatus.resolve(status);
		String code = switch (status) {
			case 400 -> "MALFORMED_REQUEST";
			case 404 -> "NOT_FOUND";
			case 405 -> "METHOD_NOT_ALLOWED";
			case 415 -> "UNSUPPORTED_MEDIA_TYPE";
			case 413 -> "PAYLOAD_TOO_LARGE";
			default -> status >= 500 ? "INTERNAL_ERROR" : "REQUEST_REJECTED";
		};
		String title = resolved != null ? resolved.getReasonPhrase() : "Erro";
		return body(status, code, title, status == 404 ? "Recurso não encontrado." : "Pedido não suportado ou inválido.",
				request, List.of(), headers);
	}

	private ResponseEntity<Object> body(int status, String code, String title, String detail, WebRequest request,
			List<ApiError.FieldError> errors, HttpHeaders headers) {
		String instance = request instanceof ServletWebRequest swr ? swr.getRequest().getRequestURI() : null;
		HttpHeaders out = new HttpHeaders();
		if (headers != null) {
			out.putAll(headers);
		}
		out.setContentType(MediaType.APPLICATION_JSON);
		out.set(HttpHeaders.CACHE_CONTROL, "no-store");
		return ResponseEntity.status(status).headers(out).body(ApiError.of(status, code, title, detail, instance, errors));
	}

	private ResponseEntity<ApiError> respond(int status, String code, String title, String detail, String instance,
			List<ApiError.FieldError> errors, Long retryAfterSeconds) {
		ResponseEntity.BodyBuilder builder = ResponseEntity.status(status)
			.contentType(MediaType.APPLICATION_JSON)
			.header(HttpHeaders.CACHE_CONTROL, "no-store");
		if (retryAfterSeconds != null) {
			builder.header(HttpHeaders.RETRY_AFTER, Long.toString(retryAfterSeconds));
		}
		return builder.body(ApiError.of(status, code, title, detail, instance, errors));
	}

	private static String toCode(String constraint) {
		if (constraint == null) {
			return "INVALID_VALUE";
		}
		return constraint.replaceAll("([a-z])([A-Z])", "$1_$2").toUpperCase();
	}

}
