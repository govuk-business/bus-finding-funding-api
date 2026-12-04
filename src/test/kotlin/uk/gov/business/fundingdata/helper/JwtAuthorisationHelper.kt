package uk.gov.business.fundingdata.helper

import com.nimbusds.jose.JOSEObjectType
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import org.springframework.http.HttpHeaders
import uk.gov.business.fundingdata.constants.Roles
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.Date
import java.util.UUID

/**
 * Signs tokens for the tests, with a key pair made when the tests start. The API under test is given the
 * public key, as it is when it runs.
 */
object JwtAuthorisationHelper {
  const val ISSUER = "govuk-business"
  const val AUDIENCE = "funding-data-api"

  private val keyPair: KeyPair = newKeyPair()

  /** A key the API does not know, for checking it refuses tokens signed by someone else. */
  val unknownKey: PrivateKey = newKeyPair().private

  val publicKeyPem: String =
    "-----BEGIN PUBLIC KEY-----\n" +
      Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(keyPair.public.encoded) +
      "\n-----END PUBLIC KEY-----\n"

  fun createJwt(
    roles: List<String> = listOf(Roles.READ),
    subject: String = "find-funding",
    expiresIn: Duration? = Duration.ofHours(1),
    issuer: String = ISSUER,
    audience: String = AUDIENCE,
    privateKey: PrivateKey = keyPair.private,
  ): String {
    val now = Instant.now()
    val claims = JWTClaimsSet.Builder()
      .jwtID(UUID.randomUUID().toString())
      .subject(subject)
      .issuer(issuer)
      .audience(audience)
      .issueTime(Date.from(now))
      .claim("roles", roles)
      .apply { expiresIn?.let { expirationTime(Date.from(now.plus(it))) } }
      .build()

    return SignedJWT(JWSHeader.Builder(JWSAlgorithm.RS256).type(JOSEObjectType.JWT).build(), claims)
      .apply { sign(RSASSASigner(privateKey)) }
      .serialize()
  }

  /** For `WebTestClient.headers(...)`: sends a token with these roles. */
  fun setAuthorisation(
    roles: List<String> = listOf(Roles.READ),
    token: String = createJwt(roles = roles),
  ): (HttpHeaders) -> Unit = { it.setBearerAuth(token) }

  private fun newKeyPair(): KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
}
