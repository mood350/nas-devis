# Exporte les donnees de l'application Java (PostgreSQL) vers un fichier JSON. Lecture seule : la base n'est pas modifiee.
# Ensuite : .\target\release\nasimmobilier.exe --import donnees.json
param(
    [string]$Sortie = "donnees.json",
    [string]$Serveur = "localhost",
    [int]$Port = 5432,
    [string]$Base = "nasimmobilier",
    [Parameter(Mandatory)][string]$Utilisateur
)
$ErrorActionPreference = "Stop"
$psql = (Get-Command psql -ErrorAction SilentlyContinue).Source
if (-not $psql) { $psql = Get-ChildItem "$env:ProgramFiles\PostgreSQL\*\bin\psql.exe" | Sort-Object { [int]$_.Directory.Parent.Name } | Select-Object -Last 1 -ExpandProperty FullName }
if (-not $psql) { throw "psql introuvable : installez les outils PostgreSQL." }
$tables = "categories", "measure_units", "suppliers", "unit_conversions", "tax_rates", "materials", "material_images", "price_observations",
    "quotes", "quote_lines", "quote_taxes", "quote_status_history", "quote_templates", "quote_template_items"
$paires = ($tables | ForEach-Object { "'$_', (select coalesce(json_agg(t), '[]') from $_ t)" }) -join ", "
$env:PGCLIENTENCODING = "UTF8"
# une seule requete : toutes les tables sont lues au meme instant ; psql demande le mot de passe
& $psql -h $Serveur -p $Port -U $Utilisateur -d $Base -X -A -t -v ON_ERROR_STOP=1 -o $Sortie -c "select json_build_object($paires)"
if ($LASTEXITCODE -ne 0) { throw "Export impossible." }
Write-Host "Donnees exportees dans $Sortie"
