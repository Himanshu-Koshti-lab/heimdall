package dev.heimdall.user;

import java.time.Instant;
import java.util.UUID;

/** A user as the UI sees it (never the password hash). */
public record UserView(UUID id, String username, String email, String displayName, Role role, boolean enabled,
		boolean locked, Instant createdAt, Instant lastLoginAt) {

	static UserView of(UserAccount u, Instant now) {
		return new UserView(u.id(), u.username(), u.email(), u.displayName(), u.role(), u.enabled(), u.lockedAt(now),
				u.createdAt(), u.lastLoginAt());
	}
}
