package uk.gov.business.fundingdata.dto

import com.fasterxml.jackson.annotation.JsonInclude
import io.swagger.v3.oas.annotations.media.Schema
import org.springframework.http.HttpStatus

@Schema(description = "An error, in the format set out in RFC 9457.")
@JsonInclude(JsonInclude.Include.NON_NULL)
data class Problem(
  @param:Schema(example = "about:blank")
  val type: String = "about:blank",
  @param:Schema(description = "A short summary of the problem", example = "Scheme not found")
  val title: String,
  @param:Schema(description = "The HTTP status code", example = "404")
  val status: Int,
  @param:Schema(description = "More about this occurrence of the problem", nullable = true)
  val detail: String? = null,
) {
  constructor(
    status: HttpStatus,
    title: String,
    detail: String? = null,
  ) : this(title = title, status = status.value(), detail = detail)
}
