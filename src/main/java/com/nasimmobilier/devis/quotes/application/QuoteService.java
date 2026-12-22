package com.nasimmobilier.devis.quotes.application;

import com.nasimmobilier.devis.catalog.application.MaterialService;
import com.nasimmobilier.devis.catalog.domain.Material;
import com.nasimmobilier.devis.configuration.CompanyProperties;
import com.nasimmobilier.devis.configuration.PricingProperties;
import com.nasimmobilier.devis.configuration.QuoteProperties;
import com.nasimmobilier.devis.pricing.domain.LocalityPolicy;
import com.nasimmobilier.devis.pricing.application.PriceResolutionService;
import com.nasimmobilier.devis.pricing.domain.PriceObservation.SourceType;
import com.nasimmobilier.devis.pricing.domain.PriceResolution;
import com.nasimmobilier.devis.quotes.domain.*;
import com.nasimmobilier.devis.shared.*;
import com.nasimmobilier.devis.taxes.application.TaxRateService;
import com.nasimmobilier.devis.taxes.domain.TaxRate;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.criteria.Predicate;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Set;

/** Cas d'usage devis. Chaque methode publique est UNE transaction : tout ou rien. */
@Service
@RequiredArgsConstructor
@Transactional
public class QuoteService {

    /** Bien au-dela d'un devis reel : borne la memoire et le temps d'export. */
    static final int MAX_LINES = 1000;

    public record LineRequest(
            @Schema(description = "Materiau du catalogue : designation, unite et prix sont figes depuis le catalogue", example = "1") Long materialId,
            @Schema(description = "Obligatoire sans materialId", example = "Main d'oeuvre macon") @Size(max = 255) String designation,
            @Schema(description = "Obligatoire sans materialId", example = "f") @Size(max = 20) String unit,
            @Schema(example = "12.5") @NotNull @DecimalMin("0.001") @Digits(integer = 12, fraction = 3) BigDecimal quantity,
            @Schema(description = "Prix manuel (sinon prix resolu depuis les observations validees)", example = "6500") @DecimalMin("0.00") @Digits(integer = 13, fraction = 2) BigDecimal unitPrice,
            @Schema(description = "Code d'un taux valide ; defaut : taxCode du devis ; sinon aucune taxe") @Size(max = 30) String taxCode,
            @Schema(description = "Corps de metier (section) de la ligne ; absent = devis sans decoupage", example = "Menuiserie aluminium") @Size(max = 150) String section,
            @Schema(description = "Sous-titre du bloc dans la section", example = "Rez-de-chaussee + R+1") @Size(max = 255) String block,
            @Schema(description = "ITEM (defaut) ou forfait du bloc : TRANSPORT / LABOUR (main d'oeuvre) ; pour un forfait, quantity = montant HT", example = "ITEM") @Pattern(regexp = "ITEM|TRANSPORT|LABOUR") String kind) {}

    public record QuoteRequest(
            @Schema(example = "M. Koffi Agbodjan") @NotBlank @Size(max = 200) String clientName,
            @Schema(example = "Quartier Adidogome, Lomé") @Size(max = 255) String clientAddress,
            @Schema(example = "Construction d'un mur de clôture") @NotBlank @Size(max = 255) String projectTitle,
            @Schema(description = "Localisation du chantier = localite de reference des prix", example = "Lomé") @NotBlank @Size(max = 255) String siteLocation,
            @Schema(description = "Defaut 30", example = "30") @Min(1) @Max(365) Integer validityDays,
            @Schema(description = "Remise en %, appliquee avant taxe ; defaut 0", example = "5") @DecimalMin("0") @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal discountPercent,
            @Schema(description = "Frais de transport HT, jamais remises ; defaut 0", example = "25000") @DecimalMin("0") @Digits(integer = 13, fraction = 2) BigDecimal transportCost,
            @Schema(description = "Taxe sur le transport (code valide) ; defaut aucune") @Size(max = 30) String transportTaxCode,
            @Schema(description = "Taxe par defaut des lignes sans taxCode ; defaut aucune") @Size(max = 30) String taxCode,
            @Schema(description = "Honoraires de suivi de chantier en % du sous-total (apres remise) ; defaut 0", example = "15") @DecimalMin("0") @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal feesPercent,
            @Schema(description = "Interrupteur HT/TTC/taxes ; defaut : actif si une taxe est fournie. Inactif : aucun de ces termes et aucune taxe") Boolean showTaxes,
            @Schema(description = "Obligatoire a la creation ; ignore en modification (utiliser les endpoints de lignes)") @Valid @Size(max = MAX_LINES) List<@NotNull LineRequest> lines) {}

