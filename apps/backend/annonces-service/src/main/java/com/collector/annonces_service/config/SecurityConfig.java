package com.collector.annonces_service.config;

import com.collector.annonces_service.security.AccesInterneMessagerie;
import com.collector.annonces_service.security.KeycloakRealmRoleConverter;
import com.collector.annonces_service.security.ProprietesAccesInterne;
import com.collector.annonces_service.security.RoleCollector;
import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.server.resource.authentication.DelegatingJwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.util.StringUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;

/**
 * Securite HTTP du service des annonces.
 *
 * <p>Principe : liste blanche. Seules les routes ci-dessous sont ouvertes,
 * tout le reste est refuse. Un futur endpoint protege devra etre ajoute
 * explicitement (par exemple avec {@code authenticated()} ou {@code hasRole(...)}).
 *
 * <p>Les jetons sont des JWT Keycloak valides par Spring Security
 * (signature via le JWKS, claim "iss", expiration). Voir application.properties.
 *
 * <p>Les roles realm Keycloak deviennent ROLE_BUYER, ROLE_SELLER et ROLE_ADMIN
 * (voir {@link KeycloakRealmRoleConverter}). Une future route se protege par role,
 * par exemple {@code .requestMatchers(HttpMethod.POST, "/api/...").hasRole(RoleCollector.SELLER.name())},
 * placee avant {@code anyRequest().denyAll()}.
 */
@Configuration
@EnableConfigurationProperties(ProprietesAccesInterne.class)
public class SecurityConfig {

    /** Consultation publique des annonces : le catalogue ne demande pas de compte. */
    /** Une annonce precise : identifiant numerique uniquement, meme motif que AnnonceController. */
    static final String ANNONCE_PAR_ID = "/api/annonces/{id:[0-9]{1,18}}";

    /** Photos d'une annonce et contenu d'une photo ; memes chemins que PhotoAnnonceController. */
    static final String PHOTOS_ANNONCE = ANNONCE_PAR_ID + "/photos";
    static final String PHOTO_ANNONCE = PHOTOS_ANNONCE + "/{photoId:[0-9]{1,18}}";
    static final String CONTENU_PHOTO = PHOTO_ANNONCE + "/contenu";

    /** Annonces du vendeur connecte ; meme chemin que AnnonceController#listerMesAnnonces. */
    static final String MES_ANNONCES = "/api/annonces/mes-annonces";

    /** Decisions de moderation sur une annonce precise ; aucune autre action n'est ouverte. */
    static final String[] MODERATION_ANNONCE = {
        "/api/admin/annonces/{id:[0-9]{1,18}}/approuver",
        "/api/admin/annonces/{id:[0-9]{1,18}}/refuser"
    };

    /**
     * Contrat interne reserve a messagerie-service (voir AccesInterneMessagerie). Jamais public,
     * jamais accessible a un jeton d'utilisateur, sans configuration CORS.
     */
    static final String CONTACT_INTERNE = "/api/interne/annonces/{id:[0-9]{1,18}}/contact";

    static final String[] ANNONCES_PUBLIQUES = {
        "/api/annonces",
        "/api/annonces/bonjour",
        ANNONCE_PAR_ID
    };

    /** Sondes Kubernetes (startup, liveness, readiness). */
    static final String[] SONDES_SANTE = {
        "/actuator/health",
        "/actuator/health/**"
    };

    /**
     * Le claim "sub" (identifiant Keycloak immuable) doit etre present et non vide : il designe
     * le proprietaire des annonces creees. Spring Boot ajoute ce controle a ceux de signature,
     * d'issuer, d'audience et d'expiration ; un jeton sans "sub" est refuse (401).
     */
    @Bean
    OAuth2TokenValidator<Jwt> sujetObligatoire() {
        return new JwtClaimValidator<String>(JwtClaimNames.SUB, StringUtils::hasText);
    }

