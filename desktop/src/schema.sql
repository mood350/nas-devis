-- Memes tables et colonnes que PostgreSQL (V1 a V18, sans la prospection) : l'import recopie les lignes telles quelles.
-- Montants en texte decimal exact (jamais en virgule flottante), dates en ISO, booleens en 0/1.
create table categories (id integer primary key, name text not null unique);
create table measure_units (id integer primary key, code text not null unique, name text not null);
create table suppliers (id integer primary key, name text not null unique, phone text, email text, address text);
create table unit_conversions (
    id integer primary key,
    from_unit_id integer not null references measure_units (id),
    to_unit_id integer not null references measure_units (id),
    factor text not null,
    unique (from_unit_id, to_unit_id)
);
create table tax_rates (
    id integer primary key, code text not null unique, label text not null, rate_percent text not null,
    validated integer not null default 0, validated_at text
);
create table materials (
    id integer primary key, reference text not null unique, name text not null,
    category_id integer not null references categories (id),
    unit_id integer not null references measure_units (id),
    active integer not null default 1, characteristics text, characteristics_required integer not null default 0,
    unit_price text, price_updated_on text
);
create table material_images (material_id integer primary key references materials (id), content_type text not null, data blob not null);
create table price_observations (
    id integer primary key,
    material_id integer not null references materials (id),
    supplier_id integer references suppliers (id),
    locality text not null,
    sale_unit_id integer not null references measure_units (id),
    unit_price text not null, observed_on text not null, source_type text not null,
    status text not null default 'PENDING', demo integer not null default 0,
    characteristics text, source_reference text, created_at text not null, validated_at text,
    locality_key text not null, characteristics_key text not null
);
create index idx_price_obs on price_observations (material_id, source_type, status, characteristics_key, locality_key, observed_on);
create table quotes (
    id integer primary key autoincrement, -- un numero de devis n'est jamais reutilise
    quote_number text unique, client_name text not null, client_address text, project_title text not null, site_location text not null,
    status text not null, issue_date text not null, validity_days integer not null,
    discount_percent text not null, transport_cost text not null, transport_tax_code text, transport_tax_label text, transport_tax_rate text,
    fees_percent text not null, fees_amount text not null, show_taxes integer not null,
    subtotal text not null, discount_amount text not null, net_ht text not null, tax_total text not null, total_ttc text not null,
    company_name text not null, company_tagline text not null, company_address text not null, company_phone text not null, company_email text not null,
    company_nif text not null, company_rccm text not null, company_payment text not null, company_website text not null,
    version integer not null, created_at text not null, deleted_at text
);
create table quote_lines (
    id integer primary key,
    quote_id integer not null references quotes (id),
    line_order integer not null,
    material_id integer references materials (id),
    designation text not null, unit_label text not null, quantity text not null, unit_price text not null, line_total text not null,
    tax_code text, tax_label text, tax_rate text,
    price_source text not null, price_confidence text, price_basis text, demo_price integer not null default 0, price_observed_on text,
    section text, block_title text, kind text not null default 'ITEM'
);
create index idx_quote_lines on quote_lines (quote_id, line_order);
create table quote_taxes (
    id integer primary key, quote_id integer not null references quotes (id),
    code text not null, label text not null, rate text not null, base_amount text not null, tax_amount text not null
);
create index idx_quote_taxes on quote_taxes (quote_id);
create table quote_status_history (
    id integer primary key, quote_id integer not null references quotes (id), from_status text, to_status text not null, changed_at text not null
);
create index idx_quote_history on quote_status_history (quote_id);
create table quote_templates (id integer primary key, name text not null unique, description text, deleted_at text);
create table quote_template_items (
    id integer primary key, template_id integer not null references quote_templates (id),
    material_id integer not null references materials (id), quantity text not null
);
create index idx_template_items on quote_template_items (template_id);

insert into measure_units (code, name) values
    ('u', 'Unite'), ('m', 'Metre lineaire'), ('m2', 'Metre carre'), ('m3', 'Metre cube'), ('kg', 'Kilogramme'),
    ('t', 'Tonne'), ('sac', 'Sac'), ('l', 'Litre'), ('f', 'Forfait'), ('barre', 'Barre');
insert into categories (name) values
    ('Gros oeuvre'), ('Second oeuvre'), ('Plomberie'), ('Electricite'), ('Peinture'), ('Main d''oeuvre');
insert into unit_conversions (from_unit_id, to_unit_id, factor)
    select f.id, t.id, '1000' from measure_units f, measure_units t where f.code = 't' and t.code = 'kg';
pragma user_version = 1;
