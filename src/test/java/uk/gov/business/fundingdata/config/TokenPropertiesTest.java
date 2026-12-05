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

    @Test
    void publicKeyIsReadFromPemFilesContents() {
        assertThat(properties(PEM).rsaPublicKey().getAlgorithm()).isEqualTo("RSA");
    }

    @Test
    void publicKeyIsReadWithoutItsFirstAndLastLinesOrWithItsLineBreaksWrittenOut() {
        var expected = properties(PEM).rsaPublicKey();
        var withoutFirstAndLastLines =
                PEM.lines().filter(line -> !line.startsWith("-----")).collect(Collectors.joining());
        var onOneLine = PEM.strip().replace("\n", "\\n");

        assertThat(properties(withoutFirstAndLastLines).rsaPublicKey()).isEqualTo(expected);
        assertThat(properties(onOneLine).rsaPublicKey()).isEqualTo(expected);
    }

    @Test
    void missingPublicKeyIsReportedByTheNameOfItsSetting() {
        for (var missing : Arrays.asList(null, "", "  ", "\n")) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> properties(missing).rsaPublicKey())
                    .withMessage("TOKEN_PUBLIC_KEY is not set");
        }
    }

    @Test
    void valueThatIsNotPublicKeyIsReportedByTheNameOfItsSetting() {
        for (var wrong : List.of("${TOKEN_PUBLIC_KEY}", "not a key", "bm90IGEga2V5")) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> properties(wrong).rsaPublicKey())
                    .withMessage("TOKEN_PUBLIC_KEY is not an RSA public key in PEM format");
        }
    }

    private static TokenProperties properties(@Nullable String publicKey) {
        return new TokenProperties(publicKey, "govuk-business", "funding-data-api");
    }
}
