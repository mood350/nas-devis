-- Interrupteur « HT / TTC / taxes » : desactive, la facture proforma n'emploie aucun de ces termes et n'accepte aucune taxe.
-- Les documents existants qui portent deja une taxe restent en mode « avec taxes ».
alter table quotes add column show_taxes boolean not null default false;
update quotes set show_taxes = true
 where transport_tax_code is not null
    or exists (select 1 from quote_taxes t where t.quote_id = quotes.id)
    or exists (select 1 from quote_lines l where l.quote_id = quotes.id and l.tax_code is not null);
