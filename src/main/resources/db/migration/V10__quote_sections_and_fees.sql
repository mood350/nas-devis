-- Devis par corps de metier : chaque ligne appartient a une section (corps de metier) et a un bloc facultatif ;
-- kind distingue les articles des montants forfaitaires de transport et de main d'oeuvre du bloc.
alter table quote_lines add column section varchar(150);
alter table quote_lines add column block_title varchar(255);
alter table quote_lines add column kind varchar(10) not null default 'ITEM';

-- Honoraires de suivi de chantier : % du sous-total (apres remise), ajoutes au net HT.
alter table quotes add column fees_percent numeric(5, 2) not null default 0 check (fees_percent between 0 and 100);
alter table quotes add column fees_amount numeric(15, 2) not null default 0;
