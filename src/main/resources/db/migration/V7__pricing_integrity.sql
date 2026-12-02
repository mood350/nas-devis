-- Formes normalisees (sans accents, minuscules) : recherche SQL des observations avant toute limitation de resultats.
-- Remplies par V8 pour l'existant, par l'application ensuite.
alter table price_observations add column locality_key varchar(255) not null default '';
alter table price_observations add column characteristics_key varchar(255) not null default '';
create index idx_price_obs_resolution on price_observations (material_id, source_type, status, characteristics_key, locality_key, observed_on);

-- Un materiau peut exiger des caracteristiques : sans elles, aucun prix n'est calcule.
alter table materials add column characteristics_required boolean not null default false;

-- Date de l'observation la plus ancienne ayant servi au prix (ligne catalogue) ou de la saisie (prix manuel) :
-- base du controle de fraicheur a l'emission. Nul pour les lignes anterieures.
alter table quote_lines add column price_observed_on date;
