package dev.heimdall.client;

import java.util.List;

/**
 * What someone fills in to register an app.
 *
 * @param type "confidential" (a server-side app that can keep a secret: client_secret_basic/post, PKCE optional) or
 *        "public" (a browser or mobile app: no secret, PKCE required)
 * @param clientId optional; generated from the name when empty
 * @param clientCredentials also allow the client_credentials grant (machine-to-machine, confidential only)
 */
public record ClientSpec(String name, String clientId, String description, String homepage, String type,
		List<String> redirectUris, List<String> postLogoutRedirectUris, List<String> scopes, Boolean requireConsent,
		Boolean clientCredentials) {
}
