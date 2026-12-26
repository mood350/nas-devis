# Nasim Immobilier — devis BTP

Un service web (API) pour **préparer des devis de chantier**.
Vous gardez un catalogue de matériaux et les prix relevés chez vos fournisseurs. Le service choisit un prix fiable, calcule la remise, les taxes et le total, puis exporte le devis en **PDF**, en **Word (DOCX)** ou en **Excel (XLSX, formules vivantes)**.

> ⚠️ **Pas d'authentification.** Tous les endpoints sont ouverts : n'exposez pas ce service tel quel sur Internet.
>
> Par défaut, l'API et l'interface n'écoutent que **votre machine**. L'API refuse aussi les noms d'hôte inconnus, les écritures déclenchées par un autre site web et les requêtes de plus de 6 Mo (ou sans `Content-Length`). Ces garde-fous ne remplacent pas une authentification : quiconque exécute un programme sur la machine garde un accès complet.
>
> Pour l'ouvrir à un réseau de confiance : `SERVER_ADDRESS=0.0.0.0` (API ; avec Docker, modifier aussi `ports` dans `docker-compose.yml`), `ALLOWED_HOSTS=192.168.1.20` (nom ou adresse tapé dans le navigateur) et, pour l'interface, `npm run dev -- -H 0.0.0.0`.

