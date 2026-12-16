package dev.heimdall.security;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import dev.heimdall.user.SessionLogin;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * The account chooser, like Google's "Choose an account": when an app sends a browser that is already signed in at
 * Heimdall to /oauth2/authorize, it first sees /choose ("Continue as Rhea" / "Use another account") instead of being
 * signed in to the app silently.
 *
 * <ul>
 * <li>Not shown right after the person typed their password for this very request (they just chose), nor for
 * {@code prompt=none} (the app asked for no page at all; Spring answers it).</li>
 * <li>"Continue" marks this exact authorization request as chosen in the session, once; the browser repeats it.</li>
 * <li>{@code prompt=login}: Heimdall forgets the session and asks for the password again.</li>
 * </ul>
 */
public class AccountChooser extends OncePerRequestFilter {

	public static final String PAGE = "/choose";
	public static final String AUTHORIZE = "/oauth2/authorize";
	private static final String CHOSEN = AccountChooser.class.getName() + ".chosen";
	private static final int MAX_CHOSEN = 20;

	private final SessionLogin login;

	public AccountChooser(SessionLogin login) {
		this.login = login;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		// Only the app's request itself (GET with client_id), not the consent page's POST back.
		return !"GET".equals(request.getMethod()) || !AUTHORIZE.equals(request.getRequestURI())
				|| request.getParameter("client_id") == null;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		Authentication auth = SecurityContextHolder.getContext().getAuthentication();
		boolean signedIn = auth != null && auth.isAuthenticated() && auth.getClass() == UsernamePasswordAuthenticationToken.class
				&& request.getSession(false) != null;
		Set<String> prompt = Set.of(String.valueOf(request.getParameter("prompt")).split(" "));
		if (!signedIn || prompt.contains("none") || takeChosen(request.getSession(false), request.getQueryString())) {
			chain.doFilter(request, response);
			return;
		}
		if (prompt.contains("login")) {
			// Ask for the password again: without a session the authorization server sends the browser to /login and
			// comes back here afterwards (then marked chosen by the sign-in).
			login.signOut(request);
			chain.doFilter(request, response);
			return;
		}
		String target = request.getRequestURI() + "?" + request.getQueryString();
		response.sendRedirect(PAGE + "?continue=" + URLEncoder.encode(target, StandardCharsets.UTF_8));
	}

	/**
	 * Whether {@code next} is Heimdall's own authorization endpoint: a path starting with /oauth2/authorize?, so never
	 * another host (an absolute URL or "//host" cannot start with it).
	 */
	public static boolean isAuthorizeRequest(String next) {
		return next != null && next.startsWith(AUTHORIZE + "?") && next.indexOf('\\') < 0;
	}

	/** Marks this authorization request (a path or full URL with its query) as chosen: the next pass skips the chooser. */
	@SuppressWarnings("unchecked")
	public static void markChosen(HttpSession session, String url) {
		if (session == null || url == null) {
			return;
		}
		int q = url.indexOf('?');
		if (q < 0 || !url.substring(0, q).endsWith(AUTHORIZE)) {
			return;
		}
		Set<String> chosen = (Set<String>) session.getAttribute(CHOSEN);
		chosen = chosen == null ? new HashSet<>() : new HashSet<>(chosen);
		if (chosen.size() >= MAX_CHOSEN) {
			chosen.clear();
		}
		chosen.add(fingerprint(url.substring(q + 1)));
		session.setAttribute(CHOSEN, chosen);
	}

	@SuppressWarnings("unchecked")
	private static boolean takeChosen(HttpSession session, String query) {
		if (session == null || query == null) {
			return false;
		}
		Set<String> chosen = (Set<String>) session.getAttribute(CHOSEN);
		if (chosen == null || !chosen.contains(fingerprint(query))) {
			return false;
		}
		Set<String> rest = new HashSet<>(chosen);
		rest.remove(fingerprint(query));
		session.setAttribute(CHOSEN, rest);
		return true;
	}

	private static String fingerprint(String query) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(query.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	/** client_id of an authorization request path, or null. */
	public static String clientId(String next) {
		String query = next.substring(next.indexOf('?') + 1);
		return Arrays.stream(query.split("&"))
			.filter(p -> p.startsWith("client_id="))
			.map(p -> java.net.URLDecoder.decode(p.substring("client_id=".length()), StandardCharsets.UTF_8))
			.findFirst()
			.orElse(null);
	}
}
