-- Aucun site ne donne de position exacte (CoinAfrique : celle de la ville) : le quartier est lu dans le texte.
drop index idx_prospect_listings_geo;
alter table prospect_listings drop column latitude;
alter table prospect_listings drop column longitude;
