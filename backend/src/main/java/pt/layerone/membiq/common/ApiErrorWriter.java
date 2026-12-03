package pt.layerone.membiq.common;

import java.io.IOException;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Writes {@link ApiError} for code that runs outside MVC (security entry points and handlers). */
@Component
public class ApiErrorWriter {

	private final JsonMapper mapper;

	public ApiErrorWriter(JsonMapper mapper) {
		this.mapper = mapper;
	}

	public void write(HttpServletRequest request, HttpServletResponse response, int status, String code, String title,
			String detail) throws IOException {
		response.setStatus(status);
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.setCharacterEncoding("UTF-8");
		response.setHeader("Cache-Control", "no-store");
		this.mapper.writeValue(response.getOutputStream(),
				ApiError.of(status, code, title, detail, request.getRequestURI(), List.of()));
	}

}
