package dev.heimdall.user;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import dev.heimdall.config.HeimdallProperties;

/** First start: creates the admin (HEIMDALL_ADMIN_PASSWORD) and, if a password is set, the demo user. */
@Component
@Order(1)
class UserSeeder implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(UserSeeder.class);

	private final UserStore users;
	private final HeimdallProperties props;

	UserSeeder(UserStore users, HeimdallProperties props) {
		this.users = users;
		this.props = props;
	}

	@Override
	public void run(ApplicationArguments args) {
		if (!users.anyAdmin()) {
			if (props.adminPassword() == null || props.adminPassword().isBlank()) {
				throw new IllegalStateException(
						"No Heimdall admin yet: set HEIMDALL_ADMIN_PASSWORD (" + UserStore.MIN_PASSWORD + "+ characters) for the first start");
			}
			if (users.byLogin(props.adminUsername()).isEmpty()) {
				users.create(props.adminUsername(), props.adminUsername() + "@heimdall.local", "Heimdall admin",
						props.adminPassword(), Role.ADMIN);
				log.info("Created admin '{}'", props.adminUsername());
			}
		}
		if (props.demoPassword() != null && !props.demoPassword().isBlank()
				&& users.byLogin(props.demoUsername()).isEmpty()) {
			users.create(props.demoUsername(), props.demoUsername() + "@heimdall.local", "Demo User",
					props.demoPassword(), Role.USER);
			log.info("Created demo user '{}'", props.demoUsername());
		}
	}
}
