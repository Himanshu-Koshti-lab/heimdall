package dev.heimdall.user;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.savedrequest.SavedRequest;
import org.springframework.stereotype.Component;

import dev.heimdall.security.AccountChooser;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * The Heimdall browser session. Signing in puts the user into the HTTP session, which both filter chains read: the
 * authorization server's (/oauth2/authorize then knows who is asking) and the UI's (/api).
 *
 * The principal's name is the user's id, so it becomes the "sub" claim apps receive and stays the same when someone
 * changes their username or email.
 */
@Component
public class SessionLogin {

	private final SecurityContextRepository contexts = new HttpSessionSecurityContextRepository();
	private final RequestCache requests = new HttpSessionRequestCache();
	private final Clock clock;

	public SessionLogin(Clock clock) {
		this.clock = clock;
	}

	/**
	 * The role, plus the password factor stamped with the sign-in time: Spring's authorization server reads it for the
	 * ID token's auth_time (and apps can use auth_time / max_age to ask for a fresh sign-in).
	 */
	public static Authentication authentication(UserAccount user, Instant signedInAt) {
		return UsernamePasswordAuthenticationToken.authenticated(user.id().toString(), null,
				List.of(new SimpleGrantedAuthority("ROLE_" + user.role().name()),
						FactorGrantedAuthority.withAuthority(FactorGrantedAuthority.PASSWORD_AUTHORITY)
							.issuedAt(signedInAt)
							.build()));
	}

	/** When this session signed in (the password factor's time). */
	public static Instant signedInAt(Authentication auth) {
		return auth.getAuthorities()
			.stream()
			.filter(FactorGrantedAuthority.class::isInstance)
			.map(a -> ((FactorGrantedAuthority) a).getIssuedAt())
			.findFirst()
			.orElseGet(Instant::now);
	}

	/** Signs in and returns where the browser goes next: the app's pending /oauth2/authorize request, else "/". */
	public String signIn(UserAccount user, HttpServletRequest request, HttpServletResponse response) {
		// A new session id at sign-in (session fixation); the saved request stays in the session.
		if (request.getSession(false) != null) {
			request.changeSessionId();
		}
		else {
			request.getSession(true);
		}
		SecurityContext context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(authentication(user, clock.instant()));
		SecurityContextHolder.setContext(context);
		contexts.saveContext(context, request, response);
		String next = next(request, response);
		// The person just typed their password for this app's request: that was their choice of account.
		AccountChooser.markChosen(request.getSession(false), next);
		return next;
	}

	/** The request that sent the browser to the sign-in page, if it was a sign-in for an app. */
	public String next(HttpServletRequest request, HttpServletResponse response) {
		SavedRequest saved = requests.getRequest(request, response);
		if (saved == null) {
			return "/";
		}
		requests.removeRequest(request, response);
		return saved.getRedirectUrl();
	}

	/** Puts a refreshed authentication (e.g. a changed role) into the session. */
	public void replace(Authentication authentication, HttpServletRequest request, HttpServletResponse response) {
		SecurityContext context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(authentication);
		SecurityContextHolder.setContext(context);
		contexts.saveContext(context, request, response);
	}

	public void signOut(HttpServletRequest request) {
		SecurityContextHolder.clearContext();
		var session = request.getSession(false);
		if (session != null) {
			session.invalidate();
		}
	}
}
