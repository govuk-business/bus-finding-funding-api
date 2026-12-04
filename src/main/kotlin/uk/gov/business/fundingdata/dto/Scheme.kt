package uk.gov.business.fundingdata.dto

import com.fasterxml.jackson.annotation.JsonInclude
import io.swagger.v3.oas.annotations.media.Schema
import java.time.LocalDate

// The published format of a funding scheme. The properties are in the order the current API sends them.
// A property with no value is left out of the JSON.

@Schema(description = "A list of funding schemes")
data class SchemeList(
  @param:Schema(description = "True if any scheme in the list is made up for testing.")
  val example: Boolean,
  @param:Schema(description = "How many schemes are in the list.", minimum = "0")
  val count: Int,
  val schemes: List<Scheme>,
)

@Schema(description = "A funding scheme that businesses can apply for")
@JsonInclude(JsonInclude.Include.NON_NULL)
data class Scheme(
  @param:Schema(
    description = "A permanent identifier for the scheme: lower case letters and numbers, " +
      "joined by hyphens or underscores.",
    example = "start_up_loans_uk",
    pattern = "^[a-z0-9]+([_-][a-z0-9]+)*$",
  )
  val id: String,
  @param:Schema(description = "The type of funding.", allowableValues = ["loan", "grant", "equity"])
  val type: String,
  @param:Schema(example = "Example Growth Loan")
  val name: String,
  @param:Schema(description = "The organisation that runs the scheme.")
  val provider: String,
  @param:Schema(description = "What the scheme offers, in a sentence.")
  val summary: String,
  @param:Schema(description = "Who the scheme is for, in a sentence.", nullable = true)
  val whoCanApply: String? = null,
  @param:Schema(description = "The provider's page about the scheme.", format = "uri")
  val url: String,
  @param:Schema(description = "Where to apply, if it is not the provider's page.", format = "uri", nullable = true)
  val applicationUrl: String? = null,
  @param:Schema(
    description = "open: taking applications. open-paused: open, but not taking applications for now. " +
      "open-exhausted: open, but the money has been used up. closed-cyclical: closed until the next round. " +
      "closed-permanent: closed for good. pre-launch: not open yet. Services should only offer open schemes to businesses.",
    allowableValues = ["open", "open-paused", "open-exhausted", "closed-cyclical", "closed-permanent", "pre-launch"],
  )
  val status: String,
  @param:Schema(
    description = "When the status was last checked, if separately from the other details.",
    nullable = true,
  )
  val statusCheckedOn: LocalDate? = null,
  @param:Schema(description = "The identifier of the scheme that replaces this one.", nullable = true)
  val replacedBy: String? = null,
  @param:Schema(description = "What is known about the next funding round.", nullable = true)
  val nextRound: String? = null,
  @param:Schema(description = "When the details were last checked with the provider.")
  val checkedOn: LocalDate,
  @param:Schema(description = "When the details must next be checked.", nullable = true)
  val reviewBy: LocalDate? = null,
  @param:Schema(
    description = "Where the scheme is available. Left out if it covers the whole of the UK. " +
      "A business is covered if its area matches any of these.",
    nullable = true,
  )
  val areas: Areas? = null,
  @param:Schema(
    description = "How much a business can get, in pounds. Either end is left out if there is no limit.",
    nullable = true,
  )
  val amount: Amount? = null,
  @param:Schema(description = "The sectors the scheme is for. Left out if it is open to every sector.", nullable = true)
  val sectors: List<String>? = null,
  @param:Schema(
    description = "What the funding can be used for. Left out if it can be used for anything.",
    nullable = true,
  )
  val purposes: List<String>? = null,
  @param:Schema(
    description = "How long a business must have been trading: pre-start, first-year, trading or established. " +
      "Left out if it is open to businesses at any stage.",
    nullable = true,
  )
  val businessStages: List<String>? = null,
  @param:Schema(
    description = "The types of organisation that can apply. Left out if it is open to all.",
    nullable = true,
  )
  val legalStructures: List<String>? = null,
  @param:Schema(description = "What the money can be spent on: capital, revenue, r-and-d or training.", nullable = true)
  val spendTypes: List<String>? = null,
  @param:Schema(description = "The last day to apply. Left out if there is no deadline.", nullable = true)
  val closesOn: LocalDate? = null,
  @param:Schema(
    description = "How soon a business can expect the money.",
    allowableValues = ["less-than-1-month", "1-to-3-months", "4-to-6-months", "over-6-months"],
    nullable = true,
  )
  val supportSpeed: String? = null,
  @param:Schema(description = "How long a decision usually takes.", nullable = true)
  val decisionTime: String? = null,
  @param:Schema(description = "Whether the business must pay part of the cost itself.", nullable = true)
  val matchFundingRequired: Boolean? = null,
  @param:Schema(
    description = "The share of the cost the business must pay itself.",
    minimum = "0",
    maximum = "100",
    nullable = true,
  )
  val matchFundingPercent: Int? = null,
  @param:Schema(description = "Whether the business must have premises.", nullable = true)
  val premisesRequired: Boolean? = null,
  @param:Schema(
    description = "Whether the business must own or rent its premises.",
    allowableValues = ["own", "rent", "either"],
    nullable = true,
  )
  val premisesTenure: String? = null,
  @param:Schema(description = "For loans.", nullable = true)
  val interestRate: String? = null,
  @param:Schema(description = "For loans.", nullable = true)
  val repaymentTerm: String? = null,
  @param:Schema(description = "For loans.", nullable = true)
  val fees: String? = null,
  @param:Schema(description = "How much of the cost a grant pays.", nullable = true)
  val contribution: String? = null,
  @param:Schema(description = "For grants: whether the money is paid after the business has spent it.", nullable = true)
  val paidInArrears: Boolean? = null,
  @param:Schema(description = "For grants: whether subsidy control rules apply.", nullable = true)
  val subsidyControlApplies: Boolean? = null,
  @param:Schema(description = "For equity investment, for example \"Venture capital\".", nullable = true)
  val investmentType: String? = null,
  @param:Schema(
    description = "For equity investment: whether the business must give investors a share of the business.",
    nullable = true,
  )
  val ownershipExchangeRequired: Boolean? = null,
  @param:Schema(description = "For equity investment: whether more investment may follow.", nullable = true)
  val followOnInvestmentAvailable: Boolean? = null,
  @param:Schema(description = "Who can apply, as short statements.")
  val eligibility: List<String>,
)

@Schema(description = "Where a scheme is available")
@JsonInclude(JsonInclude.Include.NON_NULL)
data class Areas(
  @param:Schema(example = "[\"England\", \"Scotland\", \"Wales\"]", nullable = true)
  val countries: List<String>? = null,
  @param:Schema(example = "[\"North West\"]", nullable = true)
  val regions: List<String>? = null,
  @param:Schema(
    description = "Office for National Statistics (GSS) codes.",
    example = "[\"E08000003\"]",
    nullable = true,
  )
  val localAuthorities: List<String>? = null,
)

@Schema(description = "How much a business can get, in pounds")
@JsonInclude(JsonInclude.Include.NON_NULL)
data class Amount(
  @param:Schema(minimum = "0", nullable = true)
  val min: Long? = null,
  @param:Schema(minimum = "0", nullable = true)
  val max: Long? = null,
)