**Sommaire** : [Démarrer](#démarrer-en-3-minutes) · [Premier devis](#votre-premier-devis) · [Comment ça marche](#comment-ça-marche) · [Endpoints](#endpoints) · [Configuration](#configuration) · [Développer et tester](#développer-et-tester)

---

## Démarrer en 3 minutes

Il faut seulement [Docker](https://docs.docker.com/get-docker/).

```bash
cp .env.example .env        # puis ouvrez .env et choisissez un mot de passe : DB_PASSWORD=...
docker compose up --build   # PostgreSQL + l'application
```

Ouvrez ensuite **http://localhost:8080/swagger-ui.html** : c'est une page où l'on voit tous les endpoints et où l'on peut les essayer (bouton *Try it out*).

**Envie d'essayer avec des données ?** Dans `.env`, mettez `SPRING_PROFILES_ACTIVE=demo`. Un catalogue **fictif** est alors chargé (ciment, fers, sable, gravier, parpaings, PVC, câbles). Les devis qui utilisent ces prix portent la mention « DOCUMENT DE DÉMONSTRATION » et **ne peuvent pas être émis**.

### Interface de test (Next.js)

Pas envie de `curl` ? Le dossier [`frontend/`](frontend/) contient une interface web pour essayer toute l'API (catalogue, prix, devis, PDF/DOCX) :

```bash
cd frontend && npm install && npm run dev    # http://localhost:3000, le backend doit tourner sur :8080
```

Détails : [`frontend/README.md`](frontend/README.md).

### Application de bureau (Windows)

Le cœur devis existe aussi en un seul `.exe`, sans Java ni PostgreSQL : voir [`desktop/README.md`](desktop/README.md).

---

## Votre premier devis

### Le plus simple : des lignes saisies à la main

```bash
curl -X POST http://localhost:8080/api/quotes -H "Content-Type: application/json" -d '{
  "clientName": "M. Koffi Agbodjan",
  "projectTitle": "Mur de cloture",
  "siteLocation": "Lome",
  "lines": [
    { "designation": "Main d oeuvre macon", "unit": "f", "quantity": 1, "unitPrice": 5000 }
  ]
}'
```

> Sous Windows, un terminal peut mal envoyer les accents (erreur `400`) : l'exemple n'en contient pas. Pour des textes accentués, utilisez plutôt Swagger UI.

La réponse contient l'`id` du devis, son numéro (`DEV-2026-000001`) et le total. Avec cet `id` (ici `1`) :

| Je veux… | J'ouvre / j'appelle |
|---|---|
| télécharger le PDF | http://localhost:8080/api/quotes/1/pdf (dans le navigateur) |
| télécharger le Word | http://localhost:8080/api/quotes/1/docx |
| télécharger l'Excel | http://localhost:8080/api/quotes/1/xlsx |
| ajouter une ligne | `POST /api/quotes/1/lines` |
| **émettre** le devis (il reste modifiable) | `POST /api/quotes/1/issue` |

> Aucune taxe n'est appliquée tant que vous n'en avez pas créé une (voir [Taxes](#taxes)).

### Devis par corps de métier (modèle Excel)

Chaque ligne peut porter un `section` (corps de métier : « Menuiserie aluminium »…) et un `block` (sous-titre : « Rez-de-chaussée + R+1 »). Deux lignes spéciales par bloc : `"kind": "TRANSPORT"` et `"kind": "LABOUR"` (main d'œuvre), dont `quantity` est le **montant** forfaitaire (se corrige comme une quantité). Le devis est alors mis en page comme le modèle : corps de métier numérotés (I, II…), lignes `1.1`, `1.2`…, **Total Achats** (articles + transport), main d'œuvre, **sous-total** du bloc puis du corps de métier, **SOUS-TOTAL GÉNÉRAL**, **honoraires de suivi** (`feesPercent`, en % du sous-total après remise, non taxés), **TOTAL GÉNÉRAL** et **récapitulatif** par corps de métier. La réponse contient `trades` et `recap` (utilisés tels quels par le PDF, le Word et l'interface). Sans `section`, le devis reste plat, sans récapitulatif.

### Articles gardés en base (prix saisi par l'utilisateur)

Un article saisi une fois reste au catalogue avec son prix : `POST /api/materials/quick` (`name`, `unit`, `unitPrice`, `category` facultative) le crée s'il est inconnu (catégorie « Divers » par défaut) ou met son prix à jour (le nom est comparé sans tenir compte de la casse). Ensuite une ligne `{ "materialId": 3, "quantity": 10 }` reprend ce prix (`priceSource` = `ARTICLE`) ; il est prioritaire sur les relevés. Si le prix change, on le modifie (`PUT /api/materials/{id}` avec `unitPrice`, ou à nouveau `quick`) : les devis déjà créés ne bougent pas, un brouillon se met à jour avec `/reprice`. Le formulaire de devis fait cet enregistrement tout seul.

Photo d'un article : `PUT /api/materials/{id}/image` (jpeg, png ou webp, 5 Mo max) et `GET /api/materials/{id}/image`. Pour importer les photos de `media/` avec leurs prix : `node media/import.mjs` (API démarrée ; relançable sans doublon).

### Avec les prix du catalogue

Au lieu de `designation` / `unit` / `unitPrice`, une ligne peut désigner un matériau : `{ "materialId": 3, "quantity": 10 }`. Le service retrouve alors le prix tout seul, à partir des relevés de prix validés (voir [Prix](#le-prix-dun-matériau)).

Avec le profil `demo`, cherchez un matériau (`GET /api/materials?q=ciment`), notez son `id`, et utilisez-le dans une ligne.

---

## Comment ça marche

```
 Matériaux ──┐
             ├─►  prix choisi (médiane)  ─►  lignes du devis  ─►  DEVIS BROUILLON  ─►  DEVIS ÉMIS  ─►  PDF / Word
 Relevés de  ┘    des relevés validés        (copie figée)         modifiable          modifiable
 prix validés
```

### Le prix d'un matériau
Un **relevé de prix** dit : « ce fournisseur vend ce matériau tant, dans cette ville, à cette date ». Un relevé est créé en attente (`PENDING`), puis **validé à la main** (`POST /api/price-observations/{id}/validate`). Seuls les relevés validés comptent.

Le prix d'une ligne est la **médiane** des relevés qui :
- sont validés, de type `COMMERCIAL`,
- viennent de la **même ville** que le chantier (`siteLocation`),
- ont les **mêmes caractéristiques** que le matériau,
- ont une unité convertible vers celle du matériau,
- ne sont ni futurs ni vieux de plus de **90 jours**.

Il en faut au moins **2**. Sinon la réponse est une erreur `422` avec `code: PRICE_UNAVAILABLE` : **le service n'invente jamais un prix**. Une confiance accompagne chaque prix :

| Confiance | Quand |
|---|---|
| `HIGH` | au moins 3 relevés, au moins 2 fournisseurs, écart max/min ≤ 25 % de la médiane |
| `MEDIUM` | au moins 2 relevés venant d'au moins 2 fournisseurs |
| `LOW` | le reste (par exemple un seul fournisseur) |

Les prix `ADMINISTRATIVE_REFERENCE` (barèmes officiels) sont gardés à part et ne sont **jamais mélangés** aux prix commerciaux.

**Variantes** : un prix n'est calculé qu'avec les observations de la **même** variante (« CPJ 35 » ≠ « CPJ 42,5 » ; casse, accents, espaces et virgule décimale ignorés). Un matériau sans caractéristiques ne correspond qu'à des observations elles aussi sans caractéristiques ; avec `characteristicsRequired: true` et sans caractéristiques, aucun prix n'est calculé (statut `MATERIAL_UNDERSPECIFIED`).

**Unités** : si un fournisseur vend en tonnes un matériau compté en kg, déclarez la conversion (`POST /api/unit-conversions` : 1 t = 1000 kg). Le sens inverse est déduit : ne le déclarez pas une seconde fois.

### Les calculs d'un devis
1. total d'une ligne = quantité × prix unitaire
2. sous-total HT = somme des lignes
3. remise (en %) appliquée **avant** la taxe
4. transport ajouté **après** la remise (jamais remisé)
5. taxe calculée par taux, sur chaque base
6. total TTC = net HT + taxes

**Arrondis.** Chaque montant dérivé (total de ligne, remise, taxe) est arrondi une seule fois, `HALF_UP`, à 2 décimales ; les sommes sont exactes et le prix unitaire n'est jamais arrondi autrement qu'à sa saisie (2 décimales). Les PDF/Word affichent ces montants tels quels. **Aucun arrondi à l'unité de paiement du franc CFA (XOF) n'est appliqué** : c'est une décision comptable à valider ; tant qu'elle n'est pas prise, les centimes ne doivent pas être présentés comme des unités payables.

### Taxes
**Aucun taux n'existe par défaut.** Pour taxer : créer un taux (`POST /api/tax-rates`), le **valider** (`POST /api/tax-rates/{code}/validate`), puis l'indiquer par son code (`taxCode` sur une ligne ou sur tout le devis, `transportTaxCode` pour le transport).

### Vie d'un devis
- **Brouillon (`DRAFT`)** : on modifie l'en-tête, les lignes, les quantités et les prix unitaires (un prix modifié à la main est conservé par `/reprice`). Les prix restent figés jusqu'à `POST /quotes/{id}/reprice`, qui recalcule les prix du catalogue (les prix saisis à la main sont conservés). Changer le chantier refait ce calcul, sauf pour les prix saisis sur l'article (ils ne dépendent pas de la ville), **seulement si la localité change vraiment** : « Lomé », « LOME » et « lomé » sont la même ville (casse, accents et espaces ignorés ; des alias peuvent être déclarés avec `app.pricing.locality-aliases`). Si un seul matériau n'a pas de prix fiable dans la nouvelle ville, tout est refusé (`422`, tous les matériaux concernés sont listés) et le devis reste inchangé.
- **Émission et fraîcheur des prix** : un brouillon dont un prix catalogue est plus ancien que `app.pricing.max-observation-age-days` (90 jours) est refusé à l'émission (`422`, code `QUOTE_PRICES_STALE`, avec les lignes et dates concernées). Rien n'est modifié automatiquement : appelez `POST /quotes/{id}/reprice`, relisez les nouveaux montants, puis émettez. Les prix saisis à la main ne sont contrôlés que si `app.quote.manual-price-max-age-days` est supérieur à 0 (0 par défaut).
- **Émis (`ISSUED`)** : le devis reste **modifiable** (en-tête, lignes, quantités, `/reprice`). Le catalogue et les prix qui évoluent ne le modifient jamais tout seuls : le prix, les taxes et l'identité de l'entreprise sont copiés dans le devis.
- **Suppression** : `DELETE /api/quotes/{id}` fonctionne pour un brouillon comme pour un devis émis. C'est une **suppression douce** : la ligne reste en base (`deleted_at`), masquée de toutes les listes et lectures (404).
- Supprimer un brouillon ou un modèle est une **suppression douce** : il disparaît de l'API mais reste en base.
- **Deux personnes sur le même brouillon ?** Ajoutez `?version=<la version lue dans le devis>` à toute modification, au recalcul des prix (`reprice`), à l'émission ou à la suppression : si quelqu'un est passé avant vous, vous recevez `409` au lieu d'écraser son travail.

### Erreurs
Format standard (RFC 9457) : `400` requête invalide · `404` introuvable · `409` doublon ou modification simultanée · `422` règle métier non respectée (devis émis, prix indisponible, remise trop forte…).

---

## Endpoints

Tout est sous `/api`. Les listes sont paginées : `page`, `size` (1 à 100), `sort=champ,asc|desc`, `q` (recherche). Pour tout voir et essayer : [Swagger UI](http://localhost:8080/swagger-ui.html).

| Ressource | Endpoints |
|---|---|
| Catégories, fournisseurs, unités | `GET/POST /categories`, `/suppliers`, `/units` · `PUT/DELETE /{id}` |
| Conversions d'unités | `GET/POST /unit-conversions` · `DELETE /unit-conversions/{id}` |
| Matériaux | `GET/POST /materials` · `GET/PUT /materials/{id}` · `DELETE /materials/{id}/price` (retirer le prix saisi) |
| Relevés de prix | `GET/POST /price-observations` · `POST /price-observations/{id}/validate` ou `/reject` |
| Prix d'un matériau | `GET /materials/{id}/price-resolution?locality=Lomé` (prix choisi et explication) · `GET /materials/{id}/prices` (historique) |
| Taxes | `GET/POST /tax-rates` · `POST /tax-rates/{code}/validate` |
| Devis | `GET/POST /quotes` · `GET/PUT/DELETE /quotes/{id}` · `POST /quotes/{id}/lines` · `PUT/DELETE /quotes/{id}/lines/{lineId}` · `POST /quotes/{id}/reprice` · `POST /quotes/{id}/issue` |
| Modèles de devis | `GET/POST /quote-templates` · `DELETE /quote-templates/{id}` · `POST /quote-templates/{id}/quotes` (crée un devis depuis le modèle) |
| Exports | `GET /quotes/{id}/pdf` · `GET /quotes/{id}/docx` · `GET /quotes/{id}/xlsx` |

---

## Sauvegarder les factures proforma

Avec Docker Compose, **tout** est dans le volume `pgdata` : un disque en panne ou `docker compose down -v` efface tout. Planifiez cette commande (Planificateur de tâches, `cron`) et copiez le fichier **sur une autre machine** :

```bash
docker compose exec -T db pg_dump -U nasim nasimmobilier > sauvegarde.sql
```

Restaurer dans une base vide : `docker compose exec -T db psql -U nasim -d nasimmobilier < sauvegarde.sql`.

---

## Envoi par e-mail (facultatif)

Une facture proforma **émise** peut être envoyée au client depuis l'écran (bouton « Envoyer au client ») ou par `POST /api/quotes/{id}/email` (`to`, `formats` : `pdf` par défaut, `docx`, `xlsx`). L'objet et le message sont fixes et les envois limités à 30 par heure : l'API n'a pas d'authentification. C'est **totalement optionnel** : sans serveur SMTP configuré, le bouton n'apparaît pas et l'application fonctionne comme avant. Pour l'activer, définissez dans `.env` : `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD` (voir `.env.example`) et `MAIL_FROM` (expéditeur).

## Prospection (annonces autour d'une localité)

La page **Prospection** rassemble les annonces de maisons, appartements, chambres… des sites branchés (**CoinAfrique Togo**, **Togo Immobilier**, **Loger Togo**, **immooz Togo**, **Wiinia**, **Habitat-Afrik**, **Imonga**, **LandLw**, **Afribaba**, **Dorilus**, **Icielabas**, **Residanzia**, **Immo Aneho** et **Phillison**), autour d'une localité et d'un périmètre en km.
- `POST /api/prospection/search` : `locality`, `radiusKm`, `categories`, `offer` (`LOCATION` / `VENTE`), `refresh` (relit les sites avant de répondre : lent, quelques dizaines de secondes).
- `GET /api/prospection/progress` : étape de l'actualisation en cours (`step`, `done`, `total`), réponse vide hors lecture des sites.
- Le centre vient d'OpenStreetMap (Nominatim) ; les quartiers voisins aussi (Overpass). Seul **Loger Togo** donne la **position exacte** des annonces ; les autres ne donnent que la **ville** : le quartier est lu dans le **texte** de l'annonce (ou son champ « quartier »), donc le périmètre est approximatif. Les annonces qui ne citent aucun quartier du périmètre sont comptées (`unlocated`), pas affichées. Une annonce disparue des listes depuis plus de 30 jours n'est plus proposée (elle est sans doute déjà louée).
- Politesse : seules les pages autorisées par le `robots.txt` du site sont lues, avec une requête à la fois et une pause entre elles. Seuls le lien, le titre, le prix, une vignette et le début du texte sont gardés.
- **Residanzia** et **Phillison** publient surtout des annonces anciennes (2024-2025) : vérifiez la disponibilité, ou éteignez le site avec `app.prospection.<nom>=false` (`residanzia`, `phillison`…).
- Ajouter un site = une entrée dans `ListingSites` s'il suffit de suivre ses liens d'annonces ; sinon une classe qui implémente `ListingSource` (voir `CoinAfriqueSource`).

## Configuration

Deux variables sont **obligatoires** : `DB_USER` et `DB_PASSWORD` (aucune valeur par défaut ; sans elles l'application refuse de démarrer et dit laquelle manque). Les autres sont facultatives.

| Variable | Rôle | Défaut |
|---|---|---|
| `DB_USER`, `DB_PASSWORD` | accès à PostgreSQL | **obligatoires** |
| `DB_URL` | URL JDBC | `jdbc:postgresql://localhost:5432/nasimmobilier` |
| `COMPANY_NAME`, `COMPANY_ADDRESS`, `COMPANY_PHONE`, `COMPANY_EMAIL`, `COMPANY_WEBSITE`, `COMPANY_NIF`, `COMPANY_RCCM`, `COMPANY_PAYMENT` | identité imprimée sur les devis | `NAS-SARRA Immobilier`, `Lome, Togo`, coordonnées de l'entreprise (`application.properties`), règlement vide |
| `COMPANY_LOGO` | logo PNG | `classpath:logo.png` (un exemple à remplacer) |
| `PRICING_MAX_AGE_DAYS` | âge maximum d'un relevé de prix | `90` |
| `PRICING_MIN_OBSERVATIONS` | nombre minimum de relevés | `2` |
| `PRICING_REQUIRE_SAME_LOCALITY` | exiger la même ville | `true` |
| `QUOTE_MAX_DISCOUNT_PERCENT` | remise maximale d'un devis (%) | `100` |
| `SPRING_PROFILES_ACTIVE` | `demo` charge le catalogue fictif | vide |
| `SERVER_ADDRESS` | adresse d'écoute de l'API (`0.0.0.0` l'ouvre au réseau) | `127.0.0.1` |
| `ALLOWED_HOSTS` | noms d'hôte acceptés en plus de `localhost`, `127.0.0.1`, `[::1]` | vide |

**Avec Docker Compose**, ces variables se mettent dans le fichier `.env` (jamais versionné). Le compose fixe lui-même `DB_USER=nasim` et `DB_URL`. L'application tourne sans droits root dans son conteneur, avec un contrôle de santé intégré (`docker ps` affiche `healthy`).

**Sans Docker** (IntelliJ ou `./mvnw spring-boot:run`) : Spring Boot **ne lit pas** `.env`.
- IntelliJ : *Run → Edit Configurations → NasimmobilierApplication → Environment variables* : `DB_USER=...;DB_PASSWORD=...`
- Terminal : exportez les variables avant `./mvnw spring-boot:run`.

Il faut alors un PostgreSQL local dont la base `nasimmobilier` existe déjà (le service crée les tables, pas la base).

---

## Développer et tester

```bash
./mvnw clean verify     # compile et lance tous les tests (c'est ce que fait le CI)
./mvnw test -Dtest=QuoteFlowTest    # un seul test
```

- Les tests tournent sur une base H2 en mémoire : aucun Docker nécessaire.
- 6 tests supplémentaires tournent sur un **vrai PostgreSQL 16** (Testcontainers). Sans Docker ils sont **ignorés** (« skipped ») ; le CI, lui, les exécute.
- La branche `main` est protégée : passer par une pull request, le contrôle CI `build` doit être vert.
- Le schéma de la base est géré par des migrations (`src/main/resources/db/migration`). Ne modifiez jamais une migration déjà appliquée : ajoutez-en une nouvelle.

Pour l'architecture, les diagrammes et les garanties de transaction : [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).
