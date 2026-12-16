package dev.heimdall.client;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** The scopes Heimdall knows and how the consent page explains them. Apps may also ask for scopes of their own. */
public final class Scopes {

	public static final String OPENID = "openid";

	public static final Map<String, String> STANDARD;
	static {
		var m = new LinkedHashMap<String, String>();
		m.put(OPENID, "Sign you in with your Heimdall account (your account id)");
		m.put("profile", "See your name and username");
		m.put("email", "See your email address");
		STANDARD = Map.copyOf(m);
	}

	private static final Pattern CUSTOM = Pattern.compile("[a-z][a-z0-9:._-]{1,59}");

	private Scopes() {
	}

	public static boolean valid(String scope) {
		return scope != null && CUSTOM.matcher(scope).matches();
	}

	public static String describe(String scope, String appName) {
		String d = STANDARD.get(scope);
		return d != null ? d : "Allow " + appName + " to use \"" + scope + "\" on your behalf";
	}
}
