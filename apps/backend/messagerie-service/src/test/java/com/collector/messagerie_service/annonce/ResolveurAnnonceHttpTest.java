package com.collector.messagerie_service.annonce;

import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Chemin machine a machine reel : jeton de service obtenu en client credentials, puis appel du
 * contrat interne d'annonces-service. Un serveur HTTP local joue Keycloak (point d'obtention de
 * jeton) et annonces-service ; le client OAuth2 de Spring Security n'est pas simule.
 */
class ResolveurAnnonceHttpTest {

    private static final String CHEMIN_JETON = "/realms/collector/protocol/openid-connect/token";
    private static final String JETON_SERVICE = "jeton-service-de-test";

    /** Reponse programmee du faux annonces-service. */
    private record Reponse(int statut, String corps, long attenteMillisecondes) {
    }

    /** Requete recue par le faux serveur. */
    private record Requete(String methode, String chemin, String autorisation, String accept, String corps) {
    }

    private final List<Requete> demandesDeJeton = new CopyOnWriteArrayList<>();
    private final List<Requete> appelsAnnonces = new CopyOnWriteArrayList<>();
    private volatile Reponse reponseJeton;
    private volatile Reponse reponseAnnonces;
    private ExecutorService fils;
    private HttpServer serveur;

    @BeforeEach
    void demarrer() throws IOException {
        reponseJeton = new Reponse(200,
                "{\"access_token\":\"" + JETON_SERVICE + "\",\"token_type\":\"Bearer\",\"expires_in\":300}", 0);
        reponseAnnonces = new Reponse(200, contact(7, "PUBLIEE", "\"vendeur-sub\""), 0);
        fils = Executors.newCachedThreadPool();
        serveur = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        serveur.setExecutor(fils);
        serveur.createContext(CHEMIN_JETON, echange -> repondre(echange, demandesDeJeton, reponseJeton));
        serveur.createContext("/api/interne/annonces/", echange -> repondre(echange, appelsAnnonces, reponseAnnonces));
        serveur.start();
    }

    @AfterEach
    void arreter() {
        serveur.stop(0);
        fils.shutdownNow();
        SecurityContextHolder.clearContext();
    }

    private static String contact(long id, String statut, String vendeurJson) {
        return "{\"annonceId\":" + id + ",\"statut\":\"" + statut + "\",\"vendeurId\":" + vendeurJson + ",\"titre\":\"ignore\"}";
    }

