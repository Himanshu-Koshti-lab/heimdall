package dev.heimdall.user;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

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

import dev.heimdall.web.HttpProblem;

/** Admins: every account. (Paths under /api/admin need the ADMIN role, see WebSecurityConfig.) */
@RestController
@RequestMapping("/api/admin/users")
public class UserAdminController {

	public record NewUser(String username, String email, String displayName, String credential, Role role) {
	}

	public record RoleChange(Role role) {
	}

	public record EnabledChange(boolean enabled) {
	}

	public record PasswordReset(String credential) {
	}

	private final UserStore users;
	private final LoginCrypto crypto;
	private final Clock clock;

	public UserAdminController(UserStore users, LoginCrypto crypto, Clock clock) {
		this.users = users;
		this.crypto = crypto;
		this.clock = clock;
	}

	@GetMapping
	List<UserView> list() {
		var now = clock.instant();
		return users.all().stream().map(u -> UserView.of(u, now)).toList();
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	UserView create(@RequestBody NewUser body) {
		String password = crypto.open(body.credential()).getFirst();
		Role role = body.role() == null ? Role.USER : body.role();
		return UserView.of(users.create(body.username(), body.email(), body.displayName(), password, role),
				clock.instant());
	}

	@PutMapping("/{id}/role")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void role(@PathVariable UUID id, @RequestBody RoleChange body) {
		if (body.role() == null) {
			throw HttpProblem.badRequest("role: USER or ADMIN");
		}
		users.setRole(id, body.role());
	}

	/** Disable or enable; enabling also lifts a lock after wrong passwords. */
	@PutMapping("/{id}/enabled")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void enabled(@PathVariable UUID id, @RequestBody EnabledChange body, Authentication auth) {
		if (!body.enabled() && id.toString().equals(auth.getName())) {
			throw HttpProblem.badRequest("You cannot disable your own account");
		}
		users.setEnabled(id, body.enabled());
	}

	@PutMapping("/{id}/password")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void password(@PathVariable UUID id, @RequestBody PasswordReset body) {
		users.setPassword(id, crypto.open(body.credential()).getFirst());
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void delete(@PathVariable UUID id, Authentication auth) {
		if (id.toString().equals(auth.getName())) {
			throw HttpProblem.badRequest("You cannot delete your own account");
		}
		users.delete(id);
	}
}