    /** Modification d'une ligne : quantite, prix unitaire ou les deux (champ absent = inchange). */
    public record LineChange(@DecimalMin("0.001") @Digits(integer = 12, fraction = 3) BigDecimal quantity,
                             @DecimalMin("0.00") @Digits(integer = 13, fraction = 2) BigDecimal unitPrice) {}

    public record LineResponse(Long id, int order, Long materialId, String designation, String unit, BigDecimal quantity,
                               BigDecimal unitPrice, BigDecimal lineTotal, String taxCode, BigDecimal taxRate,
                               String priceSource, String priceConfidence, String priceBasis, boolean demoPrice,
                               String section, String block, String kind) {}

    /** Ligne de la mise en page par corps de metier ; kind : ITEM, TRANSPORT, LABOUR, BLOCK_TITLE, PURCHASES, SUBTOTAL. lineId nul pour les lignes calculees. */
    public record RowResponse(Long lineId, String number, String kind, String label, String unit, BigDecimal quantity,
                              BigDecimal unitPrice, BigDecimal total) {}

    /** Corps de metier : numeral romain ("" et title "" pour un devis sans decoupage), lignes dans l'ordre d'impression, sous-total. */
    public record TradeResponse(String numeral, String title, List<RowResponse> rows, BigDecimal subtotal) {}

    public record RecapLine(int number, String title, BigDecimal total) {}

    public record TaxResponse(String code, String label, BigDecimal rate, BigDecimal base, BigDecimal amount) {}

    public record StatusChangeResponse(String from, String to, LocalDateTime at) {}

    public record CompanyInfo(String name, String tagline, String address, String phone, String email, String nif, String rccm, String payment, String website) {
        /** Coordonnees de l'entreprise sur une ligne (pied de page des documents). */
        public String contactLine() {
            return java.util.stream.Stream.of(address, phone.isEmpty() ? "" : "Tél : " + phone, email, website, nif.isEmpty() ? "" : "NIF : " + nif,
                    rccm.isEmpty() ? "" : "RCCM : " + rccm).filter(s -> !s.isBlank()).collect(java.util.stream.Collectors.joining(" - "));
        }
    }

    public record QuoteResponse(Long id, Long version, String number, String status, CompanyInfo company, String clientName,
                                String clientAddress, String projectTitle, String siteLocation, LocalDate issueDate,
                                LocalDate validUntil, int validityDays, BigDecimal discountPercent,
                                BigDecimal subtotal, BigDecimal discountAmount, BigDecimal transportCost, BigDecimal feesPercent, BigDecimal feesAmount, BigDecimal netHt,
                                List<TaxResponse> taxes, BigDecimal taxTotal, BigDecimal totalTtc, String totalInWords, boolean showTaxes,
                                boolean containsDemoPrices, List<LineResponse> lines, List<TradeResponse> trades, List<RecapLine> recap,
                                /* total du recapitulatif, nul s'il differe du total general (remise, transport, taxe) */ BigDecimal recapTotal,
                                List<StatusChangeResponse> history) {}

    public record QuoteSummary(Long id, String number, String status, String clientName, String projectTitle,
                               BigDecimal totalTtc, LocalDate issueDate) {}

    private final QuoteRepository repository;
    private final MaterialService materials;
    private final PriceResolutionService resolution;
    private final TaxRateService taxRates;
    private final CompanyProperties company;
    private final QuoteProperties quoteProperties;
    private final PricingProperties pricing;
    private final LocalityPolicy localities;

