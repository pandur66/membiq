package pt.layerone.membiq.member;

import java.time.LocalDate;
import java.util.Optional;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

final class MemberDtos {

	private MemberDtos() {
	}

	record CreateRequest(
			@NotBlank(message = "Indique o número de associado.") @Size(max = 64, message = "Número de associado demasiado longo.") String membershipNumber,
			@NotBlank(message = "Indique o primeiro nome.") @Size(max = 120, message = "Nome demasiado longo.") String firstName,
			@NotBlank(message = "Indique o apelido.") @Size(max = 120, message = "Apelido demasiado longo.") String lastName,
			@Email(message = "Indique um email válido.") @Size(max = 254, message = "Email demasiado longo.") String email,
			LocalDate validFrom, LocalDate validUntil,
			@Size(max = 120, message = "Referência demasiado longa.") String externalReference) {
	}

	/**
	 * PATCH body. Strings: absent = unchanged, empty = clear (optional fields). Dates: absent = unchanged, JSON null =
	 * clear. Status is never patched; it changes only through the transition endpoints.
	 */
	record UpdateRequest(
			@Size(max = 64, message = "Número de associado demasiado longo.") String membershipNumber,
			@Size(max = 120, message = "Nome demasiado longo.") String firstName,
			@Size(max = 120, message = "Apelido demasiado longo.") String lastName,
			@Email(message = "Indique um email válido.") @Size(max = 254, message = "Email demasiado longo.") String email,
			Optional<LocalDate> validFrom, Optional<LocalDate> validUntil,
			@Size(max = 120, message = "Referência demasiado longa.") String externalReference) {
	}

	record TransitionRequest(@Size(max = 500, message = "O motivo não pode exceder 500 caracteres.") String reason) {
	}

}
