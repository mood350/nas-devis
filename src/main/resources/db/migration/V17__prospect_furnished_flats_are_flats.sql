-- Les appartements meubles de CoinAfrique rejoignent la categorie « appartements » (comme chez les autres sites).
update prospect_listings set category = 'appartements' where category = 'appartements-meubles';
