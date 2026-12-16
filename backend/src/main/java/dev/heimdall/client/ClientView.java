package dev.heimdall.client;

import java.time.Instant;
import java.util.List;

/**
 * A registered app as the UI sees it. {@code secret} is set only in the answer to create and rotate: Heimdall keeps a
 * bcrypt hash, so nobody can read it again.
 */
public record ClientView(String id, String clientId, String name, String description, String homepage, String type,
		List<String> redirectUris, List<String> postLogoutRedirectUris, List<String> scopes, List<String> grantTypes,
		boolean requireConsent, Instant createdAt, String ownerId, String ownerUsername, long connectedUsers,
		boolean builtIn, String secret) {

	ClientView withSecret(String plain) {
		return new ClientView(id, clientId, name, description, homepage, type, redirectUris, postLogoutRedirectUris,
				scopes, grantTypes, requireConsent, createdAt, ownerId, ownerUsername, connectedUsers, builtIn, plain);
	}
}
