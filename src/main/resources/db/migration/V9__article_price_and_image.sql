-- Prix courant saisi par l'utilisateur (modifiable) et photo optionnelle de l'article.
alter table materials add column unit_price numeric(15, 2) check (unit_price >= 0);
alter table materials add column price_updated_on date;

-- Table separee : la liste du catalogue ne charge jamais les octets des images.
create table material_images (
    material_id  bigint primary key references materials (id),
    content_type varchar(50) not null,
    data         bytea not null
);
