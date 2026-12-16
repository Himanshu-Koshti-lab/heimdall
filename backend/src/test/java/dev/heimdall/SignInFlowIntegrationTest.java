package dev.heimdall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.util.UriComponentsBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The whole "Sign in with Heimdall" round trip against a real PostgreSQL: an app sends the browser to
 * /oauth2/authorize, the person signs in and consents, the app swaps the code (PKCE) for tokens and reads /userinfo;
 * then the person revokes the app. Also: a confidential app registered through the API gets a client_credentials token.
 */
@SpringBootTest(properties = { "heimdall.admin-password=admin-test-password", "heimdall.demo-password=demo-test-password",
		"heimdall.issuer=http://localhost", "heimdall.playground-origins=http://localhost:5178" })
@AutoConfigureMockMvc
@Testcontainers
class SignInFlowIntegrationTest {

	@Container
	static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

	@DynamicPropertySource
	static void props(DynamicPropertyRegistry r) {
		r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
		r.add("spring.datasource.username", POSTGRES::getUsername);
		r.add("spring.datasource.password", POSTGRES::getPassword);
	}

	static final String REDIRECT = "http://localhost:5178/playground/callback";

	@Autowired
	MockMvc mvc;

	final JsonMapper json = JsonMapper.builder().build();

	@Test
	void discoveryAndJwks() throws Exception {
		JsonNode discovery = body(mvc.perform(get("/.well-known/openid-configuration")).andExpect(status().isOk()));
		assertThat(discovery.get("issuer").asString()).isEqualTo("http://localhost");
		assertThat(discovery.get("userinfo_endpoint").asString()).isEqualTo("http://localhost/userinfo");
		JsonNode jwks = body(mvc.perform(get("/oauth2/jwks")).andExpect(status().isOk()));
		assertThat(jwks.get("keys").size()).isGreaterThanOrEqualTo(1);
	}

	@Test
	void signInWithHeimdall() throws Exception {
		MockHttpSession browser = new MockHttpSession();
		String verifier = "verifier-" + "x".repeat(50);
		String challenge = Base64.getUrlEncoder()
			.withoutPadding()
			.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
		String authorize = UriComponentsBuilder.fromPath("/oauth2/authorize")
			.queryParam("response_type", "code")
			.queryParam("client_id", "heimdall-playground")
			.queryParam("redirect_uri", REDIRECT)
			.queryParam("scope", "openid profile email")
			.queryParam("state", "st-1")
			.queryParam("nonce", "n-1")
			.queryParam("code_challenge", challenge)
			.queryParam("code_challenge_method", "S256")
			.build()
			.toUriString();

		// 1. Not signed in: to the sign-in page.
		String toLogin = mvc.perform(get(authorize).session(browser).accept(MediaType.TEXT_HTML))
			.andExpect(status().is3xxRedirection())
			.andReturn()
			.getResponse()
			.getRedirectedUrl();
		assertThat(toLogin).endsWith("/login");

		// 2. Sign in (encrypted password); the answer points back at the app's authorization request.
		String next = body(mvc.perform(post("/api/auth/login").session(browser)
			.with(xsrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(Map.of("login", "demo", "credential", encrypt(browser, "demo-test-password")))))
			.andExpect(status().isOk())).get("next").asString();
		assertThat(next).contains("/oauth2/authorize").contains("client_id=heimdall-playground");

		// 3. First time for this app: the consent page.
		String consent = mvc.perform(get(URI.create(next)).session(browser).accept(MediaType.TEXT_HTML))
			.andExpect(status().is3xxRedirection())
			.andReturn()
			.getResponse()
			.getRedirectedUrl();
		assertThat(consent).contains("/consent");
		var consentParams = UriComponentsBuilder.fromUriString(consent).build().getQueryParams();
		String state = java.net.URLDecoder.decode(consentParams.getFirst("state"), StandardCharsets.UTF_8);
		JsonNode info = body(mvc.perform(get("/api/consent").session(browser)
			.param("client_id", "heimdall-playground")
			.param("scope", java.net.URLDecoder.decode(consentParams.getFirst("scope"), StandardCharsets.UTF_8)))
			.andExpect(status().isOk()));
		assertThat(info.get("clientName").asString()).isEqualTo("Heimdall Playground");

		// 4. Approve profile + email: back to the app with a code.
		String back = mvc.perform(post("/oauth2/authorize").session(browser)
			.param("client_id", "heimdall-playground")
			.param("state", state)
			.param("scope", "profile")
			.param("scope", "email"))
			.andExpect(status().is3xxRedirection())
			.andReturn()
			.getResponse()
			.getRedirectedUrl();
		assertThat(back).startsWith(REDIRECT);
		var backParams = UriComponentsBuilder.fromUriString(back).build().getQueryParams();
		assertThat(backParams.getFirst("state")).isEqualTo("st-1");
		String code = backParams.getFirst("code");

		// 5. The app swaps the code for tokens (public client: PKCE instead of a secret).
		JsonNode tokens = body(mvc.perform(post("/oauth2/token").param("grant_type", "authorization_code")
			.param("code", code)
			.param("redirect_uri", REDIRECT)
			.param("client_id", "heimdall-playground")
			.param("code_verifier", verifier)).andExpect(status().isOk()));
		String accessToken = tokens.get("access_token").asString();
		JsonNode idToken = claims(tokens.get("id_token").asString());
		assertThat(idToken.get("iss").asString()).isEqualTo("http://localhost");
		assertThat(idToken.get("aud").toString()).contains("heimdall-playground");
		assertThat(idToken.get("nonce").asString()).isEqualTo("n-1");
		assertThat(idToken.get("preferred_username").asString()).isEqualTo("demo");
		assertThat(idToken.get("email").asString()).isEqualTo("demo@heimdall.local");

		// 6. /userinfo with the access token.
		JsonNode userinfo = body(mvc.perform(get("/userinfo").header("Authorization", "Bearer " + accessToken))
			.andExpect(status().isOk()));
		assertThat(userinfo.get("sub").asString()).isEqualTo(idToken.get("sub").asString());
		assertThat(userinfo.get("name").asString()).isEqualTo("Demo User");

		// 7. The second sign-in skips consent and goes straight back to the app.
		String again = mvc.perform(get(authorize.replace("st-1", "st-2")).session(browser).accept(MediaType.TEXT_HTML))
			.andExpect(status().is3xxRedirection())
			.andReturn()
			.getResponse()
			.getRedirectedUrl();
		assertThat(again).startsWith(REDIRECT).contains("code=");

		// 8. Connected apps lists the Playground; revoking it ends its tokens.
		JsonNode apps = body(mvc.perform(get("/api/me/apps").session(browser)).andExpect(status().isOk()));
		assertThat(apps.get(0).get("clientId").asString()).isEqualTo("heimdall-playground");
		mvc.perform(delete("/api/me/apps/heimdall-playground").session(browser).with(xsrf()))
			.andExpect(status().isNoContent());
		JsonNode introspect = body(mvc.perform(get("/api/me/apps").session(browser)).andExpect(status().isOk()));
		assertThat(introspect.size()).isZero();
	}

