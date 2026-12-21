-- Certains sites (Loger Togo) donnent la position exacte de l'annonce, et la periode du prix (jour, mois).
alter table prospect_listings add column latitude double precision;
alter table prospect_listings add column longitude double precision;
alter table prospect_listings add column price_period varchar(10);
create index idx_prospect_listings_geo on prospect_listings (latitude, longitude);