    public QuoteResponse create(QuoteRequest r) {
        if (r.lines() == null || r.lines().isEmpty()) throw new BusinessRuleException("Une facture proforma doit comporter au moins une ligne");
        boolean anyTax = given(r.taxCode()) || given(r.transportTaxCode()) || r.lines().stream().anyMatch(l -> given(l.taxCode()));
        boolean taxed = r.showTaxes() != null ? r.showTaxes() : anyTax;
        if (!taxed && anyTax) throw new BusinessRuleException(TAXES_OFF);
        BigDecimal discount = discount(r);
        Quote q = new Quote(new CompanySnapshot(company.name(), company.tagline(), company.address(), company.phone(),
                company.email(), company.nif(), company.rccm(), company.payment().replace("\\n", "\n"), company.website()), r.clientName(), blank(r.clientAddress()), r.projectTitle(), r.siteLocation(),
                validity(r), discount, transport(r), tax(r.transportTaxCode()), fees(r.feesPercent()));
        q.setShowTaxes(taxed);
        Map<Long, Resolved> prices = new HashMap<>(); // un materiau n'est resolu qu'une fois par operation (jamais de cache global)
        q.addLines(r.lines().stream().map(l -> spec(q.getSiteLocation(), l, r.taxCode(), prices)).toList());
        repository.saveAndFlush(q); // l'id identity sert au numero ; unicite garantie par la contrainte SQL
        q.assignNumber();
        return flushAndRespond(q); // le numero modifie l'entite : sans flush, la version renvoyee serait deja perimee (0 au lieu de 1)
    }

    @Transactional(readOnly = true)
    public QuoteResponse get(Long id) {
        return toResponse(find(id));
    }

