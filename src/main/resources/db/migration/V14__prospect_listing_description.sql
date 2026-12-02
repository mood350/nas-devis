-- Texte (tronque) de l'annonce : sert a retrouver le quartier cite, car la position donnee par le site est celle de la ville.
alter table prospect_listings add column description varchar(1000);
