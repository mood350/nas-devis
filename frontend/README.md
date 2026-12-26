# Frontend de test — devis BTP

Interface **Next.js 16** (App Router, TypeScript, Tailwind) pour tester l'API Spring Boot à la main : référentiels, matériaux, relevés de prix, taxes, devis (création, édition, émission, PDF/DOCX) et modèles. Ce n'est pas une application de production : pas d'authentification, mise en forme minimale.

## Lancer

Prérequis : Node.js 20+ et le backend démarré (voir le `README.md` à la racine, par défaut sur `http://localhost:8080`).

```bash
cd frontend
npm install
npm run dev        # http://localhost:3000
```

Le navigateur n'appelle que `/api/...` sur le port 3000 : Next.js relaie vers le backend (`rewrites` dans `next.config.ts`), donc **aucun réglage CORS** n'est nécessaire. Si le backend n'est pas sur `localhost:8080` :

```bash
API_URL=http://mon-serveur:8080 npm run dev
```

Astuce : démarrez le backend avec `SPRING_PROFILES_ACTIVE=demo` pour avoir un catalogue et des prix fictifs (les devis qui les utilisent ne peuvent pas être émis).

## Pages

| Page | Contenu |
|---|---|
| `/` | état du backend, parcours conseillé |
| `/referentiels` | catégories, fournisseurs, unités, conversions d'unités |
| `/materiaux` | catalogue (facultatif) : création, activation, bouton **« Ajouter les articles courants »** (sable, ciment, gravier, fer, parpaing… sans aucun prix) |
| `/prix` | **résolution d'un prix** (médiane, confiance, relevés exclus et pourquoi), saisie et validation des relevés |
| `/taxes` | création et validation des taux |
| `/devis`, `/devis/nouveau`, `/devis/[id]` | liste ; **éditeur en forme de document** (client, chantier, lignes désignation / quantité / unité / prix, total en direct, boutons « + Sable », « + Ciment »…) ; détail : quantités et prix unitaires modifiables en ligne, ajout de ligne, recalcul des prix, émission, PDF / Word |
| `/modeles` | modèles de devis et création d'un devis depuis un modèle |

Un devis peut être fait **sans catalogue** : les articles courants sont proposés en suggestion et le prix est saisi à la main. Un article du catalogue reprend son unité et, quand des relevés de prix validés existent pour la ville du chantier, son prix.

Quitter `/devis/nouveau` enregistre un **brouillon** dès que la facture est complète ; sinon la saisie est gardée dans le navigateur (rien n'est envoyé au serveur). Sur le détail, les modifications partent l'une après l'autre avec `?version=` : si un autre onglet ou appareil a modifié la facture entre-temps, elle est rechargée et un message demande de recommencer.

## Structure

```
app/              pages (App Router)
components/       composants partagés (tableau, formulaire de ligne, CRUD générique, détail d'un devis…)
lib/api.ts        client de l'API (fetch + erreurs RFC 9457 lisibles) et types
lib/use-load.ts   petit hook de chargement
```

## Commandes

```bash
npm run dev       # développement
npm run build     # build de production (vérifie aussi les types)
npm run lint
```
