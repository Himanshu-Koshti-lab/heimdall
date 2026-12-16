package dev.heimdall.client;

import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.stereotype.Component;

import dev.heimdall.config.HeimdallProperties;

/**
 * The built-in Playground app (public client, PKCE): Heimdall's own UI uses it to show a full "Sign in with
 * Heimdall" round trip, tokens included. Its redirect URIs follow HEIMDALL_PLAYGROUND_ORIGINS at every start.
 */
@Component
@Order(2)
class PlaygroundSeeder implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(PlaygroundSeeder.class);

	private final RegisteredClientRepository repository;
	private final ClientService clients;
	private final HeimdallProperties props;

	PlaygroundSeeder(RegisteredClientRepository repository, ClientService clients, HeimdallProperties props) {
		this.repository = repository;
		this.clients = clients;
		this.props = props;
	}

	@Override
	public void run(ApplicationArguments args) {
		List<String> origins = props.playgroundOrigins() == null ? List.of() : props.playgroundOrigins();
		var spec = new ClientSpec("Heimdall Playground", ClientService.PLAYGROUND,
				"Heimdall's built-in test app: signs you in and shows the tokens", "", "public",
				origins.stream().map(o -> o.replaceAll("/+$", "") + "/playground/callback").toList(),
				origins.stream().map(o -> o.replaceAll("/+$", "") + "/playground").toList(),
				List.of("openid", "profile", "email"), true, false);
		RegisteredClient existing = repository.findByClientId(ClientService.PLAYGROUND);
		var builder = existing == null
				? RegisteredClient.withId(UUID.randomUUID().toString()).clientId(ClientService.PLAYGROUND)
				: RegisteredClient.from(existing)
					.clientAuthenticationMethods(java.util.Set::clear)
					.authorizationGrantTypes(java.util.Set::clear)
					.redirectUris(java.util.Set::clear)
					.postLogoutRedirectUris(java.util.Set::clear)
					.scopes(java.util.Set::clear);
		repository.save(clients.build(builder, spec, false, null));
		log.info("Playground client ready for {}", origins);
	}
}