	@Test
	void registerAppAndClientCredentials() throws Exception {
		MockHttpSession admin = new MockHttpSession();
		mvc.perform(post("/api/auth/login").session(admin)
			.with(xsrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(Map.of("login", "admin", "credential", encrypt(admin, "admin-test-password")))))
			.andExpect(status().isOk());
		JsonNode created = body(mvc.perform(post("/api/clients").session(admin)
			.with(xsrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(Map.of("name", "Orders API", "clientId", "orders-api", "type", "confidential",
					"redirectUris", java.util.List.of("http://localhost:9000/login/oauth2/code/heimdall"), "scopes",
					java.util.List.of("profile", "orders:read"), "clientCredentials", true))))
			.andExpect(status().isCreated()));
		String secret = created.get("secret").asString();
		assertThat(secret).startsWith("hms_");

		String basic = Base64.getEncoder().encodeToString(("orders-api:" + secret).getBytes(StandardCharsets.UTF_8));
		JsonNode token = body(mvc.perform(post("/oauth2/token").header("Authorization", "Basic " + basic)
			.param("grant_type", "client_credentials")
			.param("scope", "orders:read")).andExpect(status().isOk()));
		assertThat(claims(token.get("access_token").asString()).get("sub").asString()).isEqualTo("orders-api");

		// The secret is never shown again.
		JsonNode listed = body(mvc.perform(get("/api/clients/" + created.get("id").asString()).session(admin))
			.andExpect(status().isOk()));
		assertThat(listed.get("secret").isNull()).isTrue();

		// A plain user cannot reach the admin API.
		MockHttpSession demo = new MockHttpSession();
		mvc.perform(post("/api/auth/login").session(demo)
			.with(xsrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(Map.of("login", "demo", "credential", encrypt(demo, "demo-test-password")))))
			.andExpect(status().isOk());
		mvc.perform(get("/api/admin/users").session(demo)).andExpect(status().isForbidden());
		mvc.perform(get("/api/clients/" + created.get("id").asString()).session(demo)).andExpect(status().isNotFound());
	}

