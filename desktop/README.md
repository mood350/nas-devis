# Application de bureau (Windows)

Un seul `.exe` pour le cœur devis : catalogue, prix, taxes, modèles, factures proforma, exports PDF, Word et Excel. Rust + SQLite ; les écrans sont ceux de `frontend/`, affichés par WebView2 (présent dans Windows 11). Ni Java, ni PostgreSQL, ni Node à l'exécution, et aucun port réseau ouvert. La prospection et l'envoi par e-mail restent dans l'application web.

## Installer
Télécharger `nasimmobilier.exe` depuis la [dernière version](https://github.com/mood350/nas-devis/releases/latest) et le lancer. Il n'est pas signé : Windows peut afficher un avertissement.

## Construire
```
cd frontend && npm ci && npm run build:desktop    # écrit desktop/ui, intégré dans l'exécutable
cd ../desktop && cargo test && cargo build --release    # target/release/nasimmobilier.exe
```

## Données
Dossier `%LOCALAPPDATA%\NAS-SARRA Immobilier` :
- `devis.db` : toutes les données. Sauvegarde = copier ce fichier, application fermée.
- `config.json` : identité de la société, règles de prix et de devis, relues au démarrage.

Les exports vont dans Téléchargements, sans jamais écraser un fichier existant, puis s'ouvrent.

## Reprendre les données de l'application Java
```
.\exporter-postgres.ps1 -Utilisateur <utilisateur PostgreSQL>    # lecture seule, écrit donnees.json
.\target\release\nasimmobilier.exe --import donnees.json
```
L'import est refusé si l'application contient déjà des articles ou des factures. Ensuite les deux bases vivent séparément : rien n'est synchronisé, et les numéros de factures pourraient se répéter si l'on crée dans les deux.

## Règles métier en double
Les calculs existent en Java et ici. `tests/java.json` contient les réponses du backend Java à 175 appels, rejouées par `cargo test`. Après un changement de règle côté Java, réenregistrer avec `node tests/scenario.mjs <adresse du backend>` sur une base **vide et jetable**, puis adapter le Rust.
