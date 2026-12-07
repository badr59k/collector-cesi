package com.collector.annonces_service.service;

import com.collector.annonces_service.model.Annonce;
import com.collector.annonces_service.security.RoleCollector;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LecteurTest {

    private static final String PROPRIETAIRE = "vendeur-sub";

    private static JwtAuthenticationToken jeton(String sub, GrantedAuthority... roles) {
        Jwt jwt = Jwt.withTokenValue("jeton").header("alg", "RS256").subject(sub).build();
        return new JwtAuthenticationToken(jwt, List.of(roles));
    }

    private static Annonce annonce(String statut, String vendeurId) {
        Annonce annonce = new Annonce(1L, "Titre", "Description", new BigDecimal("10.00"), statut);
        annonce.setVendeurId(vendeurId);
        return annonce;
    }

    @Test
    void sansAuthentificationLeLecteurEstAnonyme() {
        assertThat(Lecteur.depuis(null)).isEqualTo(Lecteur.anonyme());
        assertThat(Lecteur.depuis(new AnonymousAuthenticationToken("cle", "anonyme",
                AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")))).isEqualTo(Lecteur.anonyme());
    }

    @Test
    void rolesLusDepuisLeJwt() {
        assertThat(Lecteur.depuis(jeton("s", RoleCollector.SELLER.autorite())))
                .isEqualTo(new Lecteur("s", true, false));
        assertThat(Lecteur.depuis(jeton("a", RoleCollector.ADMIN.autorite())))
                .isEqualTo(new Lecteur("a", true, true));
        assertThat(Lecteur.depuis(jeton("b", RoleCollector.BUYER.autorite())))
                .isEqualTo(new Lecteur("b", false, false));
    }

    @Test
    void annoncePublieeVisibleDeTous() {
        Annonce publiee = annonce(Annonce.STATUT_PUBLIEE, PROPRIETAIRE);

        assertThat(Lecteur.anonyme().peutVoir(publiee)).isTrue();
        assertThat(new Lecteur("acheteur", false, false).peutVoir(publiee)).isTrue();
    }

    @Test
    void annonceNonPublieeVisibleDuSeulProprietaire() {
        for (String statut : List.of(Annonce.STATUT_EN_ATTENTE, Annonce.STATUT_REFUSEE)) {
            Annonce privee = annonce(statut, PROPRIETAIRE);
            assertThat(new Lecteur(PROPRIETAIRE, true, false).peutVoir(privee)).isTrue();
            assertThat(Lecteur.anonyme().peutVoir(privee)).isFalse();
            assertThat(new Lecteur("autre-vendeur", true, false).peutVoir(privee)).isFalse();
            // Meme "sub" sans role vendeur : pas de droit de proprietaire.
            assertThat(new Lecteur(PROPRIETAIRE, false, false).peutVoir(privee)).isFalse();
        }
    }

    @Test
    void administrateurVoitLesAnnoncesEnAttenteMaisPasLesRefuseesDAutrui() {
        Lecteur admin = new Lecteur("admin-sub", true, true);

        assertThat(admin.peutVoir(annonce(Annonce.STATUT_EN_ATTENTE, PROPRIETAIRE))).isTrue();
        assertThat(admin.peutVoir(annonce(Annonce.STATUT_REFUSEE, PROPRIETAIRE))).isFalse();
        assertThat(admin.peutVoir(annonce(Annonce.STATUT_REFUSEE, "admin-sub"))).isTrue();
    }

    @Test
    void annonceHistoriqueSansProprietaire() {
        Annonce historique = annonce(Annonce.STATUT_EN_ATTENTE, null);

        assertThat(new Lecteur(PROPRIETAIRE, true, false).peutVoir(historique)).isFalse();
        assertThat(new Lecteur("admin-sub", true, true).peutVoir(historique)).isTrue();
    }
}