    @Transactional(readOnly = true)
    public PageResponse<QuoteSummary> search(Quote.Status status, PageQuery pq) {
        Specification<Quote> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (status != null) p.add(cb.equal(root.get("status"), status));
            if (!pq.search().isEmpty()) {
                String like = "%" + pq.search().toLowerCase() + "%";
                p.add(cb.or(cb.like(cb.lower(root.get("clientName")), like), cb.like(cb.lower(root.get("projectTitle")), like),
                        cb.like(cb.lower(root.get("quoteNumber")), like)));
            }
            return cb.and(p.toArray(Predicate[]::new));
        };
        return PageResponse.of(repository.findAll(spec, pq.pageable(Set.of("id", "issueDate", "clientName", "totalTtc", "status"),
                Sort.by(Sort.Direction.DESC, "id"))), q -> new QuoteSummary(q.getId(), q.getQuoteNumber(), q.getStatus().name(),
                q.getClientName(), q.getProjectTitle(), q.getTotalTtc(), q.getIssueDate()));
    }

    /** Modifie l'en-tete d'un brouillon (client, chantier, validite, remise, transport) et recalcule. */
    public QuoteResponse updateHeader(Long id, QuoteRequest r, Long expectedVersion) {
        Quote q = find(id, expectedVersion);
        // localites equivalentes (casse, accents, espaces, alias) : pas de nouvelle selection de prix
        boolean siteChanged = !localities.same(q.getSiteLocation(), r.siteLocation());
        // champ absent = valeur actuelle conservee (PUT partiel) ; "" = effacer (clientAddress, transportTaxCode)
        boolean taxed = r.showTaxes() != null ? r.showTaxes() : q.isShowTaxes();
        if (!taxed && (given(r.transportTaxCode()) || given(r.taxCode()))) throw new BusinessRuleException(TAXES_OFF);
        q.setShowTaxes(taxed);
        // taxCode : applique cette taxe a toutes les lignes ("" = la retirer) ; absent = lignes inchangees
        if (taxed && r.taxCode() != null) q.applyTaxToLines(tax(r.taxCode()));
        Quote.Tax transportTax = !taxed ? Quote.Tax.NONE : r.transportTaxCode() != null ? tax(r.transportTaxCode())
                : new Quote.Tax(q.getTransportTaxCode(), q.getTransportTaxLabel(), q.getTransportTaxRate());
        q.updateHeader(r.clientName(), r.clientAddress() != null ? blank(r.clientAddress()) : q.getClientAddress(), r.projectTitle(),
                r.siteLocation(), r.validityDays() != null ? r.validityDays() : q.getValidityDays(),
                r.discountPercent() != null ? discount(r) : q.getDiscountPercent(),
                r.transportCost() != null ? r.transportCost() : q.getTransportCost(), transportTax,
                r.feesPercent() != null ? r.feesPercent() : q.getFeesPercent());
        if (siteChanged) repriceCatalogLines(q, false); // les prix dependent de la localite ; PRICE_UNAVAILABLE annule tout
        return flushAndRespond(q);
    }

    public QuoteResponse addLine(Long id, LineRequest l, String defaultTaxCode, Long expectedVersion) {
        Quote q = find(id, expectedVersion);
        if (!q.isShowTaxes() && (given(defaultTaxCode) || given(l.taxCode()))) throw new BusinessRuleException(TAXES_OFF);
        if (q.getLines().size() >= MAX_LINES) throw new BusinessRuleException("Une facture proforma ne peut pas depasser " + MAX_LINES + " lignes");
        q.addLine(spec(q.getSiteLocation(), l, defaultTaxCode, new HashMap<>()));
        return flushAndRespond(q);
    }

    public QuoteResponse changeLine(Long id, Long lineId, LineChange r, Long expectedVersion) {
        if (r.quantity() == null && r.unitPrice() == null) throw new BusinessRuleException("Indiquez une quantite ou un prix unitaire");
        Quote q = find(id, expectedVersion);
        q.changeLine(lineId, r.quantity(), r.unitPrice());
        return flushAndRespond(q);
    }

    public QuoteResponse removeLine(Long id, Long lineId, Long expectedVersion) {
        Quote q = find(id, expectedVersion);
        q.removeLine(lineId);
        return flushAndRespond(q);
    }

    /** Re-selectionne les prix des lignes issues du catalogue (les prix manuels sont conserves). Tout ou rien. */
    public QuoteResponse reprice(Long id, Long expectedVersion) {
        Quote q = find(id, expectedVersion);
        repriceCatalogLines(q, true);
        return flushAndRespond(q);
    }

    /** articlePrices : reprendre aussi les prix saisis sur l'article (ils ne dependent pas de la localite). Tout ou rien : tous les prix sont resolus d'abord ; si au moins un manque, l'erreur les liste tous et rien n'est applique. */
    private void repriceCatalogLines(Quote q, boolean articlePrices) {
        Map<Long, Resolved> prices = new HashMap<>();
        Map<Long, Resolved> byLine = new LinkedHashMap<>();
        List<String> failures = new ArrayList<>();
        for (QuoteLine l : q.getLines()) {
            if (l.getMaterialId() == null || "MANUAL".equals(l.getPriceSource())
                    || !articlePrices && "ARTICLE".equals(l.getPriceSource())) continue;
            try {
                byLine.put(l.getId(), resolveOnce(materials.find(l.getMaterialId()), q.getSiteLocation(), prices));
            } catch (PriceUnavailableException e) {
                failures.add(l.getDesignation() + " : " + e.getMessage());
            }
        }
        if (!failures.isEmpty()) throw new PriceUnavailableException("a '" + q.getSiteLocation() + "' (facture proforma inchangee)", failures);
        byLine.forEach((lineId, r) -> q.repriceLine(lineId, r.price(), r.info()));
    }

    /** expectedVersion (optionnelle, sur toutes les modifications) : celle que l'utilisateur a vue ; sinon HTTP 409. */
    public QuoteResponse issue(Long id, Long expectedVersion) {
        Quote q = find(id, expectedVersion);
        rejectStalePrices(q);
        q.issue();
        return flushAndRespond(q);
    }

    public void delete(Long id, Long expectedVersion) {
        find(id, expectedVersion).softDelete();
    }

    /** Memes regles de fraicheur que le moteur de prix ; un prix manuel n'est controle que si app.quote.manual-price-max-age-days > 0. */
    private void rejectStalePrices(Quote q) {
        LocalDate today = LocalDate.now();
        List<QuotePricesStaleException.StaleLine> stale = q.getLines().stream().filter(l -> {
            LocalDate d = l.getPriceObservedOn();
            if ("CATALOG".equals(l.getPriceSource()))
                return d == null || ChronoUnit.DAYS.between(d, today) > pricing.maxObservationAgeDays(); // date inconnue = a actualiser
            int manualMax = quoteProperties.manualPriceMaxAgeDays();
            return manualMax > 0 && d != null && ChronoUnit.DAYS.between(d, today) > manualMax;
        }).map(l -> new QuotePricesStaleException.StaleLine(l.getId(), l.getDesignation(), l.getPriceObservedOn())).toList();
        if (!stale.isEmpty()) throw new QuotePricesStaleException(stale);
    }

    private Quote find(Long id, Long expectedVersion) {
        Quote q = find(id);
        if (expectedVersion != null && !expectedVersion.equals(q.getVersion()))
            throw new ObjectOptimisticLockingFailureException(Quote.class, id);
        return q;
    }

    private Quote find(Long id) {
        return repository.findWithLinesById(id).orElseThrow(() -> new NotFoundException("Facture proforma", id));
    }

    /** flush : detecte un conflit de version (HTTP 409) avant de repondre. */
    private QuoteResponse flushAndRespond(Quote q) {
        if (q.getStatus() == Quote.Status.ISSUED) q.checkIssuable(); // un devis emis reste modifiable, mais jamais vide ni en prix de demonstration
        repository.flush();
        return toResponse(q);
    }

    private record Resolved(BigDecimal price, Quote.PriceInfo info) {}

    private Resolved resolveOnce(Material m, String locality, Map<Long, Resolved> cache) {
        Resolved r = cache.get(m.getId());
        if (r == null) cache.put(m.getId(), r = resolve(m, locality));
        return r;
    }

    private Resolved resolve(Material m, String locality) {
        if (m.getUnitPrice() != null) // prix saisi par l'utilisateur : prioritaire sur les observations, sans limite d'age
            return new Resolved(m.getUnitPrice(), new Quote.PriceInfo("ARTICLE", null, "Prix de l'article saisi le " + m.getPriceUpdatedOn(), false, m.getPriceUpdatedOn()));
        PriceResolution pr = resolution.resolve(m.getId(), locality, LocalDate.now(), SourceType.COMMERCIAL);
        if (pr.status() != PriceResolution.Status.OK)
            throw new PriceUnavailableException(m.getReference(), pr.explanation());
        return new Resolved(pr.price(), new Quote.PriceInfo("CATALOG", pr.confidence().name(), pr.explanation(), pr.demo(), pr.oldestObservation()));
    }

    private Quote.LineSpec spec(String locality, LineRequest l, String defaultTaxCode, Map<Long, Resolved> prices) {
        Quote.Tax tax = tax(l.taxCode() != null && !l.taxCode().isBlank() ? l.taxCode() : defaultTaxCode);
        QuoteLine.Kind kind = l.kind() == null ? QuoteLine.Kind.ITEM : QuoteLine.Kind.valueOf(l.kind());
        String section = blank(l.section()), block = blank(l.block());
        if (kind != QuoteLine.Kind.ITEM) { // forfait du bloc : quantite = montant, prix unitaire 1, jamais lie au catalogue
            String name = blank(l.designation()) != null ? l.designation() : kind == QuoteLine.Kind.TRANSPORT ? "Transport" : "Main d'oeuvre";
            return new Quote.LineSpec(null, name, "", l.quantity(), BigDecimal.ONE, tax, Quote.PriceInfo.manual(), section, block, kind);
        }
        if (l.materialId() != null) {
            Material m = materials.find(l.materialId());
            if (!m.isActive()) throw new BusinessRuleException("Materiau inactif : " + m.getReference());
            Resolved r = l.unitPrice() != null ? new Resolved(l.unitPrice(), Quote.PriceInfo.manual()) : resolveOnce(m, locality, prices);
            return new Quote.LineSpec(m.getId(), l.designation() != null ? l.designation() : m.getName(), m.getUnit().getCode(),
                    l.quantity(), r.price(), tax, r.info(), section, block, kind);
        }
        if (l.designation() == null || l.unit() == null || l.unitPrice() == null)
            throw new BusinessRuleException("Sans materialId, designation, unit et unitPrice sont obligatoires");
        return new Quote.LineSpec(null, l.designation(), l.unit(), l.quantity(), l.unitPrice(), tax, Quote.PriceInfo.manual(), section, block, kind);
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static final String TAXES_OFF = "Activez les taxes (showTaxes) pour appliquer une taxe";

    private static boolean given(String code) {
        return code != null && !code.isBlank();
    }

    private Quote.Tax tax(String code) {
        TaxRate t = taxRates.applicable(code);
        return t == null ? Quote.Tax.NONE : new Quote.Tax(t.getCode(), t.getLabel(), t.getRatePercent());
    }

    private static BigDecimal fees(BigDecimal percent) {
        return percent != null ? percent : BigDecimal.ZERO;
    }

    private static int validity(QuoteRequest r) {
        return r.validityDays() != null ? r.validityDays() : 30;
    }

    private static BigDecimal transport(QuoteRequest r) {
        return r.transportCost() != null ? r.transportCost() : BigDecimal.ZERO;
    }

    private BigDecimal discount(QuoteRequest r) {
        BigDecimal d = r.discountPercent() != null ? r.discountPercent() : BigDecimal.ZERO;
        if (d.compareTo(quoteProperties.maxDiscountPercent()) > 0)
            throw new BusinessRuleException("Remise superieure au maximum autorise (%s %%)".formatted(quoteProperties.maxDiscountPercent()));
        return d;
    }

    private QuoteResponse toResponse(Quote q) {
        CompanySnapshot c = q.getCompany();
        List<TradeResponse> trades = QuoteLayout.trades(q.getLines());
        List<RecapLine> recap = QuoteLayout.recap(trades, q.getFeesPercent(), q.getFeesAmount());
        return new QuoteResponse(q.getId(), q.getVersion(), q.getQuoteNumber(), q.getStatus().name(),
                new CompanyInfo(c.getCompanyName(), c.getCompanyTagline(), c.getCompanyAddress(), c.getCompanyPhone(),
                        c.getCompanyEmail(), c.getCompanyNif(), c.getCompanyRccm(), c.getCompanyPayment(), c.getCompanyWebsite()),
                q.getClientName(), q.getClientAddress(), q.getProjectTitle(), q.getSiteLocation(), q.getIssueDate(),
                q.validUntil(), q.getValidityDays(), q.getDiscountPercent(), q.getSubtotal(), q.getDiscountAmount(),
                q.getTransportCost(), q.getFeesPercent(), q.getFeesAmount(), q.getNetHt(),
                q.getTaxes().stream().map(t -> new TaxResponse(t.getCode(), t.getLabel(), t.getRate(), t.getBaseAmount(), t.getTaxAmount())).toList(),
                q.getTaxTotal(), q.getTotalTtc(), AmountInWords.of(q.getTotalTtc()), q.isShowTaxes(), q.containsDemoPrices(),
                q.getLines().stream().map(this::toResponse).toList(), trades, recap, QuoteLayout.recapTotal(recap, q.getTotalTtc()),
                q.getHistory().stream().map(h -> new StatusChangeResponse(h.getFromStatus() == null ? null : h.getFromStatus().name(),
                        h.getToStatus().name(), h.getChangedAt())).toList());
    }

    private LineResponse toResponse(QuoteLine l) {
        return new LineResponse(l.getId(), l.getLineOrder(), l.getMaterialId(), l.getDesignation(), l.getUnitLabel(),
                l.getQuantity(), l.getUnitPrice(), l.getLineTotal(), l.getTaxCode(), l.getTaxRate(), l.getPriceSource(),
                l.getPriceConfidence(), l.getPriceBasis(), l.isDemoPrice(), l.getSection(), l.getBlockTitle(), l.getKind().name());
    }
}
