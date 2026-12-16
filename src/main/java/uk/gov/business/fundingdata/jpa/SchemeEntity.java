package uk.gov.business.fundingdata.jpa;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.PrimaryKeyJoinColumn;
import jakarta.persistence.SecondaryTable;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.hibernate.annotations.ListIndexBase;
import org.jspecify.annotations.Nullable;
import uk.gov.business.fundingdata.dto.Origin;
import uk.gov.business.fundingdata.dto.Scheme;

/**
 * A scheme as the database holds it: its own table, the details table for its type and its list tables. It is
 * for saving a scheme only. {@code SchemeRepository} reads them.
 *
 * <p>A details table gets a row only when the scheme has one of its details. The check that a scheme has the
 * details of its own type and no other is made before this, and by the database.
 *
 * <p>The {@code example} column is not here, so a scheme that is added is never marked as made up, and a
 * change leaves the mark as it is.
 */
@Entity
@Table(name = "schemes")
@SecondaryTable(name = "loan_details", pkJoinColumns = @PrimaryKeyJoinColumn(name = "scheme_id"))
@SecondaryTable(name = "grant_details", pkJoinColumns = @PrimaryKeyJoinColumn(name = "scheme_id"))
@SecondaryTable(name = "equity_details", pkJoinColumns = @PrimaryKeyJoinColumn(name = "scheme_id"))
public class SchemeEntity {

    @Id
    private String id;

    // Set when the scheme is added, and never saved again.
    @Column(updatable = false)
    private String type;

    private String name;
    private String provider;
    private String summary;
    private @Nullable String whoCanApply;
    private String url;
    private @Nullable String applicationUrl;
    private String status;
    private @Nullable LocalDate statusCheckedOn;
    private @Nullable String replacedBy;
    private @Nullable String nextRound;

    @Column(updatable = false)
    private String originKind;

    @Column(updatable = false)
    private @Nullable String originReference;

    private @Nullable String sourceType;
    private LocalDate checkedOn;
    private @Nullable String checkedBy;
    private @Nullable LocalDate reviewBy;
    private @Nullable Long amountMin;
    private @Nullable Long amountMax;
    private @Nullable LocalDate closesOn;
    private @Nullable String supportSpeed;
    private @Nullable String decisionTime;
    private @Nullable Boolean matchFundingRequired;
    private @Nullable Integer matchFundingPercent;
    private @Nullable Boolean premisesRequired;
    private @Nullable String premisesTenure;

    @Column(table = "loan_details")
    private @Nullable String interestRate;

    @Column(table = "loan_details")
    private @Nullable String repaymentTerm;

    @Column(table = "loan_details")
    private @Nullable String fees;

    @Column(table = "grant_details")
    private @Nullable String contribution;

    @Column(table = "grant_details")
    private @Nullable Boolean paidInArrears;

    @Column(table = "grant_details")
    private @Nullable Boolean subsidyControlApplies;

    @Column(table = "equity_details")
    private @Nullable String investmentType;

    @Column(table = "equity_details")
    private @Nullable Boolean ownershipExchangeRequired;

    @Column(table = "equity_details")
    private @Nullable Boolean followOnInvestmentAvailable;

    @ElementCollection
    @CollectionTable(name = "scheme_areas", joinColumns = @JoinColumn(name = "scheme_id"))
    @Column(name = "area_code")
    private Set<String> areaCodes = new LinkedHashSet<>();

    @ElementCollection
    @CollectionTable(name = "scheme_sectors", joinColumns = @JoinColumn(name = "scheme_id"))
    @Column(name = "sector")
    private Set<String> sectors = new LinkedHashSet<>();

    @ElementCollection
    @CollectionTable(name = "scheme_purposes", joinColumns = @JoinColumn(name = "scheme_id"))
    @Column(name = "purpose")
    private Set<String> purposes = new LinkedHashSet<>();

    @ElementCollection
    @CollectionTable(name = "scheme_business_stages", joinColumns = @JoinColumn(name = "scheme_id"))
    @Column(name = "business_stage")
    private Set<String> businessStages = new LinkedHashSet<>();

    @ElementCollection
    @CollectionTable(name = "scheme_legal_structures", joinColumns = @JoinColumn(name = "scheme_id"))
    @Column(name = "legal_structure")
    private Set<String> legalStructures = new LinkedHashSet<>();

