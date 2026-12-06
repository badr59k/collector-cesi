package com.collector.annonces_service.config;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Securite HTTP du service des annonces.
 *
 * <p>Principe : liste blanche. Seules les routes ci-dessous sont ouvertes,
 * tout le reste est refuse. Un futur endpoint protege devra etre ajoute
 * explicitement (par exemple avec {@code authenticated()} ou {@code hasRole(...)}).
 *
 * <p>Les jetons sont des JWT Keycloak valides par Spring Security
 * (signature via le JWKS, claim "iss", expiration). Voir application.properties.
 */
@Configuration
public class SecurityConfig {

    /** Consultation publique des annonces : le catalogue ne demande pas de compte. */
    static final String[] ANNONCES_PUBLIQUES = {
        "/api/annonces",
        "/api/annonces/bonjour",
        "/api/annonces/1"
    };

    /** Sondes Kubernetes (startup, liveness, readiness). */
    static final String[] SONDES_SANTE = {
        "/actuator/health",
        "/actuator/health/**"
    };

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.GET, ANNONCES_PUBLIQUES).permitAll()
                .requestMatchers(HttpMethod.GET, SONDES_SANTE).permitAll()
                // Laisse Spring rendre la page d'erreur d'une requete deja autorisee.
                .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                // Refus par defaut de tout ce qui n'est pas explicitement autorise.
                .anyRequest().denyAll())
            .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))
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
