package com.nasimmobilier.devis.quotes.domain;

import com.nasimmobilier.devis.pricing.domain.PricingEngine;
import com.nasimmobilier.devis.shared.BusinessRuleException;
import com.nasimmobilier.devis.shared.NotFoundException;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.SQLRestriction;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Agregat devis. Lignes, taxes et identite de l'entreprise sont des SNAPSHOTS : le catalogue, les prix, les taux
 * et la configuration ne sont jamais relus apres coup. Un devis emis reste modifiable (checkIssuable).
 */
@Entity
@Table(name = "quotes")
@SQLRestriction("deleted_at is null")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Quote {

    public enum Status { DRAFT, ISSUED }

    /** Taxe figee (code nul = aucune taxe). */
    public record Tax(String code, String label, BigDecimal rate) {
        public static final Tax NONE = new Tax(null, null, null);
    }

    /** Provenance figee du prix d'une ligne. */
    public record PriceInfo(String source, String confidence, String basis, boolean demo, LocalDate observedOn) {
        public static PriceInfo manual() {
            return new PriceInfo("MANUAL", null, "Prix saisi manuellement", false, LocalDate.now());
        }
    }

    public record LineSpec(Long materialId, String designation, String unitLabel, BigDecimal quantity,
                           BigDecimal unitPrice, Tax tax, PriceInfo price, String section, String block, QuoteLine.Kind kind) {}

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String quoteNumber;
    @Column(nullable = false)
    private String clientName;
    private String clientAddress;
    @Column(nullable = false)
    private String projectTitle;
    /** Localisation du chantier ; sert aussi de localite pour la selection des prix. */
    @Column(nullable = false)
    private String siteLocation;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.DRAFT;
    @Column(nullable = false)
    private LocalDate issueDate = LocalDate.now();
    @Column(nullable = false)
    private int validityDays;
    @Column(nullable = false)
    private BigDecimal discountPercent;
    @Column(nullable = false)
    private BigDecimal transportCost;
    private String transportTaxCode;
    private String transportTaxLabel;
    private BigDecimal transportTaxRate;
    /** Honoraires de suivi : % du sous-total apres remise, ajoutes au net HT (non taxes). */
    @Column(nullable = false)
    private BigDecimal feesPercent = BigDecimal.ZERO;
    @Column(nullable = false)
    private BigDecimal feesAmount = BigDecimal.ZERO;
    /** Interrupteur HT/TTC/taxes : faux = aucun de ces termes et aucune taxe sur le document. */
    @Column(nullable = false)
    private boolean showTaxes = false;
    @Column(nullable = false)
    private BigDecimal subtotal = BigDecimal.ZERO;
    @Column(nullable = false)
    private BigDecimal discountAmount = BigDecimal.ZERO;
    @Column(nullable = false)
    private BigDecimal netHt = BigDecimal.ZERO;
    @Column(nullable = false)
    private BigDecimal taxTotal = BigDecimal.ZERO;
    @Column(nullable = false)
    private BigDecimal totalTtc = BigDecimal.ZERO;
    private LocalDateTime deletedAt;

    @Version
    private Long version;
    @Column(nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Embedded
    private CompanySnapshot company;

    @OneToMany(mappedBy = "quote", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("lineOrder")
    private List<QuoteLine> lines = new ArrayList<>();

    @OneToMany(mappedBy = "quote", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<QuoteTaxLine> taxes = new ArrayList<>();

    @OneToMany(mappedBy = "quote", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<QuoteStatusChange> history = new ArrayList<>();

    public Quote(CompanySnapshot company, String clientName, String clientAddress, String projectTitle, String siteLocation,
                 int validityDays, BigDecimal discountPercent, BigDecimal transportCost, Tax transportTax, BigDecimal feesPercent) {
        this.company = company;
        this.feesPercent = feesPercent;
        this.clientName = clientName;
        this.clientAddress = clientAddress;
        this.projectTitle = projectTitle;
        this.siteLocation = siteLocation;
        this.validityDays = validityDays;
        this.discountPercent = discountPercent;
        this.transportCost = transportCost;
        applyTransportTax(transportTax);
        history.add(new QuoteStatusChange(this, null, Status.DRAFT));
    }

    public void updateHeader(String clientName, String clientAddress, String projectTitle, String siteLocation,
                             int validityDays, BigDecimal discountPercent, BigDecimal transportCost, Tax transportTax, BigDecimal feesPercent) {
        this.feesPercent = feesPercent;
        this.clientName = clientName;
        this.clientAddress = clientAddress;
        this.projectTitle = projectTitle;
        this.siteLocation = siteLocation;
        this.validityDays = validityDays;
        this.discountPercent = discountPercent;
        this.transportCost = transportCost;
        applyTransportTax(transportTax);
        recalculate();
    }

    /** Active ou desactive les taxes ; desactiver retire la taxe des lignes et du transport (recalcul au prochain updateHeader). */
    public void setShowTaxes(boolean on) {
        showTaxes = on;
        if (!on) lines.forEach(l -> l.applyTax(Tax.NONE));
    }

    /** Applique une meme taxe a toutes les lignes existantes (Tax.NONE = la retirer). */
    public void applyTaxToLines(Tax tax) {
        lines.forEach(l -> l.applyTax(tax));
    }

    public void addLine(LineSpec spec) {
        addLines(List.of(spec));
    }

    /** Un seul recalcul pour tout le lot. */
    public void addLines(List<LineSpec> specs) {
        for (LineSpec s : specs) lines.add(new QuoteLine(this, lines.size() + 1, s));
        recalculate();
    }

    public void removeLine(Long lineId) {
        if (!lines.removeIf(l -> lineId.equals(l.getId()))) throw new NotFoundException("Ligne de facture proforma", lineId);
        for (int i = 0; i < lines.size(); i++) lines.get(i).setLineOrder(i + 1);
        recalculate();
    }

    /** Un prix saisi ici devient « manuel » : /reprice le conserve. */
    public void changeLine(Long lineId, BigDecimal quantity, BigDecimal unitPrice) {
        QuoteLine line = line(lineId);
        if (unitPrice != null && unitPrice.compareTo(line.getUnitPrice()) != 0) {
            if (line.getKind() != QuoteLine.Kind.ITEM)
                throw new BusinessRuleException("Un forfait se modifie par son montant (quantite)");
            line.changePrice(unitPrice, PriceInfo.manual());
        }
        if (quantity != null) line.changeQuantity(quantity);
        recalculate();
    }

    public void repriceLine(Long lineId, BigDecimal unitPrice, PriceInfo price) {
        line(lineId).changePrice(unitPrice, price);
        recalculate();
    }

    public void issue() {
        if (status != Status.DRAFT) throw new BusinessRuleException("Facture proforma deja emise");
        checkIssuable();
        status = Status.ISSUED;
        issueDate = LocalDate.now();
        history.add(new QuoteStatusChange(this, Status.DRAFT, Status.ISSUED));
    }

    public void checkIssuable() {
        if (lines.isEmpty()) throw new BusinessRuleException("Une facture proforma vide ne peut pas etre emise");
        if (containsDemoPrices())
            throw new BusinessRuleException("Une facture proforma contenant des prix de demonstration ne peut pas etre emise");
    }

    /** L'annee du numero est celle de la creation du brouillon ; issueDate peut etre posterieure (reinitialisee a l'emission). */
    public void assignNumber() {
        quoteNumber = "DEV-%d-%06d".formatted(issueDate.getYear(), id);
    }

    public LocalDate validUntil() {
        return issueDate.plusDays(validityDays);
    }

    public boolean containsDemoPrices() {
        return lines.stream().anyMatch(QuoteLine::isDemoPrice);
    }

    private QuoteLine line(Long lineId) {
        return lines.stream().filter(l -> lineId.equals(l.getId())).findFirst()
                .orElseThrow(() -> new NotFoundException("Ligne de facture proforma", lineId));
    }

    private void applyTransportTax(Tax t) {
        Tax tax = t == null ? Tax.NONE : t;
        transportTaxCode = tax.code();
        transportTaxLabel = tax.label();
        transportTaxRate = tax.rate();
    }

    private void recalculate() {
        PricingEngine.Totals t = PricingEngine.totals(
                lines.stream().map(l -> new PricingEngine.Taxed(l.getLineTotal(), l.getTaxCode(), l.getTaxLabel(), l.getTaxRate())).toList(),
                discountPercent, transportCost, new PricingEngine.Taxed(transportCost, transportTaxCode, transportTaxLabel, transportTaxRate));
        subtotal = t.subtotal();
        discountAmount = t.discount();
        // honoraires : % du sous-total apres remise (hors transport global), ajoutes sans taxe au net HT
        feesAmount = subtotal.subtract(discountAmount).multiply(feesPercent).divide(BigDecimal.valueOf(100), 2, java.math.RoundingMode.HALF_UP);
        netHt = t.netHt().add(feesAmount);
        taxTotal = t.taxTotal();
        totalTtc = t.totalTtc().add(feesAmount);
        taxes.clear();
        t.taxes().forEach(x -> taxes.add(new QuoteTaxLine(this, x.code(), x.label(), x.rate(), x.base(), x.amount())));
    }

    /** Suppression douce (brouillon ou emis) : la ligne reste en base, masquee par @SQLRestriction ; lignes, taxes et historique conserves. */
    public void softDelete() {
        deletedAt = LocalDateTime.now();
    }
}
