package uk.gov.business.fundingdata.helper;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import uk.gov.business.fundingdata.constants.Roles;

/**
 * Signs tokens for the tests, with a key pair made when the tests start. The API under test is given the
 * public key, as it is when it runs.
 *
 * <p>{@code token().sign()} gives a token the API accepts. A test changes one thing about it to check the
 * API refuses it, for example {@code token().issuer("someone-else").sign()}.
 */
public final class JwtAuthorisationHelper {

    public static final String ISSUER = "govuk-business";
    public static final String AUDIENCE = "funding-data-api";

    private static final KeyPair KEY_PAIR = newKeyPair();
    private static final KeyPair SECOND_KEY_PAIR = newKeyPair();
    private static final PrivateKey UNKNOWN_KEY = newKeyPair().getPrivate();

    private JwtAuthorisationHelper() {}

    /** The public key that tokens are signed with unless a test says otherwise, as the contents of a PEM file. */
    public static String publicKeyPem() {
        return pem(KEY_PAIR);
    }

    /**
     * The public keys the API under test checks tokens with: the usual one and a second, as a developer's
     * would be. The contents of two PEM files, one after the other.
     */
    public static String publicKeysPem() {
        return pem(KEY_PAIR) + pem(SECOND_KEY_PAIR);
    }

    /** The private key of the API's second public key. */
    public static PrivateKey secondKey() {
        return SECOND_KEY_PAIR.getPrivate();
    }

    /**
     * The fingerprint of the usual key. The API under test lets this key carry the write role, as it lets the
     * key that signs the staff website's token. The second key is not on that list, as a developer's is not.
     */
    public static String writeKeyFingerprint() {
        return fingerprint(KEY_PAIR);
    }

    /** The fingerprint of the second key, as the API's logs and {@code scripts/public-keys.sh} show it. */
    public static String secondKeyFingerprint() {
        return fingerprint(SECOND_KEY_PAIR);
    }

    /** A key the API does not know, for checking it refuses tokens signed by someone else. */
    public static PrivateKey unknownKey() {
        return UNKNOWN_KEY;
    }

    /** Starts a token that can read the schemes and lasts an hour. */
    public static TokenBuilder token() {
        return new TokenBuilder();
    }

    /** For {@code WebTestClient.headers(...)}: sends a token with these roles. */
    public static Consumer<HttpHeaders> setAuthorisation(String... roles) {
        var token = token().roles(roles).sign();
        return headers -> headers.setBearerAuth(token);
    }

    private static String pem(KeyPair keyPair) {
        var encoder = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.UTF_8));
        return "-----BEGIN PUBLIC KEY-----\n"
                + encoder.encodeToString(keyPair.getPublic().getEncoded())
                + "\n-----END PUBLIC KEY-----\n";
    }

    // Worked out here separately from the API's own code, so that each checks the other.
    private static String fingerprint(KeyPair keyPair) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(keyPair.getPublic().getEncoded());
            return HexFormat.of().formatHex(hash, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("This version of Java cannot work out a SHA-256", e);
        }
    }

    private static KeyPair newKeyPair() {
        try {
            var generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("This version of Java cannot make RSA keys", e);
        }
    }

    public static final class TokenBuilder {

        private @Nullable Object roles = List.of(Roles.READ);
        private @Nullable Duration expiresIn = Duration.ofHours(1);
        private String issuer = ISSUER;
        private String audience = AUDIENCE;
        private PrivateKey privateKey = KEY_PAIR.getPrivate();
        private @Nullable String client = "find-funding";
        private @Nullable String identifier = UUID.randomUUID().toString();

        private TokenBuilder() {}

        public TokenBuilder roles(String... roles) {
            this.roles = List.of(roles);
            return this;
        }

        /**
         * Roles written in an unusual way: any value that JSON can hold, such as a single name where a list
         * is expected, or a list with something in it that is not a name.
         */
        public TokenBuilder rolesClaim(Object roles) {
            this.roles = roles;
            return this;
        }

        /** A token that says nothing about roles, which is not the same as one with an empty list of them. */
        public TokenBuilder withoutRolesClaim() {
            this.roles = null;
            return this;
        }

        /** How long from now the token expires. A time in the past gives a token that has expired. */
        public TokenBuilder expiresIn(Duration expiresIn) {
            this.expiresIn = expiresIn;
            return this;
        }

        public TokenBuilder withoutExpiry() {
            this.expiresIn = null;
            return this;
        }

        public TokenBuilder issuer(String issuer) {
            this.issuer = issuer;
            return this;
        }

        public TokenBuilder audience(String audience) {
            this.audience = audience;
            return this;
        }

        /** The client the token says it is for, or null for a token that does not say. */
        public TokenBuilder client(@Nullable String client) {
            this.client = client;
            return this;
        }

        /** The token's own identifier, or null for a token with none. */
        public TokenBuilder identifier(@Nullable String identifier) {
            this.identifier = identifier;
            return this;
        }

        public TokenBuilder signedWith(PrivateKey privateKey) {
            this.privateKey = privateKey;
            return this;
        }

        public String sign() {
            var now = Instant.now();
            var claims = new JWTClaimsSet.Builder()
                    .jwtID(identifier)
                    .subject(client)
                    .issuer(issuer)
                    .audience(audience)
                    .issueTime(Date.from(now));
            if (roles != null) {
                claims.claim("roles", roles);
            }
            if (expiresIn != null) {
                claims.expirationTime(Date.from(now.plus(expiresIn)));
            }

            var header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                    .type(JOSEObjectType.JWT)
                    .build();
            var token = new SignedJWT(header, claims.build());
            try {
                token.sign(new RSASSASigner(privateKey));
            } catch (JOSEException e) {
                throw new IllegalStateException("Could not sign a token for the tests", e);
            }
            return token.serialize();
        }
    }
}
