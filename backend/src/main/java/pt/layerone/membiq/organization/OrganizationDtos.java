package pt.layerone.membiq.organization;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

final class OrganizationDtos {

	private OrganizationDtos() {
	}

	/** PATCH body: absent = unchanged, empty string = clear (optional fields only). */
	record UpdateRequest(
			@Size(max = 120, message = "O nome não pode exceder 120 caracteres.") String name,
			@Size(max = 200, message = "A designação legal não pode exceder 200 caracteres.") String legalName,
			@Pattern(regexp = "^#[0-9A-Fa-f]{6}$", message = "Indique uma cor no formato #RRGGBB.") String primaryColor,
			@Email(message = "Indique um email válido.") @Size(max = 200, message = "Email demasiado longo.") String contactEmail,
			@Pattern(regexp = "^$|^https?://[^\\s]+$", message = "Indique um endereço http(s) válido.") @Size(max = 300, message = "Endereço demasiado longo.") String websiteUrl,
			@Pattern(regexp = "^$|^https?://[^\\s]+$", message = "Indique um endereço http(s) válido.") @Size(max = 300, message = "Endereço demasiado longo.") String partnerDirectoryUrl,
			@Size(max = 60, message = "Fuso horário inválido.") String timezone) {
	}

}
