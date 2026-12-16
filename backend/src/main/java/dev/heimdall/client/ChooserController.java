package dev.heimdall.client;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import dev.heimdall.security.AccountChooser;
import dev.heimdall.user.SessionLogin;
import dev.heimdall.web.HttpProblem;
import jakarta.servlet.http.HttpServletRequest;

/**
 * The account chooser page (/choose?continue=/oauth2/authorize?…): which app is asking, then "Continue" (go on as the
 * signed-in person) or "Use another account" (sign out here, then the app's request asks for a password).
 */
@RestController
public class ChooserController {

	public record ChooserInfo(String clientId, String clientName, String homepage) {
	}

	public record Continue(String next) {
	}

	private final ClientService clients;
	private final SessionLogin login;

	public ChooserController(ClientService clients, SessionLogin login) {
		this.clients = clients;
		this.login = login;
	}

	@GetMapping("/api/choose")
	ChooserInfo info(@RequestParam("continue") String next) {
		var client = clients.byClientId(clientIdOf(next)).orElseThrow(() -> HttpProblem.notFound("Unknown app"));
		String homepage = clients.owner(client.getId()).map(ClientService.Owner::homepage).orElse("");
		return new ChooserInfo(client.getClientId(), client.getClientName(), homepage);
	}

	/** Continue as the signed-in person: this request skips the chooser once. */
	@PostMapping("/api/choose")
	Continue choose(@RequestBody Continue body, Authentication auth, HttpServletRequest request) {
		clientIdOf(body.next());
		if (auth == null) {
			throw HttpProblem.unauthorized("Sign in first");
		}
		AccountChooser.markChosen(request.getSession(false), body.next());
		return body;
	}

	/** Use another account: sign out of Heimdall; the app's request then shows the sign-in page and comes back. */
	@PostMapping("/api/choose/other")
	Continue other(@RequestBody Continue body, HttpServletRequest request) {
		clientIdOf(body.next());
		login.signOut(request);
		return body;
	}

	private static String clientIdOf(String next) {
		if (!AccountChooser.isAuthorizeRequest(next)) {
			throw HttpProblem.badRequest("Not an app's sign-in request");
		}
		String clientId = AccountChooser.clientId(next);
		if (clientId == null) {
			throw HttpProblem.badRequest("Not an app's sign-in request");
		}
		return clientId;
	}
}
