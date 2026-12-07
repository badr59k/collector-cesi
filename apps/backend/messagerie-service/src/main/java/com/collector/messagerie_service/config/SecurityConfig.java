package com.collector.messagerie_service.config;

import com.collector.messagerie_service.security.KeycloakRealmRoleConverter;
import com.collector.messagerie_service.security.RoleCollector;
import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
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
 * Securite HTTP du service de messagerie (memes principes qu'annonces-service).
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
public class SecurityConfig {

    /** Messagerie ; memes chemins que ConversationController (identifiants numeriques uniquement). */
    static final String CONVERSATIONS = "/api/conversations";
    static final String CONVERSATION_PAR_ID = CONVERSATIONS + "/{id:[0-9]{1,18}}";
    static final String MESSAGES_CONVERSATION = CONVERSATION_PAR_ID + "/messages";

    /** Sondes Kubernetes (startup, liveness, readiness). */
    static final String[] SONDES_SANTE = {
        "/actuator/health",
        "/actuator/health/**"
    };

    /**
     * Le claim "sub" (identifiant Keycloak immuable) doit etre present et non vide : il designe
     * le participant d'une conversation. Spring Boot ajoute ce controle a ceux de signature,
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
        source.registerCorsConfiguration("/api/**", cors);
        return source;
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
            JwtAuthenticationConverter jwtAuthenticationConverter) throws Exception {
        http
            // Utilise le bean corsConfigurationSource ci-dessus.
            .cors(Customizer.withDefaults())
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.GET, SONDES_SANTE).permitAll()
                // Messagerie : JWT obligatoire sur toutes les routes, aucune route publique. Seul un
                // acheteur ouvre une conversation ; acheteurs, vendeurs et administrateurs (qui peuvent
                // etre vendeurs d'une annonce) lisent et ecrivent, apres controle d'appartenance par
                // le service (claim "sub").
                .requestMatchers(HttpMethod.POST, CONVERSATIONS)
                    .hasRole(RoleCollector.BUYER.name())
                .requestMatchers(HttpMethod.GET, CONVERSATIONS, CONVERSATION_PAR_ID, MESSAGES_CONVERSATION)
                    .hasAnyRole(RoleCollector.BUYER.name(), RoleCollector.SELLER.name(), RoleCollector.ADMIN.name())
                .requestMatchers(HttpMethod.POST, MESSAGES_CONVERSATION)
                    .hasAnyRole(RoleCollector.BUYER.name(), RoleCollector.SELLER.name(), RoleCollector.ADMIN.name())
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