    private static void repondre(HttpExchange echange, List<Requete> journal, Reponse reponse) throws IOException {
        String corps = new String(echange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        journal.add(new Requete(echange.getRequestMethod(), echange.getRequestURI().getPath(),
                echange.getRequestHeaders().getFirst("Authorization"), echange.getRequestHeaders().getFirst("Accept"), corps));
        try {
            Thread.sleep(reponse.attenteMillisecondes());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        byte[] octets = reponse.corps().getBytes(StandardCharsets.UTF_8);
        echange.getResponseHeaders().add("Content-Type", "application/json");
        echange.sendResponseHeaders(reponse.statut(), octets.length == 0 ? -1 : octets.length);
        try (OutputStream sortie = echange.getResponseBody()) {
            sortie.write(octets);
        }
    }

    private ProprietesAnnoncesService proprietes(Duration delaiReponse) {
        return proprietes(null, delaiReponse);
    }

    private ProprietesAnnoncesService proprietes(String scope, Duration delaiReponse) {
        String base = "http://localhost:" + serveur.getAddress().getPort();
        return new ProprietesAnnoncesService(base, base + CHEMIN_JETON, "collector-messagerie", "secret-de-test",
                scope, Duration.ofSeconds(1), delaiReponse);
    }

    private ResolveurAnnonce resolveur() {
        return new ResolutionAnnonceConfig().resolveurAnnonce(proprietes(Duration.ofSeconds(2)));
    }

    // --- Succes ---

    @Test
    void obtientUnJetonDeServicePuisLitLAnnonce() {
        assertThat(resolveur().resoudre(7)).contains(new AnnonceContact(7, "PUBLIEE", "vendeur-sub"));

        // Client credentials aupres de Keycloak : client confidentiel, sans scope (la permission est un
        // role client affecte au compte de service).
        assertThat(demandesDeJeton).hasSize(1);
        Requete jeton = demandesDeJeton.get(0);
        assertThat(jeton.methode()).isEqualTo("POST");
        assertThat(URLDecoder.decode(jeton.corps(), StandardCharsets.UTF_8))
                .contains("grant_type=client_credentials").doesNotContain("scope=");
        assertThat(jeton.autorisation()).startsWith("Basic ");
        assertThat(new String(Base64.getDecoder().decode(jeton.autorisation().substring(6)), StandardCharsets.UTF_8))
                .isEqualTo("collector-messagerie:secret-de-test");

        // Contrat interne d'annonces-service, avec le jeton de service.
        assertThat(appelsAnnonces).singleElement().satisfies(appel -> {
            assertThat(appel.methode()).isEqualTo("GET");
            assertThat(appel.chemin()).isEqualTo("/api/interne/annonces/7/contact");
            assertThat(appel.autorisation()).isEqualTo("Bearer " + JETON_SERVICE);
            assertThat(appel.accept()).contains("application/json");
        });
    }

    @Test
    void reutiliseLeJetonDeServiceEtNeTransmetJamaisLeJetonDeLUtilisateur() {
        ResolveurAnnonce resolveur = resolveur();
        for (String utilisateur : new String[] {"acheteur-1", "acheteur-2"}) {
            Jwt jwt = Jwt.withTokenValue("jeton-utilisateur-" + utilisateur).header("alg", "RS256").subject(utilisateur).build();
            SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));

            resolveur.resoudre(7);
        }

        // Un seul jeton de service pour tous les utilisateurs, jamais le jeton d'un utilisateur.
        assertThat(demandesDeJeton).hasSize(1);
        assertThat(appelsAnnonces).hasSize(2)
                .allSatisfy(appel -> assertThat(appel.autorisation()).isEqualTo("Bearer " + JETON_SERVICE));
    }

    @Test
    void scopeDemandeSeulementSilEstConfigure() {
        new ResolutionAnnonceConfig().resolveurAnnonce(proprietes("messagerie-interne", Duration.ofSeconds(2))).resoudre(7);

        assertThat(URLDecoder.decode(demandesDeJeton.get(0).corps(), StandardCharsets.UTF_8)).contains("scope=messagerie-interne");
    }

    /**
     * Contrat partage avec annonces-service (apps/backend/contrats/annonces-contact) : les memes
     * exemples sont produits strictement par AnnonceInterneControllerTest, et interpretes ici.
     */
    @ParameterizedTest
    @ValueSource(strings = {"publiee.json", "en-attente.json", "refusee.json", "sans-vendeur.json"})
    void interpreteLeContratPartageAvecAnnoncesService(String exemple) throws IOException {
        String corps = Files.readString(Path.of("..", "contrats", "annonces-contact", exemple));
        long id = ((Number) JsonPath.read(corps, "$.annonceId")).longValue();
        String statut = JsonPath.read(corps, "$.statut");
        String vendeurId = JsonPath.read(corps, "$.vendeurId");
        reponseAnnonces = new Reponse(200, corps, 0);

        assertThat(resolveur().resoudre(id)).contains(new AnnonceContact(id, statut, vendeurId));
        assertThat(appelsAnnonces.get(0).chemin()).isEqualTo("/api/interne/annonces/" + id + "/contact");
    }

    @Test
    void annonceSansVendeurConnu() {
        reponseAnnonces = new Reponse(200, contact(7, "PUBLIEE", "null"), 0);

        assertThat(resolveur().resoudre(7)).hasValueSatisfying(annonce -> assertThat(annonce.vendeurConnu()).isFalse());
    }

