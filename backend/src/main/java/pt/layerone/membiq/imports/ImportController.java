package pt.layerone.membiq.imports;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import pt.layerone.membiq.identity.CurrentUser;
import pt.layerone.membiq.imports.ImportDtos.CommitRequest;
import pt.layerone.membiq.imports.ImportDtos.ImportView;

/** SPECIFICATION.md §9.4. The organisation is the caller's own, taken from the session. */
@RestController
@RequestMapping("/api/v1/admin/imports")
class ImportController {

	private static final byte[] BOM = { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF };

	private final ImportService service;

	private final CurrentUser currentUser;

	ImportController(ImportService service, CurrentUser currentUser) {
		this.service = service;
		this.currentUser = currentUser;
	}

	/** Header only (a sample row would be imported by mistake). UTF-8 with BOM so Excel opens it correctly. */
	@GetMapping("/template")
	ResponseEntity<byte[]> template(@RequestParam(defaultValue = "comma") String delimiter) {
		char separator = "semicolon".equalsIgnoreCase(delimiter) ? ';' : ',';
		byte[] body = CsvWriter.row(MemberCsvReader.COLUMNS, separator).getBytes(StandardCharsets.UTF_8);
		byte[] withBom = new byte[BOM.length + body.length];
		System.arraycopy(BOM, 0, withBom, 0, BOM.length);
		System.arraycopy(body, 0, withBom, BOM.length, body.length);
		return ResponseEntity.ok()
			.contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
			.header(HttpHeaders.CONTENT_DISPOSITION,
					ContentDisposition.attachment().filename("membiq-modelo-associados.csv").build().toString())
			.body(withBom);
	}

	@PostMapping(path = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	ImportView preview(@RequestParam("file") MultipartFile file, @RequestParam("mode") ImportService.Mode mode,
			@RequestParam(defaultValue = "AUTO") MemberCsvReader.Delimiter delimiter) {
		return this.service.preview(this.currentUser.require(), file, mode, delimiter);
	}

	@PostMapping("/commit")
	ImportView commit(@Valid @RequestBody CommitRequest request) {
		return this.service.commit(this.currentUser.require(), request);
	}

	@GetMapping("/{importId}")
	ImportView get(@PathVariable UUID importId) {
		return this.service.get(this.currentUser.require().organizationId(), importId);
	}

}
