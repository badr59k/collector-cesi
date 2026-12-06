-- Proprietaire de l'annonce : identifiant Keycloak immuable du vendeur (claim "sub" du JWT).
--
-- Non destructif : ajout d'une colonne NULLABLE, sans valeur par defaut. PostgreSQL ne
-- reecrit pas la table et aucune ligne existante n'est modifiee.
--
-- Annonces historiques : leur vendeur_id reste NULL, ce qui signifie "proprietaire inconnu".
-- Aucun utilisateur n'est invente. Ces annonces ne pourront etre gerees que par un ADMIN
-- tant qu'un proprietaire n'aura pas ete rattache explicitement.
-- Toute nouvelle annonce recoit un vendeur_id, impose par le service a partir du JWT.
ALTER TABLE annonce ADD COLUMN IF NOT EXISTS vendeur_id VARCHAR(255);

-- Recherche future des annonces d'un vendeur ("mes annonces").
CREATE INDEX IF NOT EXISTS idx_annonce_vendeur_id ON annonce (vendeur_id);
