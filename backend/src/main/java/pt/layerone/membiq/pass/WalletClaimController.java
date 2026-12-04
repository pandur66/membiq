package pt.layerone.membiq.pass;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.layerone.membiq.common.ApiException;
import pt.layerone.membiq.invitation.InvitationService;

/**
 * Public: adds the card to a wallet from a live claim session (plan D9). The session cookie is the only credential
 * and says which member and organisation; nothing is taken from the request body but the wallet name. The raw
 * validation token never appears in the response (it lives only inside the pass).
 */
@RestController
@RequestMapping("/api/v1/public/claims")
class WalletClaimController {

	record WalletLinkRequest(@NotBlank @Size(max = 20) String provider) {
	}

	private final PassService service;

	WalletClaimController(PassService service) {
		this.service = service;
	}

	@PostMapping("/wallet-link")
	ResponseEntity<PassService.WalletLink> walletLink(@Valid @RequestBody WalletLinkRequest request,
			HttpServletRequest http) {
		WalletType wallet = WalletType.parse(request.provider())
			.orElseThrow(() -> ApiException.badRequest("WALLET_UNKNOWN", "Escolha a Apple Wallet ou o Google Wallet."));
		PassService.ClaimOutcome outcome = this.service.issueForClaim(sessionCookie(http), wallet, http.getRemoteAddr());
		if (outcome.link() == null) {
			throw new ApiException(HttpStatus.BAD_GATEWAY, "WALLET_UNAVAILABLE", "Carteira indisponível",
					"Não foi possível preparar o cartão para a carteira escolhida. Tente novamente dentro de instantes.");
		}
		return ResponseEntity.ok().header("Cache-Control", "no-store").body(outcome.link());
	}

	private static String sessionCookie(HttpServletRequest http) {
		if (http.getCookies() != null) {
			for (Cookie cookie : http.getCookies()) {
				if (InvitationService.CLAIM_COOKIE.equals(cookie.getName())) {
					return cookie.getValue();
				}
			}
		}
		return null;
	}

}
