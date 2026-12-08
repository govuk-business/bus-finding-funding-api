package uk.gov.business.fundingdata.config;

import java.security.KeyFactory;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How tokens are checked. The API holds only public keys, so it can check a token but cannot issue one.
 *
 * <p>It accepts a token signed with the private key that matches any of its public keys. Each holder of a
 * private key has their own pair: the "Issue a token" workflow, and each developer who calls the API from the
 * command line. Taking a public key out stops every token signed with its private key, and no others.
 *
 * @param publicKey one or more public keys: the contents of PEM files, one after another. A single key can also
 *     be given without its first and last lines. Line breaks can be written out as {@code \n}
 * @param issuer who issues the tokens. A token from anyone else is refused
 * @param audience who the tokens are for. A token issued for another service is refused
 */
@ConfigurationProperties("funding-data.token")
public record TokenProperties(@Nullable String publicKey, String issuer, String audience) {

    private static final String BEGIN = "-----BEGIN PUBLIC KEY-----";
    private static final String END = "-----END PUBLIC KEY-----";
    private static final Pattern PEM_KEY =
            Pattern.compile(Pattern.quote(BEGIN) + "(.*?)" + Pattern.quote(END), Pattern.DOTALL);

    private static final String NOT_A_KEY = "TOKEN_PUBLIC_KEY is not an RSA public key in PEM format";
    private static final String TEXT_OUTSIDE_KEYS = "TOKEN_PUBLIC_KEY has text that is not part of a public key. "
            + "Each key must start with " + BEGIN + " and end with " + END;

    public List<RSAPublicKey> rsaPublicKeys() {
        String value = (publicKey == null ? "" : publicKey).replace("\\n", "\n");
        if (value.isBlank()) {
            throw new IllegalArgumentException("TOKEN_PUBLIC_KEY is not set");
        }
        if (!value.contains(BEGIN)) {
            return List.of(rsaPublicKey(value));
        }

        // Nothing but space is allowed between the keys, so a key that has been cut short or pasted wrongly
        // stops the API starting, rather than being left out without anyone knowing.
        var keys = new ArrayList<RSAPublicKey>();
        var matcher = PEM_KEY.matcher(value);
        int previousEnd = 0;
        while (matcher.find()) {
            requireBlank(value.substring(previousEnd, matcher.start()));
            keys.add(rsaPublicKey(matcher.group(1)));
            previousEnd = matcher.end();
        }
        requireBlank(value.substring(previousEnd));
        return List.copyOf(keys);
    }

    private static void requireBlank(String text) {
        if (!text.isBlank()) {
            throw new IllegalArgumentException(TEXT_OUTSIDE_KEYS);
        }
    }

    private static RSAPublicKey rsaPublicKey(String base64) {
        String encoded = base64.replaceAll("\\s", "");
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
