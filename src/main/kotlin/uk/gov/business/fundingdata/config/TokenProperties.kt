package uk.gov.business.fundingdata.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.security.KeyFactory
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * How tokens are checked. The API holds only the public key, so it can check a token but cannot issue one.
 */
@ConfigurationProperties("funding-data.token")
data class TokenProperties(
  /**
   * The public key that matches the key tokens are signed with: the contents of a PEM file, with or without
   * its first and last lines, on one line or several.
   */
  val publicKey: String,
  /** Who issues the tokens. A token from anyone else is refused. */
  val issuer: String,
  /** Who the tokens are for. A token issued for another service is refused. */
  val audience: String,
) {
  fun rsaPublicKey(): RSAPublicKey {
    val encoded = publicKey
      .replace("-----BEGIN PUBLIC KEY-----", "")
      .replace("-----END PUBLIC KEY-----", "")
      .replace("\\n", "")
      .filterNot { it.isWhitespace() }
    require(encoded.isNotEmpty()) { "TOKEN_PUBLIC_KEY is not set" }

    return KeyFactory.getInstance(
      "RSA",
    ).generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(encoded))) as RSAPublicKey
  }
}
