# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

Microservice Spring Boot 4.1.2 / Java 21 de devis BTP (package `com.nasimmobilier.devis`). Voir `README.md` (endpoints, règles de prix, fiscalité) et `docs/ARCHITECTURE.md` (diagrammes, garanties ACID). **Aucune sécurité** (auth/rôles) : hors périmètre, ne pas l'ajouter sans demande.

## Commandes
- Build + tous les tests : `./mvnw clean verify` (le CI lance aussi `npm run lint`, `npm test` et `npm run build` dans `frontend/`)
- Un test : `./mvnw test -Dtest=QuoteFlowTest` ou `-Dtest=QuoteFlowTest#draftQuoteIsSoftDeleted`
- Lancer : `./mvnw spring-boot:run` avec `DB_USER` et `DB_PASSWORD` définis (aucun défaut ; le démarrage échoue sinon, voir `DatabaseCredentialsCheck`). Spring Boot **ne lit pas** `.env` (seul Docker Compose le lit). `DB_URL` est optionnel.
- Profil `demo` (`SPRING_PROFILES_ACTIVE=demo`) : charge `db/demo/V900__demo_catalog.sql`, prix fictifs, devis non émissibles.
- Wrapper Maven épinglé à **3.9.16** : 3.10.0 casse l'import Maven d'IntelliJ.

## Tests
- `QuoteFlowTest` (API complète, MockMvc sur H2 en mode PostgreSQL, profil `test`), `QuoteDbContractTest` (classe abstraite) rejouée par `QuoteDbContractH2Test` et `QuoteDbContractPostgresTest` (Testcontainers `postgres:16-alpine`, `disabledWithoutDocker = true` : 6 tests ignorés sans Docker local, exécutés par le CI).
- Nommer les tests d'intégration `*Test` (surefire n'exécute pas `*IT`).
- Ne jamais supprimer/désactiver un test pour passer.

## Architecture
Modules métier sous `devis/` : `categories, units, suppliers, catalog, pricing, taxes, quotes, documents`, plus `shared` (erreurs, `PageQuery`/`PageResponse`) et `configuration` (`app.company.*`, `app.pricing.*`, `app.quote.*`). Chaque module : `domain` (entités JPA = modèle de domaine, repositories Spring Data) / `application` (services `@Transactional`, DTO en `record` imbriqués) / `presentation` (contrôleurs). Pas de cycle : `catalog` ne dépend pas de `pricing`.

Points qui demandent de lire plusieurs fichiers :
- **Prix** : `PriceSelector` (filtres + médiane + confiance, pur) et `PricingEngine` (totaux/remise/taxes, pur) sans Spring ; `PriceResolutionService` les relie aux repositories. Un prix saisi sur l'article (`materials.unit_price`, source `ARTICLE`) prime sur les observations. Jamais de prix inventé : `PRICE_UNAVAILABLE` (HTTP 422, `code`). `COMMERCIAL` et `ADMINISTRATIVE_REFERENCE` ne sont jamais mélangés. Les observations sont append-only.
- **Taxes** : aucun taux par défaut ; un taux doit être créé puis validé, et référencé explicitement.
- **Devis** : snapshots (lignes, taxes, identité société, provenance du prix) ; `DRAFT` et `ISSUED` restent modifiables et supprimables (décision du propriétaire ; seule une 2e émission est refusée, 422), historique dans `quote_status_history`, verrou optimiste `@Version` (409), numéro `DEV-AAAA-000123` dérivé de l'id. Un changement de catalogue/prix ne modifie jamais un devis existant (sauf `/reprice`).
- **Mise en page par corps de métier** : `QuoteLayout` (module `quotes`) calcule `trades`/`recap` depuis les lignes (`section`, `block_title`, `kind`) ; forfaits `TRANSPORT`/`LABOUR` = quantité = montant, prix unitaire 1 ; honoraires `fees_percent` non taxés. Interrupteur `show_taxes` : désactivé, aucun terme HT/TTC/taxe dans les documents et aucune taxe acceptée (422) ; l'activer et fournir `taxCode` applique la taxe à toutes les lignes. Total en lettres (`AmountInWords`), RCCM et conditions de règlement sont figés dans le devis avec l'identité société. Modèle : `media/Devis Renovation Villa … .xlsx`.
- **E-mail facultatif** : `QuoteMailer` (documents) n'est actif que si `SPRING_MAIL_HOST` et `MAIL_FROM` sont définis (le starter mail ne crée un `JavaMailSender` que si `spring.mail.host` existe : ne jamais mettre `spring.mail.host=${...:}` dans `application.properties`) ; `POST /quotes/{id}/email` n'accepte qu'un devis `ISSUED`, avec un objet et un message fixes (ne pas réintroduire de texte libre sans authentification) et 30 envois par heure au plus. Les tests branchent un faux SMTP (`QuoteEmailTest`).
- **Prospection** (`prospection`) : `ListingSource` (un site = une classe, `CoinAfriqueSource` ne lit que `/categorie/` et `/annonce/`, `TogoImmobilierSource` que `/fr/categorie-togo-immo/` et `/fr/publier_une_annonce/`, `LogerTogoSource` (position exacte, JSON-LD) que `/recherche/` et `/annonces/`, `ImmoozSource` (JSON-LD) que `/tg/louer/` et `/tg/acheter/`, autorisés par leurs robots.txt), `PlaceFinder` (Overpass) et `Geocoder` (Nominatim) ; seul Loger Togo donne une position exacte (`byPosition`) ; pour les autres, la position est celle de la ville et le quartier est cherché dans le texte (`byText`). `ProspectionService` n'est volontairement pas transactionnel (appels réseau). Les tests n'appellent aucun site réel (`app.prospection.coinafrique=false`, faux `Geocoder`/`PlaceFinder`).
- **Exports** : `documents` rend PDF (Thymeleaf `templates/quotes/quote.html` → OpenHTMLtoPDF), DOCX et XLSX à formules vivantes (POI) depuis `QuoteResponse` ; `QuoteDocumentController` n'est volontairement pas transactionnel (le devis est lu par `QuoteService.get`, le rendu s'exécute sans connexion SQL).
- **Listes** : toutes paginées via `PageQuery` (tri sur liste blanche, sinon 400).
- **Garde-fous HTTP** (`configuration/WebGuard`, ce n'est pas de l'authentification) : écoute sur `127.0.0.1`, noms d'hôte autorisés (`ALLOWED_HOSTS`, y compris `X-Forwarded-Host` posé par le proxy Next.js), écritures cross-site refusées, corps limité à 6 Mo avec `Content-Length` obligatoire.
- **Suppression douce** : seulement `quotes` (brouillons et émis) et `quote_templates`, via `deleted_at` + `@SQLRestriction`. Hors cascade des enfants.

## Base de données
Flyway (`src/main/resources/db/migration`, actuellement V1–V17) ; Hibernate en `ddl-auto=validate`. Ne jamais modifier une migration déjà appliquée : en ajouter une. Le SQL doit fonctionner sur PostgreSQL **et** H2 (mode PostgreSQL, utilisé par les tests ; pas d'index partiels).

## Workflow Git
`main` est protégé : PR obligatoire, check CI `build` requis. Une branche `feature/...` ou `fix/...` par évolution, PR, puis squash-merge. Ne pas committer ni pousser sans demande explicite. Aucun secret versionné (`.env` est ignoré ; `.env.example` n'a que des placeholders).