    @ElementCollection
    @CollectionTable(name = "scheme_spend_types", joinColumns = @JoinColumn(name = "scheme_id"))
    @Column(name = "spend_type")
    private Set<String> spendTypes = new LinkedHashSet<>();

    // In the order they are shown. The database numbers them from 1.
    @ElementCollection
    @CollectionTable(name = "scheme_eligibility", joinColumns = @JoinColumn(name = "scheme_id"))
    @OrderColumn(name = "position")
    @ListIndexBase(1)
    @Column(name = "criterion")
    private List<String> eligibility = new ArrayList<>();

    /** For the mapping library, which makes an empty one and fills it in. */
    protected SchemeEntity() {}

    /**
     * @param scheme the scheme in the published format
     * @param areaCodes the codes of its areas, which the published format gives partly by name
     * @param origin where it came from, which is not published
     * @param sourceType how it was found, which is not published
     * @param checkedBy who last checked its details, which is not published
     */
    public SchemeEntity(
            Scheme scheme,
            Collection<String> areaCodes,
            Origin origin,
            @Nullable String sourceType,
            @Nullable String checkedBy) {
        this.id = scheme.id();
        this.type = scheme.type();
        this.originKind = origin.kind();
        this.originReference = origin.reference();
        change(scheme, areaCodes, sourceType, checkedBy);
    }

    public String getId() {
        return id;
    }

    public @Nullable String getReplacedBy() {
        return replacedBy;
    }

    public void setReplacedBy(@Nullable String replacedBy) {
        this.replacedBy = replacedBy;
    }

    /**
     * Replaces everything that can change. The ID, the type and the origin cannot, and are left as they are.
     *
     * @param scheme the scheme in the published format
     * @param areaCodes the codes of its areas, or null to leave them as they are
     * @param sourceType how it was found, which is not published
     * @param checkedBy who last checked its details, which is not published
     */
    public final void change(
            Scheme scheme,
            @Nullable Collection<String> areaCodes,
            @Nullable String sourceType,
            @Nullable String checkedBy) {
        this.name = scheme.name();
        this.provider = scheme.provider();
        this.summary = scheme.summary();
        this.whoCanApply = scheme.whoCanApply();
        this.url = scheme.url();
        this.applicationUrl = scheme.applicationUrl();
        this.status = scheme.status();
        this.statusCheckedOn = scheme.statusCheckedOn();
        this.replacedBy = scheme.replacedBy();
        this.nextRound = scheme.nextRound();
        this.sourceType = sourceType;
        this.checkedOn = scheme.checkedOn();
        this.checkedBy = checkedBy;
        this.reviewBy = scheme.reviewBy();
        this.amountMin = scheme.amount() == null ? null : scheme.amount().min();
        this.amountMax = scheme.amount() == null ? null : scheme.amount().max();
        this.closesOn = scheme.closesOn();
        this.supportSpeed = scheme.supportSpeed();
        this.decisionTime = scheme.decisionTime();
        this.matchFundingRequired = scheme.matchFundingRequired();
        this.matchFundingPercent = scheme.matchFundingPercent();
        this.premisesRequired = scheme.premisesRequired();
        this.premisesTenure = scheme.premisesTenure();
        this.interestRate = scheme.interestRate();
        this.repaymentTerm = scheme.repaymentTerm();
        this.fees = scheme.fees();
        this.contribution = scheme.contribution();
        this.paidInArrears = scheme.paidInArrears();
        this.subsidyControlApplies = scheme.subsidyControlApplies();
        this.investmentType = scheme.investmentType();
        this.ownershipExchangeRequired = scheme.ownershipExchangeRequired();
        this.followOnInvestmentAvailable = scheme.followOnInvestmentAvailable();
        if (areaCodes != null) {
            replace(this.areaCodes, areaCodes);
        }
        replace(this.sectors, scheme.sectors());
        replace(this.purposes, scheme.purposes());
        replace(this.businessStages, scheme.businessStages());
        replace(this.legalStructures, scheme.legalStructures());
        replace(this.spendTypes, scheme.spendTypes());
        replace(this.eligibility, scheme.eligibility());
    }

    // The list itself is kept, because the mapping library compares it with what it read and saves the difference.
    private static void replace(Collection<String> held, @Nullable Collection<String> sent) {
        held.clear();
        if (sent != null) {
            held.addAll(sent);
        }
    }
}
