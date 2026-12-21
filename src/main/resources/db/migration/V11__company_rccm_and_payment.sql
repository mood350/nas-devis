-- Mentions d'une facture proforma figees a la creation, comme le reste de l'identite de l'entreprise :
-- RCCM et conditions de reglement (coordonnees bancaires, acompte...). Vides pour les documents deja crees.
alter table quotes add column company_rccm varchar(100) not null default '';
alter table quotes add column company_payment varchar(1000) not null default '';
