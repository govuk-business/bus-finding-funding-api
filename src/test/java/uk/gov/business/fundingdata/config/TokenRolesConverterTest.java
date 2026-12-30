package uk.gov.business.fundingdata.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static uk.gov.business.fundingdata.helper.JwtAuthorisationHelper.secondKey;
import static uk.gov.business.fundingdata.helper.JwtAuthorisationHelper.token;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.business.fundingdata.constants.Roles;
import uk.gov.business.fundingdata.helper.JwtAuthorisationHelper;

/**
 * The roles a token is given, however its roles are written, and that a token from a key that cannot carry
 * the write role is never given it.
 *
 * <p>Each token is checked by the decoder the API uses and then given its roles, as a request's token is. No
 * endpoint needs the write role yet, so this is where the role itself is checked.
 *
 * <p>The API has two keys here. The usual one is on the list of write keys. The second is not, as a
 * developer's is not.
 */
@DisplayName("The roles a token is given")
class TokenRolesConverterTest {

    private static final String READ = "ROLE_" + Roles.READ;
    private static final String WRITE = "ROLE_" + Roles.WRITE;
    private static final String PAGE_UNCHANGED = "ROLE_" + Roles.PAGE_UNCHANGED;

    private static final List<Object> WAYS_TO_WRITE_THE_READ_ROLE =
            List.of(List.of(Roles.READ), List.of(READ), Roles.READ, READ);

    // A list of names is usual. A single name, and a list with something in it that is not a name, are read
    // the same way.
    private static final List<Object> WAYS_TO_WRITE_THE_WRITE_ROLE = List.of(
            List.of(Roles.WRITE),
            List.of(WRITE),
            Roles.WRITE,
            WRITE,
            List.of(Roles.READ, Roles.WRITE),
            List.of(Roles.WRITE, WRITE, Roles.WRITE, Roles.READ),
            Arrays.asList(null, Roles.WRITE),
            List.of(42, WRITE),
            List.of(Roles.WRITE, 42),
            Arrays.asList(WRITE, null, true, Map.of("role", Roles.READ)));

    private static final List<Object> WAYS_TO_WRITE_THE_ROLE_FOR_UNCHANGED_PAGES = List.of(
            List.of(Roles.PAGE_UNCHANGED),
            List.of(PAGE_UNCHANGED),
            Roles.PAGE_UNCHANGED,
            PAGE_UNCHANGED,
            List.of(Roles.READ, Roles.PAGE_UNCHANGED),
            Arrays.asList(null, PAGE_UNCHANGED, 42));

    // A role is matched exactly, so none of these is the write role or the read role.
    private static final List<Object> NOT_A_ROLE_WE_HAVE = List.of(
            Roles.WRITE.toLowerCase(Locale.ROOT),
            Roles.WRITE + " ",
            " " + Roles.WRITE,
            "ROLE_" + WRITE,
            Roles.PAGE_UNCHANGED.toLowerCase(Locale.ROOT),
            Roles.PAGE_UNCHANGED + " ",
            "ROLE_" + PAGE_UNCHANGED,
            "WRITE",
            Roles.READ + "," + Roles.WRITE,
            List.of(List.of(Roles.WRITE)),
            Map.of("role", Roles.WRITE),
            Map.of(Roles.WRITE, true),
            42,
            true,
            List.of());

    private static final TokenProperties TWO_KEYS = new TokenProperties(
            JwtAuthorisationHelper.publicKeysPem(),
            JwtAuthorisationHelper.writeKeyFingerprint(),
            JwtAuthorisationHelper.ISSUER,
            JwtAuthorisationHelper.AUDIENCE);

    private final JwtDecoder decoder = new ResourceServerConfiguration(
                    new ProblemWriter(JsonMapper.builder().build()))
            .jwtDecoder(TWO_KEYS);
    private final TokenRolesConverter converter = new TokenRolesConverter();

    @Test
    void readRoleGivesTheReadRoleAndNoOther() {
        for (Object roles : WAYS_TO_WRITE_THE_READ_ROLE) {
            assertThat(rolesGiven(token().rolesClaim(roles).sign()))
                    .as("roles written as %s", roles)
                    .containsExactly(READ);
        }
    }

