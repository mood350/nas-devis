package com.nasimmobilier.devis.catalog.domain;

import com.nasimmobilier.devis.categories.domain.Category;
import com.nasimmobilier.devis.units.domain.MeasureUnit;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "materials")
@Getter @Setter @NoArgsConstructor
public class Material {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, unique = true, length = 50)
    private String reference;
    @Column(nullable = false, length = 200)
    private String name;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Category category;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "unit_id")
    private MeasureUnit unit;
    /** Caracteristiques commerciales (norme, diametre, dimensions...) : comparees aux observations de prix. */
    private String characteristics;
    /** Vrai : sans caracteristiques renseignees, aucun prix n'est calcule (variantes non distinguables). */
    @Column(nullable = false)
    private boolean characteristicsRequired;
    @Column(nullable = false)
    private boolean active = true;
    /** Prix courant saisi par l'utilisateur ; nul = prix issu des observations validees. */
    @Column(precision = 15, scale = 2)
    private BigDecimal unitPrice;
    private LocalDate priceUpdatedOn;

    public void clearUnitPrice() {
        unitPrice = null;
        priceUpdatedOn = null;
    }

    /** Date de mise a jour inchangee si le prix n'a pas change. */
    public void changeUnitPrice(BigDecimal price) {
        if (price != null && (unitPrice == null || unitPrice.compareTo(price) != 0)) {
            unitPrice = price;
            priceUpdatedOn = LocalDate.now();
        }
    }
}
