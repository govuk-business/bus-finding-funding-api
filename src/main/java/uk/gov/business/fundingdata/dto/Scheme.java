package uk.gov.business.fundingdata.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The published format of a funding scheme. The properties are in the order the TypeScript API sends them.
 *
 * <p>A property marked {@code @Nullable} has no value for some schemes, and is then left out of the JSON.
 */
@Schema(description = "A funding scheme that businesses can apply for")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Scheme(
        @Schema(
                description = "A permanent identifier for the scheme: lower case letters and numbers, "
                        + "joined by hyphens or underscores.",
                example = "start_up_loans_uk",
                pattern = "^[a-z0-9]+([_-][a-z0-9]+)*$",
                requiredMode = REQUIRED)
        String id,

        @Schema(
                description = "The type of funding.",
                allowableValues = {"loan", "grant", "equity"},
                requiredMode = REQUIRED)
        String type,

        @Schema(example = "Example Growth Loan", requiredMode = REQUIRED)
        String name,

        @Schema(description = "The organisation that runs the scheme.", requiredMode = REQUIRED)
        String provider,

        @Schema(description = "What the scheme offers, in a sentence.", requiredMode = REQUIRED)
        String summary,

        @Schema(description = "Who the scheme is for, in a sentence.") @Nullable String whoCanApply,

        @Schema(description = "The provider's page about the scheme.", format = "uri", requiredMode = REQUIRED)
        String url,

        @Schema(description = "Where to apply, if it is not the provider's page.", format = "uri") @Nullable String applicationUrl,

        @Schema(
                description = "open: taking applications. open-paused: open, but not taking applications for "
                        + "now. open-exhausted: open, but the money has been used up. closed-cyclical: closed "
                        + "until the next round. closed-permanent: closed for good. pre-launch: not open yet. "
                        + "Services should only offer open schemes to businesses.",
                allowableValues = {
                    "open",
                    "open-paused",
                    "open-exhausted",
                    "closed-cyclical",
                    "closed-permanent",
                    "pre-launch"
                },
                requiredMode = REQUIRED)
        String status,

        @Schema(description = "When the status was last checked, if separately from the other details.") @Nullable LocalDate statusCheckedOn,

        @Schema(description = "The identifier of the scheme that replaces this one.") @Nullable String replacedBy,

        @Schema(description = "What is known about the next funding round.") @Nullable String nextRound,

        @Schema(description = "When the details were last checked with the provider.", requiredMode = REQUIRED)
        LocalDate checkedOn,

        @Schema(description = "When the details must next be checked.") @Nullable LocalDate reviewBy,

        @Schema(
                description = "The last day the page at `url` was read by a service and had not changed since the time "
                        + "before. No person checked the details: see `checkedOn` for that. Left out until it has been "
                        + "recorded, and again when `url` changes. It is not part of a version of the scheme. It is "
                        + "ignored in a scheme that is sent.",
                accessMode = Schema.AccessMode.READ_ONLY)
        @Nullable LocalDate pageUnchangedOn,

        @Schema(
                description = "Where the scheme is available. Left out if it covers the whole of the UK. "
                        + "A business is covered if its area matches any of these.")
        @Nullable Areas areas,

        @Schema(description = "How much a business can get, in pounds. Either end is left out if there is no limit.")
        @Nullable Amount amount,

        @Schema(description = "The sectors the scheme is for. Left out if it is open to every sector.") @Nullable List<String> sectors,

        @Schema(description = "What the funding can be used for. Left out if it can be used for anything.") @Nullable List<String> purposes,

        @Schema(
                description = "How long a business must have been trading: pre-start, first-year, trading or "
                        + "established. Left out if it is open to businesses at any stage.")
        @Nullable List<String> businessStages,

        @Schema(description = "The types of organisation that can apply. Left out if it is open to all.") @Nullable List<String> legalStructures,

        @Schema(description = "What the money can be spent on: capital, revenue, r-and-d or training.") @Nullable List<String> spendTypes,

        @Schema(description = "The last day to apply. Left out if there is no deadline.") @Nullable LocalDate closesOn,

        @Schema(
                description = "How soon a business can expect the money.",
                allowableValues = {"less-than-1-month", "1-to-3-months", "4-to-6-months", "over-6-months"})
        @Nullable String supportSpeed,

        @Schema(description = "How long a decision usually takes.") @Nullable String decisionTime,

        @Schema(description = "Whether the business must pay part of the cost itself.") @Nullable Boolean matchFundingRequired,

        @Schema(description = "The share of the cost the business must pay itself.", minimum = "0", maximum = "100")
        @Nullable Integer matchFundingPercent,

        @Schema(description = "Whether the business must have premises.") @Nullable Boolean premisesRequired,

        @Schema(
                description = "Whether the business must own or rent its premises.",
                allowableValues = {"own", "rent", "either"})
        @Nullable String premisesTenure,

        @Schema(description = "For loans.") @Nullable String interestRate,
        @Schema(description = "For loans.") @Nullable String repaymentTerm,
        @Schema(description = "For loans.") @Nullable String fees,

        @Schema(description = "How much of the cost a grant pays.") @Nullable String contribution,

        @Schema(description = "For grants: whether the money is paid after the business has spent it.") @Nullable Boolean paidInArrears,

        @Schema(description = "For grants: whether subsidy control rules apply.") @Nullable Boolean subsidyControlApplies,

        @Schema(description = "For equity investment, for example \"Venture capital\".") @Nullable String investmentType,

        @Schema(
                description =
                        "For equity investment: whether the business must give investors a share of the business.")
        @Nullable Boolean ownershipExchangeRequired,

        @Schema(description = "For equity investment: whether more investment may follow.") @Nullable Boolean followOnInvestmentAvailable,

        @Schema(description = "Who can apply, as short statements.", requiredMode = REQUIRED)
        List<String> eligibility) {}
