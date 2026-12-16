package dev.heimdall.client;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** "My apps": register apps that use Heimdall for sign-in. Admins see and manage all of them. */
@RestController
@RequestMapping("/api/clients")
public class ClientController {

	private final ClientService clients;

	public ClientController(ClientService clients) {
		this.clients = clients;
	}

	@GetMapping
	List<ClientView> list(Authentication auth) {
		return clients.list(auth.getName(), admin(auth));
	}

	@GetMapping("/{id}")
	ClientView get(@PathVariable String id, Authentication auth) {
		return clients.get(id, auth.getName(), admin(auth));
	}

	/** The answer carries the client secret once (confidential apps). */
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	ClientView create(@RequestBody ClientSpec spec, Authentication auth) {
		return clients.create(spec, auth.getName());
	}

	@PutMapping("/{id}")
	ClientView update(@PathVariable String id, @RequestBody ClientSpec spec, Authentication auth) {
		return clients.update(id, spec, auth.getName(), admin(auth));
	}

	@PostMapping("/{id}/secret")
	ClientView rotate(@PathVariable String id, Authentication auth) {
		return clients.rotateSecret(id, auth.getName(), admin(auth));
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void delete(@PathVariable String id, Authentication auth) {
		clients.delete(id, auth.getName(), admin(auth));
	}

	static boolean admin(Authentication auth) {
		return auth.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
	}
}
