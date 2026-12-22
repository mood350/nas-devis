package com.nasimmobilier.devis.catalog.application;

import com.nasimmobilier.devis.catalog.domain.Material;
import com.nasimmobilier.devis.catalog.domain.MaterialImage;
import com.nasimmobilier.devis.catalog.domain.MaterialImageRepository;
import com.nasimmobilier.devis.catalog.domain.MaterialRepository;
import com.nasimmobilier.devis.categories.application.CategoryService;
import com.nasimmobilier.devis.shared.BusinessRuleException;
import com.nasimmobilier.devis.shared.NotFoundException;
import com.nasimmobilier.devis.units.application.UnitService;
import io.swagger.v3.oas.annotations.media.Schema;
import com.nasimmobilier.devis.shared.PageQuery;
import com.nasimmobilier.devis.shared.PageResponse;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import java.util.ArrayList;
import java.util.Set;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional
public class MaterialService {

    public record MaterialRequest(@Schema(example = "CIM-001") @NotBlank @Size(max = 50) String reference,
                                  @Schema(example = "Ciment CPJ 35 - sac de 50 kg") @NotBlank @Size(max = 200) String name,
                                  @NotNull Long categoryId,
                                  @NotNull Long unitId,
                                  @Schema(example = "CPJ 42,5 ; sac 50 kg") @Size(max = 255) String characteristics,
                                  @Schema(description = "Si vrai, les caracteristiques sont obligatoires pour obtenir un prix") Boolean characteristicsRequired,
                                  Boolean active,
                                  @Schema(description = "Prix courant ; absent = inchange") @DecimalMin("0.00") @Digits(integer = 13, fraction = 2) BigDecimal unitPrice) {}

    /** Article saisi dans un devis : retrouve par son nom (casse ignoree) ou cree, puis son prix est mis a jour. */
    public record QuickRequest(@Schema(example = "Peinture acrylique 25 kg") @NotBlank @Size(max = 200) String name,
                               @Schema(example = "seau") @NotBlank @Size(max = 20) String unit,
                               @NotNull @DecimalMin("0.00") @Digits(integer = 13, fraction = 2) BigDecimal unitPrice,
                               @Schema(description = "Categorie a la creation ; defaut Divers", example = "Plomberie") @Size(max = 100) String category,
                               @Schema(description = "Article deja choisi : evite de confondre deux articles de meme nom") Long materialId) {}

    public record ImageData(String contentType, byte[] data) {}

    public record MaterialResponse(Long id, String reference, String name, Long categoryId, String categoryName,
                                   Long unitId, String unitCode, String characteristics, boolean characteristicsRequired, boolean active,
                                   BigDecimal unitPrice, LocalDate priceUpdatedOn, boolean hasImage) {}

    private final MaterialRepository repository;
    private final CategoryService categories;
    private final UnitService units;
    private final MaterialImageRepository images;

    private static final long MAX_IMAGE_BYTES = 5L * 1024 * 1024;
    private static final Set<String> IMAGE_TYPES = Set.of("image/jpeg", "image/png", "image/webp");

    public MaterialResponse create(MaterialRequest r) {
        Material m = new Material();
        apply(m, r);
        return toResponse(repository.saveAndFlush(m));
    }

    public MaterialResponse update(Long id, MaterialRequest r) {
        Material m = find(id);
        apply(m, r);
        repository.flush();
        return toResponse(m);
    }

