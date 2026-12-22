package com.nasimmobilier.devis.catalog.presentation;

import com.nasimmobilier.devis.catalog.application.MaterialService;
import com.nasimmobilier.devis.catalog.application.MaterialService.MaterialRequest;
import com.nasimmobilier.devis.catalog.application.MaterialService.MaterialResponse;
import com.nasimmobilier.devis.catalog.application.MaterialService.QuickRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.nasimmobilier.devis.shared.PageQuery;
import com.nasimmobilier.devis.shared.PageResponse;
import org.springdoc.core.annotations.ParameterObject;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/materials")
@RequiredArgsConstructor
@Tag(name = "Catalogue", description = "Catalogue des materiaux")
public class MaterialController {

    private final MaterialService service;

    @GetMapping
    @Operation(summary = "Rechercher les materiaux (q : nom ou reference ; tri : id, reference, name, active)")
    public PageResponse<MaterialResponse> list(@Parameter(description = "Filtre categorie") @RequestParam(required = false) Long categoryId,
                                               @Parameter(description = "Filtre actif/inactif") @RequestParam(required = false) Boolean active,
                                               @ParameterObject PageQuery pq) {
        return service.list(categoryId, active, pq);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Consulter un materiau")
    @ApiResponse(responseCode = "404", description = "Materiau introuvable")
    public MaterialResponse get(@PathVariable Long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Creer un materiau")
    @ApiResponse(responseCode = "400", description = "Requete invalide")
    @ApiResponse(responseCode = "404", description = "Categorie ou unite introuvable")
    @ApiResponse(responseCode = "409", description = "Reference deja utilisee")
    public MaterialResponse create(@Valid @RequestBody MaterialRequest r) {
        return service.create(r);
    }

    @PostMapping("/quick")
    @Operation(summary = "Enregistrer un article saisi dans un devis : cree s'il est inconnu (categorie Divers), sinon met son prix a jour")
    public MaterialResponse quick(@Valid @RequestBody QuickRequest r) {
        return service.quick(r);
    }

    @DeleteMapping("/{id}/price")
    @Operation(summary = "Retirer le prix saisi sur l'article : les releves de prix s'appliquent de nouveau")
    public MaterialResponse clearPrice(@PathVariable Long id) {
        return service.clearPrice(id);
    }

    @GetMapping("/{id}/image")
    @Operation(summary = "Photo de l'article")
    @ApiResponse(responseCode = "404", description = "Pas de photo")
    public ResponseEntity<byte[]> image(@PathVariable Long id) {
        var i = service.image(id);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(i.contentType()))
                .cacheControl(CacheControl.noCache()).body(i.data());
    }

    @PutMapping(value = "/{id}/image", consumes = {"image/jpeg", "image/png", "image/webp"})
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Enregistrer ou remplacer la photo de l'article (corps = octets de l'image, max 5 Mo)")
    @ApiResponse(responseCode = "422", description = "Image invalide ou trop grande")
    public void putImage(@PathVariable Long id, @RequestHeader(HttpHeaders.CONTENT_TYPE) String contentType,
                         @RequestBody byte[] data) {
        service.saveImage(id, contentType, data);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Modifier un materiau (les anciens devis ne changent pas : snapshots)")
    @ApiResponse(responseCode = "404", description = "Materiau introuvable")
    public MaterialResponse update(@PathVariable Long id, @Valid @RequestBody MaterialRequest r) {
        return service.update(id, r);
    }
}
