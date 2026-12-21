package com.nasimmobilier.devis.catalog.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Photo d'un article (une seule par article). Table separee : jamais chargee avec la liste du catalogue. */
@Entity
@Table(name = "material_images")
@Getter
@NoArgsConstructor
public class MaterialImage {
    @Id
    @Column(name = "material_id")
    private Long materialId;
    @Column(nullable = false, length = 50)
    private String contentType;
    @Column(nullable = false)
    private byte[] data;

    public MaterialImage(Long materialId, String contentType, byte[] data) {
        this.materialId = materialId;
        this.contentType = contentType;
        this.data = data;
    }
}
