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
 * Our own tokens list their roles in a `roles` claim. This is the only class that needs to change when tokens
 * come from another issuer, such as an AWS managed service, which may describe what a client can do differently.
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
