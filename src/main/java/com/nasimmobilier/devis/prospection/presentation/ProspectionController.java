package com.nasimmobilier.devis.prospection.presentation;

import com.nasimmobilier.devis.prospection.application.ProspectionService;
import com.nasimmobilier.devis.prospection.application.ProspectionService.Category;
import com.nasimmobilier.devis.prospection.application.ProspectionService.Progress;
import com.nasimmobilier.devis.prospection.application.ProspectionService.SearchRequest;
import com.nasimmobilier.devis.prospection.application.ProspectionService.SearchResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/prospection")
@RequiredArgsConstructor
@Tag(name = "Prospection", description = "Annonces de maisons, appartements... recueillies sur des sites tiers, autour d'une localite")
public class ProspectionController {

    private final ProspectionService service;

    @GetMapping("/categories")
    @Operation(summary = "Categories proposees par les sites branches")
    public List<Category> categories() {
        return service.categories();
    }

    @GetMapping("/progress")
    @Operation(summary = "Avancement de l'actualisation en cours (reponse vide hors lecture des sites)")
    public Progress progress() {
        return service.progress();
    }

    @PostMapping("/search")
    @Operation(summary = "Annonces autour d'une localite", description = "refresh=true relit d'abord les sites (lent : quelques dizaines de secondes) ; "
            + "les annonces sont gardees, puis filtrees par distance au centre.")
    public SearchResponse search(@Valid @RequestBody SearchRequest request) {
        return service.search(request);
    }
}
