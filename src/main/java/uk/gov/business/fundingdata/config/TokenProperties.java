package uk.gov.business.fundingdata.config;

import java.security.KeyFactory;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How tokens are checked. The API holds only the public key, so it can check a token but cannot issue one.
 *
 * @param publicKey the public key that matches the key tokens are signed with: the contents of a PEM file,
 *     with or without its first and last lines, on one line or several
 * @param issuer who issues the tokens. A token from anyone else is refused
 * @param audience who the tokens are for. A token issued for another service is refused
 */
@ConfigurationProperties("funding-data.token")
public record TokenProperties(@Nullable String publicKey, String issuer, String audience) {

    private static final String NOT_A_KEY = "TOKEN_PUBLIC_KEY is not an RSA public key in PEM format";

    public RSAPublicKey rsaPublicKey() {
        String encoded = (publicKey == null ? "" : publicKey)
                .replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replace("\\n", "")
                .replaceAll("\\s", "");
        if (encoded.isEmpty()) {
            throw new IllegalArgumentException("TOKEN_PUBLIC_KEY is not set");
        }

        try {
            var keySpec = new X509EncodedKeySpec(Base64.getDecoder().decode(encoded));
            return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(keySpec);
        } catch (IllegalArgumentException | InvalidKeySpecException e) {
            throw new IllegalArgumentException(NOT_A_KEY, e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("This version of Java cannot read RSA keys", e);
        }
    }
}
