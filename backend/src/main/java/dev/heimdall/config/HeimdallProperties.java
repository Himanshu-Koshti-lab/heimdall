package dev.heimdall.config;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Settings under {@code heimdall.*} (see application.yml for what each one does). */
@ConfigurationProperties("heimdall")
public record HeimdallProperties(String issuer, boolean signupEnabled, String adminUsername, String adminPassword,
		String demoUsername, String demoPassword, boolean devLogin, int accessTokenMinutes, int refreshTokenDays,
		List<String> playgroundOrigins) {
}
