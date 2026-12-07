package com.collector.messagerie_service.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ValidateurMessageTest {

    private final ValidateurMessage validateur = new ValidateurMessage();

    @Test
    void conserveUnTexteNormalEtNormaliseLesFinsDeLigne() {
        assertThat(validateur.valider("  \r\n Bonjour,\r\nla console est-elle toujours dispo ?\rMerci  \n"))
                .isEqualTo("Bonjour,\nla console est-elle toujours dispo ?\nMerci");
        assertThat(validateur.valider("Prix\t140 euros, annee 1989")).isEqualTo("Prix\t140 euros, annee 1989");
    }

    @Test
    void stockeLeHtmlCommeDuTexteBrutSansLInterpreter() {
        assertThat(validateur.valider("<b>Gras</b> <script>alert(1)</script>"))
                .isEqualTo("<b>Gras</b> <script>alert(1)</script>");
    }

    @Test
    void refuseUnMessageAbsent() {
        assertThatThrownBy(() -> validateur.valider(null))
                .isInstanceOf(MessageInvalideException.class)
                .hasMessage("Le message est obligatoire.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", " \n\t\r\n "})
    void refuseUnMessageVide(String vide) {
        assertThatThrownBy(() -> validateur.valider(vide))
                .isInstanceOf(MessageInvalideException.class)
                .hasMessage("Le message ne peut pas etre vide.");
    }

    @Test
    void accepteDeuxMilleCaracteresUnicodeEtRefuseAuDela() {
        String emoji = "😀";
        // 2000 caracteres comptes comme PostgreSQL (points de code), meme hors du plan de base.
        assertThat(validateur.valider("x".repeat(2000))).hasSize(2000);
        assertThat(validateur.valider(emoji.repeat(2000))).hasSize(4000);

        assertThatThrownBy(() -> validateur.valider("x".repeat(2001)))
                .isInstanceOf(MessageInvalideException.class)
                .hasMessage("Le message ne doit pas depasser 2000 caracteres.");
        assertThatThrownBy(() -> validateur.valider(emoji.repeat(2001)))
                .isInstanceOf(MessageInvalideException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ligne\u0000nulle", "sonnerie\u0007", "echappement\u001b[31m", "demi \uD800 paire"})
    void refuseLesCaracteresDeControleEtLesDemiPaires(String texte) {
        assertThatThrownBy(() -> validateur.valider(texte))
                .isInstanceOf(MessageInvalideException.class)
                .hasMessage("Le message contient des caracteres non autorises.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"ecris-moi a jean.dupont@mail.fr", "JEAN [AT] MAIL.COM", "jean (at) mail.com", "jean at mail.com"})
    void refuseUneAdresseEmail(String texte) {
        assertThatThrownBy(() -> validateur.valider(texte))
                .isInstanceOf(MessageInvalideException.class)
                .hasMessageContaining("une adresse email");
    }

    @ParameterizedTest
    @ValueSource(strings = {"appelle le 06 12 34 56 78", "+33 6 12 34 56 78", "06.12.34.56.78", "0033612345678",
        "06 12 34 56 78"})
    void refuseUnNumeroDeTelephoneMemeAvecDesEspacesInsecables(String texte) {
        assertThatThrownBy(() -> validateur.valider(texte))
                .isInstanceOf(MessageInvalideException.class)
                .hasMessageContaining("un numero de telephone");
    }

    @ParameterizedTest
    @ValueSource(strings = {"PayPal ?", "par virement", "Western Union", "western  union", "lydia", "wero", "mon IBAN"})
    void refuseUnPaiementHorsPlateforme(String texte) {
        assertThatThrownBy(() -> validateur.valider(texte))
                .isInstanceOf(MessageInvalideException.class)
                .hasMessageContaining("un moyen de paiement hors plateforme");
    }

    @ParameterizedTest
    @ValueSource(strings = {"Rendez-vous at noon au salon", "Paypalien", "Prix 140, 2 manettes, 1989"})
    void accepteLesTextesProchesSansCoordonnees(String texte) {
        assertThat(validateur.valider(texte)).isEqualTo(texte);
    }

    @Test
    void resteRapideSurUnTexteHostileDeLongueurMaximale() {
        long debut = System.nanoTime();
        assertThat(validateur.valider("a.".repeat(1000))).hasSize(2000);
        assertThat(validateur.valider("0 ".repeat(999) + "0")).hasSize(1999);
        // Ressemble au debut d'une adresse, sans domaine : accepte, et sans retour arriere couteux.
        assertThat(validateur.valider("a.".repeat(999) + "@")).hasSize(1999);
        // Borne large : seul un retour arriere exponentiel la depasserait.
        assertThat((System.nanoTime() - debut) / 1_000_000).isLessThan(2_000);
    }
}
