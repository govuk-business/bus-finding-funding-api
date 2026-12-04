package uk.gov.business.fundingdata.config

import org.springframework.core.convert.converter.Converter
import org.springframework.security.authentication.AbstractAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.stereotype.Component

/**
 * Turns a token's contents into the roles the endpoints check.
 *
 * Our own tokens list their roles in a `roles` claim. Another issuer, such as an AWS managed service, may
 * describe what a client can do differently, and this is the class to change for that. How a token is
 * checked will change as well: see `jwtDecoder` in `ResourceServerConfiguration`.
 */
@Component
class TokenRolesConverter : Converter<Jwt, AbstractAuthenticationToken> {
  override fun convert(jwt: Jwt): AbstractAuthenticationToken {
    val roles = jwt.getClaimAsStringList(ROLES_CLAIM).orEmpty()
    val authorities = roles.map { SimpleGrantedAuthority("ROLE_${it.removePrefix("ROLE_")}") }

    return JwtAuthenticationToken(jwt, authorities)
  }

  companion object {
    const val ROLES_CLAIM = "roles"
  }
}