	/** An app that does not ask for consent still shows up under Connected apps once used, and can be removed. */
	@Test
	void appWithoutConsentIsConnectedAfterSignIn() throws Exception {
		MockHttpSession admin = new MockHttpSession();
		mvc.perform(post("/api/auth/login").session(admin)
			.with(xsrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(Map.of("login", "admin", "credential", encrypt(admin, "admin-test-password")))))
			.andExpect(status().isOk());
		String redirect = "http://localhost:9100/api/auth/callback";
		JsonNode created = body(mvc.perform(post("/api/clients").session(admin)
			.with(xsrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(Map.of("name", "Trusted App", "clientId", "trusted-app", "type", "confidential",
					"redirectUris", java.util.List.of(redirect), "scopes", java.util.List.of("openid", "profile", "email"),
					"requireConsent", false))))
			.andExpect(status().isCreated()));
		String basic = Base64.getEncoder()
			.encodeToString(("trusted-app:" + created.get("secret").asString()).getBytes(StandardCharsets.UTF_8));

		// Signed in at Heimdall already: straight back to the app with a code, no consent page.
		String back = mvc.perform(get(UriComponentsBuilder.fromPath("/oauth2/authorize")
			.queryParam("response_type", "code")
			.queryParam("client_id", "trusted-app")
			.queryParam("redirect_uri", redirect)
			.queryParam("scope", "openid profile email")
			.queryParam("state", "t-1")
			.build()
			.toUriString()).session(admin).accept(MediaType.TEXT_HTML))
			.andExpect(status().is3xxRedirection())
			.andReturn()
			.getResponse()
			.getRedirectedUrl();
		assertThat(back).startsWith(redirect).contains("code=");

		// Before the code is exchanged the sign-in is not complete: not listed yet.
		assertThat(connected(admin, "trusted-app")).isNull();

		String code = UriComponentsBuilder.fromUriString(back).build().getQueryParams().getFirst("code");
		mvc.perform(post("/oauth2/token").header("Authorization", "Basic " + basic)
			.param("grant_type", "authorization_code")
			.param("code", code)
			.param("redirect_uri", redirect)).andExpect(status().isOk());

		JsonNode app = connected(admin, "trusted-app");
		assertThat(app).isNotNull();
		assertThat(app.get("consented").asBoolean()).isFalse();
		assertThat(app.get("scopes").toString()).contains("profile").contains("email");
		assertThat(app.get("lastSignIn").isNull()).isFalse();
		JsonNode listed = body(mvc.perform(get("/api/clients/" + created.get("id").asString()).session(admin))
			.andExpect(status().isOk()));
		assertThat(listed.get("connectedUsers").asLong()).isEqualTo(1);

		// Removing it ends its tokens and takes it off the list.
		mvc.perform(delete("/api/me/apps/trusted-app").session(admin).with(xsrf())).andExpect(status().isNoContent());
		assertThat(connected(admin, "trusted-app")).isNull();
		mvc.perform(delete("/api/me/apps/trusted-app").session(admin).with(xsrf())).andExpect(status().isNotFound());
	}

	private JsonNode connected(MockHttpSession session, String clientId) throws Exception {
		for (JsonNode a : body(mvc.perform(get("/api/me/apps").session(session)).andExpect(status().isOk()))) {
			if (clientId.equals(a.get("clientId").asString())) {
				return a;
			}
		}
		return null;
	}

	@Test
	void wrongPasswordsLockTheAccount() throws Exception {
		MockHttpSession s = new MockHttpSession();
		mvc.perform(post("/api/auth/signup").session(s)
			.with(xsrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(Map.of("username", "lockme", "email", "lockme@example.com", "displayName",
					"Lock Me", "credential", encrypt(s, "right-password-123")))))
			.andExpect(status().isCreated());
		for (int i = 0; i < 5; i++) {
			mvc.perform(post("/api/auth/login").session(s)
				.with(xsrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content(json.writeValueAsString(Map.of("login", "lockme", "credential", encrypt(s, "wrong-password-x")))))
				.andExpect(status().isUnauthorized());
		}
		mvc.perform(post("/api/auth/login").session(s)
			.with(xsrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(Map.of("login", "lockme", "credential", encrypt(s, "right-password-123")))))
			.andExpect(status().isUnauthorized());
	}

	/** As the browser does: the XSRF-TOKEN cookie Heimdall set, echoed in the X-XSRF-TOKEN header. */
	private org.springframework.test.web.servlet.request.RequestPostProcessor xsrf() throws Exception {
		var cookie = mvc.perform(get("/api/auth/csrf")).andReturn().getResponse().getCookie("XSRF-TOKEN");
		assertThat(cookie).isNotNull();
		return request -> {
			request.setCookies(new jakarta.servlet.http.Cookie("XSRF-TOKEN", cookie.getValue()));
			request.addHeader("X-XSRF-TOKEN", cookie.getValue());
			return request;
		};
	}

	private String encrypt(MockHttpSession session, String password) throws Exception {
		JsonNode c = body(mvc.perform(get("/api/auth/challenge").session(session)).andExpect(status().isOk()));
		var key = KeyFactory.getInstance("RSA")
			.generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(c.get("publicKey").asString())));
		Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPPadding");
		cipher.init(Cipher.ENCRYPT_MODE, key,
				new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT));
		return Base64.getEncoder()
			.encodeToString(cipher.doFinal((c.get("nonce").asString() + "\n" + password).getBytes(StandardCharsets.UTF_8)));
	}

	private JsonNode body(org.springframework.test.web.servlet.ResultActions result) throws Exception {
		return json.readTree(result.andReturn().getResponse().getContentAsString());
	}

	private JsonNode claims(String jwt) {
		return json.readTree(Base64.getUrlDecoder().decode(jwt.split("\\.")[1]));
	}
}