    /**
     * Autorites d'un JWT authentifie : scopes OAuth2 (SCOPE_*, comportement standard
     * de Spring Security) et roles realm Keycloak (ROLE_*).
     */
    @Bean
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter convertisseur = new JwtAuthenticationConverter();
        convertisseur.setJwtGrantedAuthoritiesConverter(new DelegatingJwtGrantedAuthoritiesConverter(
                new JwtGrantedAuthoritiesConverter(),
                new KeycloakRealmRoleConverter()));
        return convertisseur;
    }

    /**
     * CORS de l'API, applique par Spring Security avant l'authentification.
     *
     * <p>Seules les origines listees (propriete {@code collector.cors.allowed-origins}) peuvent
     * appeler {@code /api/**} depuis un navigateur. Aucun cookie n'est accepte (credentials false) :
     * le JWT voyage dans l'en-tete Authorization. Les preflight OPTIONS recoivent seulement la
     * politique CORS ; la vraie requete reste soumise a l'authentification et aux autorisations.
     *
     * <p>Le nom du bean est impose : Spring Security le recherche sous {@code corsConfigurationSource}.
     */
    /** Autorisation de la route interne ; refuse tout si collector.interne.messagerie.* est incomplet. */
    @Bean
    AccesInterneMessagerie accesInterneMessagerie(ProprietesAccesInterne proprietes) {
        return new AccesInterneMessagerie(proprietes);
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(
            @Value("${collector.cors.allowed-origins}") String[] originesAutorisees) {
        List<String> origines = Arrays.stream(originesAutorisees)
                .map(String::trim)
                .filter(origine -> !origine.isEmpty())
                .toList();
        if (origines.isEmpty() || origines.stream().anyMatch(origine -> origine.contains("*"))) {
            throw new IllegalStateException(
                    "collector.cors.allowed-origins doit lister des origines explicites, sans joker");
        }

        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(origines);
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
        cors.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE));
        cors.setAllowCredentials(false);
        cors.setMaxAge(Duration.ofHours(1));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        // Routes internes : configuration vide, enregistree en premier (premiere correspondance
        // retenue). Aucune origine n'est autorisee : un navigateur ne peut jamais les appeler.
        source.registerCorsConfiguration("/api/interne/**", new CorsConfiguration());
        source.registerCorsConfiguration("/api/**", cors);
        return source;
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
            JwtAuthenticationConverter jwtAuthenticationConverter,
            AccesInterneMessagerie accesInterneMessagerie) throws Exception {
        http
            // Utilise le bean corsConfigurationSource ci-dessus.
            .cors(Customizer.withDefaults())
            .authorizeHttpRequests(auth -> auth
                // Route interne : jeton machine a machine de messagerie-service uniquement
                // (client technique ET role client dedie). 401 sans jeton valide, 403 sinon.
                .requestMatchers(HttpMethod.GET, CONTACT_INTERNE).access(accesInterneMessagerie)
                .requestMatchers(HttpMethod.GET, ANNONCES_PUBLIQUES).permitAll()
                .requestMatchers(HttpMethod.GET, SONDES_SANTE).permitAll()
                // Creation d'annonce : vendeurs et administrateurs uniquement (401 sinon 403).
                .requestMatchers(HttpMethod.POST, "/api/annonces")
                    .hasAnyRole(RoleCollector.SELLER.name(), RoleCollector.ADMIN.name())
                // Annonces du vendeur connecte (tous statuts) : memes roles que la creation.
                .requestMatchers(HttpMethod.GET, MES_ANNONCES)
                    .hasAnyRole(RoleCollector.SELLER.name(), RoleCollector.ADMIN.name())
                // Modification et suppression : memes roles ; la propriete de l'annonce est
                // ensuite verifiee par le service (claim "sub"). PATCH reste ferme.
                .requestMatchers(HttpMethod.PUT, ANNONCE_PAR_ID)
                    .hasAnyRole(RoleCollector.SELLER.name(), RoleCollector.ADMIN.name())
                .requestMatchers(HttpMethod.DELETE, ANNONCE_PAR_ID)
                    .hasAnyRole(RoleCollector.SELLER.name(), RoleCollector.ADMIN.name())
                // Photos : lecture ouverte, avec ou sans jeton ; le service n'autorise que les photos
                // d'une annonce publiee, ou celles visibles par le proprietaire / le moderateur.
                .requestMatchers(HttpMethod.GET, PHOTOS_ANNONCE, CONTENU_PHOTO).permitAll()
                // Ajout et suppression : vendeurs et administrateurs, puis propriete verifiee (claim "sub").
                .requestMatchers(HttpMethod.POST, PHOTOS_ANNONCE)
                    .hasAnyRole(RoleCollector.SELLER.name(), RoleCollector.ADMIN.name())
                .requestMatchers(HttpMethod.DELETE, PHOTO_ANNONCE)
                    .hasAnyRole(RoleCollector.SELLER.name(), RoleCollector.ADMIN.name())
                // Moderation : administrateurs uniquement (401 sans jeton, 403 sans role ADMIN).
                // Un administrateur ne peut pas moderer sa propre annonce (verifie par le service).
                .requestMatchers(HttpMethod.GET, "/api/admin/annonces/en-attente")
                    .hasRole(RoleCollector.ADMIN.name())
                .requestMatchers(HttpMethod.POST, MODERATION_ANNONCE)
                    .hasRole(RoleCollector.ADMIN.name())
                // Laisse Spring rendre la page d'erreur d'une requete deja autorisee.
                .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                // Refus par defaut de tout ce qui n'est pas explicitement autorise.
                .anyRequest().denyAll())
            .oauth2ResourceServer(oauth2 -> oauth2
                .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)))
            // API stateless : aucune session HTTP, chaque requete porte son jeton.
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            // CSRF desactive : alerte CodeQL java/spring-disabled-csrf-protection traitee comme
            // faux positif. Une attaque CSRF exige un identifiant que le navigateur envoie seul
            // (cookie de session, authentification Basic). Cette API n'en accepte aucun :
            //  - seul le JWT de l'en-tete Authorization authentifie une requete ;
            //  - STATELESS : le contexte de securite n'est jamais lu depuis une session ;
            //  - ni formLogin, ni httpBasic, ni rememberMe ne sont configures.
            // Ces invariants sont verifies par SecurityConfigTest. Si une authentification
            // par cookie est ajoutee un jour (session, BFF), CSRF DOIT etre reactive.
            .csrf(AbstractHttpConfigurer::disable)
            // Pas de session, donc pas de deconnexion cote serveur : elle se fait dans Keycloak.
            .logout(AbstractHttpConfigurer::disable);

        return http.build();
    }
}
