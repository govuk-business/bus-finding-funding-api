package uk.gov.business.fundingdata.config;

import java.util.List;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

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

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        List<String> roles = jwt.getClaimAsStringList(ROLES_CLAIM);
        if (roles == null) {
            roles = List.of();
        }

        // A role can be given with or without the prefix that Spring Security expects.
        List<SimpleGrantedAuthority> authorities = roles.stream()
                .map(role -> role.startsWith(ROLE_PREFIX) ? role : ROLE_PREFIX + role)
                .map(SimpleGrantedAuthority::new)
                .toList();

        return new JwtAuthenticationToken(jwt, authorities);
    }
}
