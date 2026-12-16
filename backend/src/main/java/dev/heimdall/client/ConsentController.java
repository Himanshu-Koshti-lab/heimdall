package dev.heimdall.client;

import java.util.List;
import java.util.Set;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsent;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import dev.heimdall.web.HttpProblem;

/**
 * What the consent page shows. The authorization server sends the browser to /consent?client_id=…&scope=…&state=…;
 * the page asks here who the app is and what each scope means, then posts the choice to /oauth2/authorize.
 */
@RestController
public class ConsentController {

	public record ScopeInfo(String scope, String description, boolean alreadyGranted) {
	}

	public record ConsentInfo(String clientId, String clientName, String description, String homepage,
			String registeredBy, List<ScopeInfo> scopes) {
	}

	private final ClientService clients;
	private final OAuth2AuthorizationConsentService consents;

	public ConsentController(ClientService clients, OAuth2AuthorizationConsentService consents) {
		this.clients = clients;
		this.consents = consents;
	}

	@GetMapping("/api/consent")
	ConsentInfo consent(@RequestParam("client_id") String clientId, @RequestParam(defaultValue = "") String scope,
			Authentication auth) {
		var client = clients.byClientId(clientId).orElseThrow(() -> HttpProblem.notFound("Unknown app"));
		OAuth2AuthorizationConsent previous = consents.findById(client.getId(), auth.getName());
		Set<String> granted = previous == null ? Set.of() : previous.getScopes();
		var owner = clients.owner(client.getId());
		List<ScopeInfo> scopes = java.util.Arrays.stream(scope.split(" "))
			.filter(s -> !s.isBlank())
			.distinct()
			.map(s -> new ScopeInfo(s, Scopes.describe(s, client.getClientName()), granted.contains(s)))
			.toList();
		return new ConsentInfo(client.getClientId(), client.getClientName(),
				owner.map(ClientService.Owner::description).orElse(""),
				owner.map(ClientService.Owner::homepage).orElse(""),
				owner.map(ClientService.Owner::username).orElse("Heimdall"), scopes);
	}
}
