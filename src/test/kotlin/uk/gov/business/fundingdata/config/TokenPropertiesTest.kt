package uk.gov.business.fundingdata.config

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import uk.gov.business.fundingdata.helper.JwtAuthorisationHelper

class TokenPropertiesTest {
  private fun properties(publicKey: String) = TokenProperties(publicKey, "govuk-business", "funding-data-api")

  private val pem = JwtAuthorisationHelper.publicKeyPem

  @Test
  fun `a public key is read from a PEM file's contents`() {
    assertThat(properties(pem).rsaPublicKey().algorithm).isEqualTo("RSA")
  }

  @Test
  fun `a public key is read without its first and last lines, or with its line breaks written out`() {
    val expected = properties(pem).rsaPublicKey()
    val withoutLines = pem.lines().filterNot { it.startsWith("-----") }.joinToString("")
    val onOneLine = pem.trim().replace("\n", "\\n")

    assertThat(properties(withoutLines).rsaPublicKey()).isEqualTo(expected)
    assertThat(properties(onOneLine).rsaPublicKey()).isEqualTo(expected)
  }

  @Test
  fun `a missing public key is reported by the name of its setting`() {
    for (missing in listOf("", "  ", "\n")) {
      assertThatThrownBy { properties(missing).rsaPublicKey() }.hasMessage("TOKEN_PUBLIC_KEY is not set")
    }
  }

  @Test
  fun `a value that is not a public key is reported by the name of its setting`() {
    for (wrong in listOf("\${TOKEN_PUBLIC_KEY}", "not a key", "bm90IGEga2V5")) {
      assertThatThrownBy { properties(wrong).rsaPublicKey() }
        .hasMessage("TOKEN_PUBLIC_KEY is not an RSA public key in PEM format")
    }
  }
}
