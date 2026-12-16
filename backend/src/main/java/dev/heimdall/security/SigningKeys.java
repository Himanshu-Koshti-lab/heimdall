package dev.heimdall.security;

import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.RSAKey;

/**
 * The RSA keys that sign tokens, kept in the signing_key table so tokens survive restarts and every replica signs
 * with the same key. The first start makes one (under an advisory lock, so two replicas starting together agree).
 * Apps fetch the public half from /oauth2/jwks.
 */
@Component
public class SigningKeys {

	private static final Logger log = LoggerFactory.getLogger(SigningKeys.class);
	private static final long LOCK = 0x4845494d44414c4cL; // "HEIMDALL"

	private final JdbcClient jdbc;
	private final TransactionTemplate tx;

	public SigningKeys(JdbcClient jdbc, TransactionTemplate tx) {
		this.jdbc = jdbc;
		this.tx = tx;
	}

	/** The active key first (it signs), then retired ones (still published, so older tokens verify). */
	public List<JWK> load() {
		tx.executeWithoutResult(s -> {
			jdbc.sql("SELECT pg_advisory_xact_lock(?)").param(LOCK).query((rs, n) -> 1).single();
			long active = jdbc.sql("SELECT count(*) FROM signing_key WHERE active").query(Long.class).single();
			if (active == 0) {
				create();
			}
		});
		return jdbc.sql("SELECT kid, private_key, public_key FROM signing_key ORDER BY active DESC, created_at DESC")
			.query((rs, n) -> (JWK) rsa(rs.getString("kid"), rs.getString("private_key"), rs.getString("public_key")))
			.list();
	}

	private void create() {
		try {
			KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
			generator.initialize(2048);
			KeyPair pair = generator.generateKeyPair();
			String kid = UUID.randomUUID().toString();
			jdbc.sql("INSERT INTO signing_key (kid, private_key, public_key) VALUES (?, ?, ?)")
				.param(kid)
				.param(Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded()))
				.param(Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()))
				.update();
			log.info("Created token signing key {}", kid);
		}
		catch (Exception e) {
			throw new IllegalStateException("Cannot create a signing key", e);
		}
	}

	private static RSAKey rsa(String kid, String privateKey, String publicKey) {
		try {
			KeyFactory factory = KeyFactory.getInstance("RSA");
			var pub = (RSAPublicKey) factory.generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(publicKey)));
			var priv = (RSAPrivateKey) factory.generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(privateKey)));
			return new RSAKey.Builder(pub).privateKey(priv).keyID(kid).build();
		}
		catch (Exception e) {
			throw new IllegalStateException("Signing key " + kid + " cannot be read", e);
		}
	}
}
