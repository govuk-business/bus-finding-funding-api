package uk.gov.business.fundingdata.config;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import uk.gov.business.fundingdata.constants.Roles;

/**
 * Turns a token's contents into the roles the endpoints check.
 *
 * <p>Our own tokens list their roles in a {@code roles} claim. Another issuer, such as an AWS managed
 * service, may describe what a client can do differently, and this is the class to change for that. How a
 * token is checked will change as well: see {@code jwtDecoder} in {@link ResourceServerConfiguration}.
 */
@Component
public class TokenRolesConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    public static final String ROLES_CLAIM = "roles";

    private static final String ROLE_PREFIX = "ROLE_";

    private static final Set<String> CHANGING = Set.of(Roles.WRITE, Roles.PAGE_UNCHANGED);

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        var roles = new LinkedHashSet<>(roles(jwt));
        // A token that can change anything can read the schemes too, so an endpoint for reading names only the
        // read role.
        if (canChange(jwt)) {
            roles.add(Roles.READ);
        }

        List<SimpleGrantedAuthority> authorities = roles.stream()
                .map(role -> new SimpleGrantedAuthority(ROLE_PREFIX + role))
                .toList();

        return new JwtAuthenticationToken(jwt, authorities);
    }

    /**
     * The roles a token carries, as they are named in {@code constants/Roles.java}. A role can be written in a
     * token with or without the prefix that Spring Security expects.
     *
     * <p>{@link WriteKeyValidator} reads the roles here as well, so the two can never disagree about whether a
     * token carries a role that changes anything.
     */
    static List<String> roles(Jwt jwt) {
        List<String> roles = jwt.getClaimAsStringList(ROLES_CLAIM);
        if (roles == null) {
            return List.of();
        }
        return roles.stream()
                .filter(Objects::nonNull)
                .map(role -> role.startsWith(ROLE_PREFIX) ? role.substring(ROLE_PREFIX.length()) : role)
                .toList();
    }

    /** Whether a token carries a role that changes anything: the write role, or the one for unchanged pages. */
    static boolean canChange(Jwt jwt) {
        return roles(jwt).stream().anyMatch(CHANGING::contains);
    }
}