    @Test
    void writeRoleGivesTheWriteRoleAndTheReadRoleOnceEach() {
        for (Object roles : WAYS_TO_WRITE_THE_WRITE_ROLE) {
            assertThat(rolesGiven(token().rolesClaim(roles).sign()))
                    .as("roles written as %s", roles)
                    .filteredOn(role -> role.equals(READ) || role.equals(WRITE))
                    .containsExactlyInAnyOrder(WRITE, READ);
        }
    }

    @Test
    void roleForUnchangedPagesAlsoGivesTheReadRoleButNotTheWriteRole() {
        for (Object roles : WAYS_TO_WRITE_THE_ROLE_FOR_UNCHANGED_PAGES) {
            assertThat(rolesGiven(token().rolesClaim(roles).sign()))
                    .as("roles written as %s", roles)
                    .contains(PAGE_UNCHANGED, READ)
                    .doesNotContain(WRITE);
        }
    }

    @Test
    void roleIsMatchedExactlySoLookalikeGivesNeitherRole() {
        for (Object roles : NOT_A_ROLE_WE_HAVE) {
            assertThat(rolesGiven(token().rolesClaim(roles).sign()))
                    .as("roles written as %s", roles)
                    .doesNotContain(WRITE, READ, PAGE_UNCHANGED);
        }
    }

    @Test
    void tokenThatSaysNothingAboutRolesIsGivenNone() {
        assertThat(rolesGiven(token().withoutRolesClaim().sign())).isEmpty();
        assertThat(rolesGiven(token().roles().sign())).isEmpty();
    }

    @Test
    void everyWayOfWritingTheWriteRoleIsRefusedFromKeyThatCannotCarryIt() {
        for (Object roles : WAYS_TO_WRITE_THE_WRITE_ROLE) {
            String token = token().rolesClaim(roles).signedWith(secondKey()).sign();

            assertThatExceptionOfType(JwtValidationException.class)
                    .as("roles written as %s", roles)
                    .isThrownBy(() -> decoder.decode(token));
        }
    }

    @Test
    void tokenFromKeyThatCannotCarryTheWriteRoleIsNeverGivenItHoweverItsRolesAreWritten() {
        for (Object roles : everyWayOfWritingRoles()) {
            String token = token().rolesClaim(roles).signedWith(secondKey()).sign();
            List<String> given;
            try {
                given = rolesGiven(token);
            } catch (JwtException _) {
                // Refused altogether, so it is given nothing.
                continue;
            }
            assertThat(given).as("roles written as %s", roles).doesNotContain(WRITE, PAGE_UNCHANGED);
        }
    }

    // The check on the key and the giving of roles read a token's roles in one place. This fails if they ever
    // come to read them differently, which is how a token could slip past the check and still be given the role.
    @Test
    void tokenIsRefusedFromOneKeyExactlyWhenItIsGivenRoleThatChangesAnythingFromTheOther() {
        for (Object roles : everyWayOfWritingRoles()) {
            var given = rolesGiven(token().rolesClaim(roles).sign());
            boolean canChange = given.contains(WRITE) || given.contains(PAGE_UNCHANGED);
            boolean refused =
                    isRefused(token().rolesClaim(roles).signedWith(secondKey()).sign());

            assertThat(refused).as("roles written as %s", roles).isEqualTo(canChange);
        }
    }

    private static List<Object> everyWayOfWritingRoles() {
        var all = new ArrayList<>(WAYS_TO_WRITE_THE_READ_ROLE);
        all.addAll(WAYS_TO_WRITE_THE_WRITE_ROLE);
        all.addAll(WAYS_TO_WRITE_THE_ROLE_FOR_UNCHANGED_PAGES);
        all.addAll(NOT_A_ROLE_WE_HAVE);
        return all;
    }

    private List<String> rolesGiven(String token) {
        return converter.convert(decoder.decode(token)).getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .toList();
    }

    private boolean isRefused(String token) {
        try {
            decoder.decode(token);
            return false;
        } catch (JwtException _) {
            return true;
        }
    }
}
