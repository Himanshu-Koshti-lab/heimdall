package dev.heimdall.user;

import java.time.Instant;
import java.util.UUID;

/** A row of {@code users}. {@link #id} is the subject ("sub") apps receive; it never changes. */
public record UserAccount(UUID id, String username, String email, String displayName, String passwordHash, Role role,
		boolean enabled, int failedLogins, Instant lockedUntil, Instant createdAt, Instant updatedAt,
		Instant lastLoginAt) {

	public boolean lockedAt(Instant now) {
		return lockedUntil != null && lockedUntil.isAfter(now);
	}
}
