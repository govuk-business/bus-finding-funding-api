package uk.gov.business.fundingdata.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import uk.gov.business.fundingdata.helper.JwtAuthorisationHelper;

class TokenPropertiesTest {

    private static final String PEM = JwtAuthorisationHelper.publicKeyPem();
    private static final String TWO_PEMS = JwtAuthorisationHelper.publicKeysPem();

    @Test
    void publicKeyIsReadFromPemFilesContents() {
        var keys = properties(PEM).rsaPublicKeys();

        assertThat(keys).hasSize(1);
        assertThat(keys.getFirst().getAlgorithm()).isEqualTo("RSA");
    }

    @Test
    void publicKeyIsReadWithoutItsFirstAndLastLinesOrWithItsLineBreaksWrittenOut() {
        var expected = properties(PEM).rsaPublicKeys();
        var withoutFirstAndLastLines =
                PEM.lines().filter(line -> !line.startsWith("-----")).collect(Collectors.joining());
        var onOneLine = PEM.strip().replace("\n", "\\n");

        assertThat(properties(withoutFirstAndLastLines).rsaPublicKeys()).isEqualTo(expected);
        assertThat(properties(onOneLine).rsaPublicKeys()).isEqualTo(expected);
    }

    @Test
    void severalPublicKeysAreReadOneAfterAnother() {
        var keys = properties(TWO_PEMS).rsaPublicKeys();

        assertThat(keys).hasSize(2);
        assertThat(keys.getFirst()).isEqualTo(properties(PEM).rsaPublicKeys().getFirst());
        assertThat(keys.get(1)).isNotEqualTo(keys.getFirst());
    }

    @Test
    void severalPublicKeysAreReadWithBlankLinesBetweenThemOrWithTheirLineBreaksWrittenOut() {
        var expected = properties(TWO_PEMS).rsaPublicKeys();
        var withBlankLines = TWO_PEMS.replace("-----\n-----", "-----\n\n  \n-----");
        var onOneLine = TWO_PEMS.strip().replace("\n", "\\n");

        assertThat(properties(withBlankLines).rsaPublicKeys()).isEqualTo(expected);
        assertThat(properties(onOneLine).rsaPublicKeys()).isEqualTo(expected);
    }

    @Test
    void textOutsideThePublicKeysIsReportedRatherThanIgnored() {
        var cutShort = TWO_PEMS.substring(0, TWO_PEMS.length() - "-----END PUBLIC KEY-----\n".length());
        for (var wrong : List.of("a note\n" + TWO_PEMS, PEM + "a note\n" + PEM, TWO_PEMS + "a note", cutShort)) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> properties(wrong).rsaPublicKeys())
                    .withMessage("TOKEN_PUBLIC_KEY has text that is not part of a public key. Each key must start "
                            + "with -----BEGIN PUBLIC KEY----- and end with -----END PUBLIC KEY-----");
        }
    }

    @Test
    void missingPublicKeyIsReportedByTheNameOfItsSetting() {
        for (var missing : Arrays.asList(null, "", "  ", "\n")) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> properties(missing).rsaPublicKeys())
                    .withMessage("TOKEN_PUBLIC_KEY is not set");
        }
    }

    @Test
    void valueThatIsNotPublicKeyIsReportedByTheNameOfItsSetting() {
        var emptyKey = "-----BEGIN PUBLIC KEY-----\n-----END PUBLIC KEY-----\n";
        var notAKeyAmongKeys = PEM + "-----BEGIN PUBLIC KEY-----\nbm90IGEga2V5\n-----END PUBLIC KEY-----\n";
        for (var wrong : List.of("${TOKEN_PUBLIC_KEY}", "not a key", "bm90IGEga2V5", emptyKey, notAKeyAmongKeys)) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> properties(wrong).rsaPublicKeys())
                    .withMessage("TOKEN_PUBLIC_KEY is not an RSA public key in PEM format");
        }
    }

    private static TokenProperties properties(@Nullable String publicKey) {
        return new TokenProperties(publicKey, "govuk-business", "funding-data-api");
    }
}
