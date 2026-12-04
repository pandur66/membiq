package pt.layerone.membiq.invitation;

import java.time.Duration;

import pt.layerone.membiq.mail.EmailSender.OutgoingEmail;

/** pt-PT email templates (plain text). The link is only ever placed in the body, which is never logged. */
final class EmailTemplates {

	private EmailTemplates() {
	}

	static OutgoingEmail render(String template, String organisationName, String firstName, String link, Duration ttl,
			String to, String idempotencyKey) {
		long hours = ttl.toHours();
		String validity = hours >= 1 ? hours + " horas" : ttl.toMinutes() + " minutos";
		if (InvitationService.NEW_LINK.equals(template)) {
			return new OutgoingEmail(to, "Nova ligação para o seu cartão de associado — " + organisationName, """
					Olá %s,

					Pediu uma nova ligação para aceder ao seu cartão de associado de %s.
					A ligação abaixo é válida durante %s e só pode ser aberta uma vez:

					%s

					Se não fez este pedido, pode ignorar esta mensagem.
					""".formatted(firstName, organisationName, validity, link), idempotencyKey);
		}
		return new OutgoingEmail(to, "O seu cartão de associado — " + organisationName, """
				Olá %s,

				%s preparou o seu cartão de associado digital.
				Abra a ligação abaixo para o consultar (válida durante %s e utilizável uma única vez):

				%s

				Não é necessário instalar nenhuma aplicação. Se não esperava esta mensagem, pode ignorá-la.
				""".formatted(firstName, organisationName, validity, link), idempotencyKey);
	}

}