    @Test
    void annonceInexistante404() {
        reponseAnnonces = new Reponse(404, "", 0);

        assertThat(resolveur().resoudre(7)).isEmpty();
    }

    // --- Echec ferme ---

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 403, 500, 502, 503})
    void toutAutreStatutEstUnEchecFerme(int statut) {
        reponseAnnonces = new Reponse(statut, "{}", 0);

        assertThatThrownBy(() -> resolveur().resoudre(7)).isInstanceOf(AnnoncesIndisponiblesException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "pas du json",
        "{\"annonceId\":8,\"statut\":\"PUBLIEE\",\"vendeurId\":\"vendeur-sub\"}",
        "{\"annonceId\":7,\"statut\":\"VENDUE\",\"vendeurId\":\"vendeur-sub\"}",
        "{\"statut\":\"PUBLIEE\",\"vendeurId\":\"vendeur-sub\"}",
        "{\"annonceId\":7,\"vendeurId\":\"vendeur-sub\"}"})
    void reponseIncoherenteEstUnEchecFerme(String corps) {
        reponseAnnonces = new Reponse(200, corps, 0);

        assertThatThrownBy(() -> resolveur().resoudre(7)).isInstanceOf(AnnoncesIndisponiblesException.class);
    }

    @Test
    void delaiDepasseEstUnEchecFermeRapide() {
        reponseAnnonces = new Reponse(200, contact(7, "PUBLIEE", "\"vendeur-sub\""), 3_000);
        ResolveurAnnonce resolveur = new ResolutionAnnonceConfig().resolveurAnnonce(proprietes(Duration.ofMillis(300)));

        long debut = System.nanoTime();
        assertThatThrownBy(() -> resolveur.resoudre(7)).isInstanceOf(AnnoncesIndisponiblesException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - debut)).isLessThan(Duration.ofSeconds(2));
    }

    @Test
    void jetonDeServiceRefuseAucunAppelAAnnoncesService() {
        reponseJeton = new Reponse(401, "{\"error\":\"unauthorized_client\"}", 0);

        assertThatThrownBy(() -> resolveur().resoudre(7)).isInstanceOf(AnnoncesIndisponiblesException.class);
        assertThat(appelsAnnonces).isEmpty();
    }

    @Test
    void annoncesServiceInjoignableEstUnEchecFerme() {
        ResolveurAnnonce resolveur = resolveur();
        serveur.stop(0);

        assertThatThrownBy(() -> resolveur.resoudre(7)).isInstanceOf(AnnoncesIndisponiblesException.class);
    }

    // --- Configuration ---

    @Test
    void configurationIncompleteDonneUnResolveurEnEchecFerme() {
        ProprietesAnnoncesService incomplete =
                new ProprietesAnnoncesService("http://annonces", null, "collector-messagerie", "", null, null, null);

        ResolveurAnnonce resolveur = new ResolutionAnnonceConfig().resolveurAnnonce(incomplete);

        assertThat(resolveur).isInstanceOf(ResolveurAnnonceIndisponible.class);
        assertThatThrownBy(() -> resolveur.resoudre(7)).isInstanceOf(AnnoncesIndisponiblesException.class);
        assertThat(incomplete.complete()).isFalse();
        assertThat(incomplete.delaiConnexion()).isEqualTo(Duration.ofSeconds(2));
        assertThat(incomplete.delaiReponse()).isEqualTo(Duration.ofSeconds(3));
    }

    @Test
    void leSecretNApparaitJamaisDansLesJournaux() {
        ProprietesAnnoncesService proprietes = proprietes(Duration.ofSeconds(2));

        assertThat(proprietes.complete()).isTrue();
        assertThat(proprietes.toString()).doesNotContain("secret-de-test").contains("clientSecret=****");
        assertThat(new ProprietesAnnoncesService(null, null, null, null, null, null, null).toString())
                .contains("clientSecret=absent");
    }
}
