# Contrat interne `GET /api/interne/annonces/{id}/contact`

Exemples de réponses `200` d'`annonces-service`, lus par les tests des **deux** services :

- `annonces-service` (`AnnonceInterneControllerTest`) vérifie que sa réponse est **strictement** identique à chaque exemple : mêmes champs, mêmes types, aucun champ en plus ;
- `messagerie-service` (`ResolveurAnnonceHttpTest`) vérifie que `ResolveurAnnonceHttp` interprète chaque exemple correctement.

Modifier un exemple change le contrat : les deux services doivent être adaptés dans la même Pull Request.

| Fichier | Cas |
|---|---|
| `publiee.json` | Annonce publiée : conversation possible |
| `en-attente.json` | Annonce en attente de modération : statut réel, conversation existante toujours ouverte |
| `refusee.json` | Annonce refusée : conversation en lecture seule |
| `sans-vendeur.json` | Annonce historique sans propriétaire : `vendeurId` vaut `null` |

Une annonce absente répond `404`, sans corps exploitable.
