package dev.heimdall.user;

import java.io.IOException;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Re-reads the signed-in user on every request: a deleted or disabled account loses its session at once (also in the
 * middle of an app's sign-in), and a changed role takes effect without signing out.
 */
public class CurrentUserFilter extends OncePerRequestFilter {

	private final UserStore users;
	private final SessionLogin login;

	public CurrentUserFilter(UserStore users, SessionLogin login) {
		this.users = users;
		this.login = login;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		Authentication auth = SecurityContextHolder.getContext().getAuthentication();
		// Only browser sessions: a bearer token (userinfo) or a client's own authentication is left alone.
		if (auth != null && auth.isAuthenticated() && request.getSession(false) != null
				&& auth.getClass() == org.springframework.security.authentication.UsernamePasswordAuthenticationToken.class) {
			var user = users.byId(auth.getName()).filter(UserAccount::enabled);
			if (user.isEmpty()) {
				login.signOut(request);
			}
			else {
				String role = "ROLE_" + user.get().role().name();
				boolean same = auth.getAuthorities().stream().anyMatch(a -> role.equals(a.getAuthority()));
				if (!same) {
					login.replace(SessionLogin.authentication(user.get(), SessionLogin.signedInAt(auth)), request, response);
				}
			}
		}
		chain.doFilter(request, response);
	}
}
