package com.nasimmobilier.devis.quotes.domain;

import com.nasimmobilier.devis.pricing.domain.PricingEngine;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "quote_lines")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class QuoteLine {
    /** ITEM : article ; TRANSPORT et LABOUR : montant forfaitaire du bloc (quantite = montant, prix unitaire = 1). */
    public enum Kind { ITEM, TRANSPORT, LABOUR }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Quote quote;
    @Setter(AccessLevel.PACKAGE)
    @Column(nullable = false)
    private int lineOrder;
    /** Reference informative ; aucune donnee du catalogue n'est relue apres creation. */
    private Long materialId;
    @Column(nullable = false)
    private String designation;
    @Column(name = "unit_label", nullable = false)
    private String unitLabel;
    @Column(nullable = false, precision = 15, scale = 3)
    private BigDecimal quantity;
    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal unitPrice;
    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal lineTotal;
    private String taxCode;
    private String taxLabel;
    private BigDecimal taxRate;
    @Column(nullable = false)
    private String priceSource;
    private String priceConfidence;
    private String priceBasis;
    @Column(nullable = false)
    private boolean demoPrice;
    /** Observation la plus ancienne du prix catalogue, ou date de saisie du prix manuel ; nul pour les anciennes lignes. */
    private LocalDate priceObservedOn;
    /** Corps de metier (section) ; nul pour un devis sans decoupage. */
    private String section;
    /** Sous-titre facultatif du bloc, ex. « Rez-de-chaussee + R+1 ». */
    private String blockTitle;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Kind kind = Kind.ITEM;

    QuoteLine(Quote quote, int lineOrder, Quote.LineSpec s) {
        this.quote = quote;
        this.lineOrder = lineOrder;
        this.materialId = s.materialId();
        this.designation = s.designation();
        this.unitLabel = s.unitLabel();
        this.quantity = s.quantity();
        this.section = s.section();
        this.blockTitle = s.block();
        this.kind = s.kind() == null ? Kind.ITEM : s.kind();
        this.taxCode = s.tax().code();
        this.taxLabel = s.tax().label();
        this.taxRate = s.tax().rate();
        changePrice(s.unitPrice(), s.price());
    }

    /** Applique (ou retire, avec Tax.NONE) la taxe de la ligne ; le total est recalcule par le devis. */
    void applyTax(Quote.Tax tax) {
        this.taxCode = tax.code();
        this.taxLabel = tax.label();
        this.taxRate = tax.rate();
    }

    void changeQuantity(BigDecimal quantity) {
        this.quantity = quantity;
        this.lineTotal = PricingEngine.lineTotal(quantity, unitPrice);
    }

    void changePrice(BigDecimal unitPrice, Quote.PriceInfo info) {
        this.unitPrice = unitPrice;
        this.priceSource = info.source();
        this.priceConfidence = info.confidence();
        this.priceBasis = info.basis();
        this.demoPrice = info.demo();
        this.priceObservedOn = info.observedOn();
        this.lineTotal = PricingEngine.lineTotal(quantity, unitPrice);
    }
}