    public MaterialResponse quick(QuickRequest r) {
        Material m = r.materialId() != null ? find(r.materialId()) : repository.findFirstByNameIgnoreCaseOrderByActiveDesc(r.name().trim()).orElseGet(() -> {
            Material n = new Material();
            n.setReference("ART-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
            n.setName(r.name().trim());
            n.setCategory(categories.findOrCreate(r.category() == null || r.category().isBlank() ? "Divers" : r.category().trim()));
            n.setUnit(units.findOrCreate(r.unit()));
            return n;
        });
        // avant tout changement : le devis serait ensuite refuse, mais le prix, lui, serait deja modifie
        if (!m.isActive()) throw new BusinessRuleException("L'article « " + m.getName() + " » est désactivé : réactivez-le dans Matériaux");
        // un prix par sac ne doit jamais devenir un prix par kg : l'unite de l'article existant fait foi
        if (!m.getUnit().getCode().equalsIgnoreCase(r.unit().trim()))
            throw new BusinessRuleException("L'article « " + m.getName() + " » existe en unité « " + m.getUnit().getCode() + " » : gardez cette unité");
        m.changeUnitPrice(r.unitPrice());
        return toResponse(repository.saveAndFlush(m));
    }

    /** Retire le prix saisi : l'article reprend le prix issu des releves de ses fournisseurs. */
    public MaterialResponse clearPrice(Long id) {
        Material m = find(id);
        m.clearUnitPrice();
        repository.flush();
        return toResponse(m);
    }

    public void saveImage(Long id, String contentType, byte[] data) {
        find(id);
        String type = contentType == null ? "" : contentType.split(";")[0].trim().toLowerCase(); // sans parametre (charset)
        if (!IMAGE_TYPES.contains(type)) throw new BusinessRuleException("Image attendue : jpeg, png ou webp");
        if (data.length == 0 || data.length > MAX_IMAGE_BYTES) throw new BusinessRuleException("Image vide ou superieure a 5 Mo");
        if (!matchesType(type, data)) throw new BusinessRuleException("Le fichier n'est pas une image " + type);
        images.saveAndFlush(new MaterialImage(id, type, data));
    }

    /** Signature du fichier (les premiers octets), pas seulement l'etiquette envoyee par le navigateur. */
    private static boolean matchesType(String type, byte[] d) {
        return switch (type) {
            case "image/png" -> d.length > 3 && (d[0] & 0xFF) == 0x89 && d[1] == 'P' && d[2] == 'N' && d[3] == 'G';
            case "image/jpeg" -> d.length > 2 && (d[0] & 0xFF) == 0xFF && (d[1] & 0xFF) == 0xD8;
            default -> d.length > 11 && d[0] == 'R' && d[1] == 'I' && d[2] == 'F' && d[3] == 'F' && d[8] == 'W' && d[9] == 'E' && d[10] == 'B' && d[11] == 'P';
        };
    }

    @Transactional(readOnly = true)
    public ImageData image(Long id) {
        MaterialImage i = images.findById(id).orElseThrow(() -> new NotFoundException("Image du materiau", id));
        return new ImageData(i.getContentType(), i.getData());
    }

    @Transactional(readOnly = true)
    public PageResponse<MaterialResponse> list(Long categoryId, Boolean active, PageQuery pq) {
        Specification<Material> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (categoryId != null) p.add(cb.equal(root.get("category").get("id"), categoryId));
            if (active != null) p.add(cb.equal(root.get("active"), active));
            if (!pq.search().isEmpty()) {
                String like = "%" + pq.search().toLowerCase() + "%";
                p.add(cb.or(cb.like(cb.lower(root.get("name")), like), cb.like(cb.lower(root.get("reference")), like)));
            }
            return cb.and(p.toArray(Predicate[]::new));
        };
        var page = repository.findAll(spec, pq.pageable(Set.of("id", "reference", "name", "active"), Sort.by("name")));
        var withImage = images.idsWithImage(page.getContent().stream().map(Material::getId).toList());
        return PageResponse.of(page, m -> toResponse(m, withImage.contains(m.getId())));
    }

    @Transactional(readOnly = true)
    public MaterialResponse get(Long id) {
        return toResponse(find(id));
    }

    public Material find(Long id) {
        return repository.findById(id).orElseThrow(() -> new NotFoundException("Materiau", id));
    }

    private void apply(Material m, MaterialRequest r) {
        m.setReference(r.reference());
        m.setName(r.name());
        m.setCategory(categories.find(r.categoryId()));
        m.setUnit(units.find(r.unitId()));
        m.setCharacteristics(r.characteristics());
        if (r.characteristicsRequired() != null) m.setCharacteristicsRequired(r.characteristicsRequired());
        if (r.active() != null) m.setActive(r.active());
        m.changeUnitPrice(r.unitPrice());
    }

    private MaterialResponse toResponse(Material m) {
        return toResponse(m, images.existsById(m.getId()));
    }

    private MaterialResponse toResponse(Material m, boolean hasImage) {
        return new MaterialResponse(m.getId(), m.getReference(), m.getName(), m.getCategory().getId(),
                m.getCategory().getName(), m.getUnit().getId(), m.getUnit().getCode(), m.getCharacteristics(), m.isCharacteristicsRequired(), m.isActive(),
                m.getUnitPrice(), m.getPriceUpdatedOn(), hasImage);
    }
}
