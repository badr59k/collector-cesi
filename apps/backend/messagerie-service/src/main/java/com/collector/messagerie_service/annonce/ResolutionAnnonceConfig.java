package com.collector.messagerie_service.annonce;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.InMemoryOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.endpoint.RestClientClientCredentialsTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.client.OAuth2ClientHttpRequestInterceptor;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;

/**
 * Resolution des annonces : adaptateur HTTP authentifie vers annonces-service, ou echec ferme.
 *
 * <p>Authentification machine a machine : jeton Keycloak obtenu en client credentials par le client
 * confidentiel de la messagerie. annonces-service exige l'identite de ce client (azp, client_id) et
 * le role client dedie (resource_access), affecte au compte de service dans Keycloak. Le jeton est mis en cache et renouvele a
 * expiration ; il est le meme pour toutes les requetes (principal technique unique), et n'a aucun
 * lien avec le jeton de l'utilisateur, qui n'est jamais transmis.
 *
 * <p>Configuration incomplete : {@link ResolveurAnnonceIndisponible}, qui refuse toute resolution.
 * Il n'existe aucune implementation permissive.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ProprietesAnnoncesService.class)
public class ResolutionAnnonceConfig {

    static final String ENREGISTREMENT = "annonces-service";

    /** Principal technique unique : un seul jeton de service, partage par toutes les requetes. */
    private static final Authentication PRINCIPAL_SERVICE = new AnonymousAuthenticationToken(
            "messagerie-service", "messagerie-service", AuthorityUtils.createAuthorityList("ROLE_SERVICE"));

    private static final Logger LOG = LoggerFactory.getLogger(ResolutionAnnonceConfig.class);

    @Bean
    ResolveurAnnonce resolveurAnnonce(ProprietesAnnoncesService proprietes) {
        if (!proprietes.complete()) {
            LOG.warn("Acces a annonces-service non configure : ouverture de conversation et envoi de message "
                    + "refuses (503) jusqu'a configuration de collector.annonces-service.*");
            return new ResolveurAnnonceIndisponible();
        }
        return new ResolveurAnnonceHttp(restClient(proprietes, gestionnaireJetons(proprietes)));
    }

    /** Client HTTP vers annonces-service : delais bornes, jeton de service ajoute a chaque requete. */
    static RestClient restClient(ProprietesAnnoncesService proprietes, OAuth2AuthorizedClientManager gestionnaire) {
        OAuth2ClientHttpRequestInterceptor intercepteur = new OAuth2ClientHttpRequestInterceptor(gestionnaire);
        intercepteur.setClientRegistrationIdResolver(requete -> ENREGISTREMENT);
        intercepteur.setPrincipalResolver(requete -> PRINCIPAL_SERVICE);
        return RestClient.builder()
                .baseUrl(proprietes.url())
                .requestFactory(fabrique(proprietes))
                .requestInterceptor(intercepteur)
                .build();
    }

    /** Jetons client credentials, obtenus aupres de Keycloak avec les memes delais bornes. */
    static OAuth2AuthorizedClientManager gestionnaireJetons(ProprietesAnnoncesService proprietes) {
        ClientRegistration.Builder construction = ClientRegistration.withRegistrationId(ENREGISTREMENT)
                .clientId(proprietes.clientId())
                .clientSecret(proprietes.clientSecret())
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .tokenUri(proprietes.tokenUri());
        // La permission est un role client affecte au compte de service : aucun scope n'est requis.
        // Un scope n'est demande que s'il est configure (et doit alors exister dans Keycloak).
        if (StringUtils.hasText(proprietes.scope())) {
            construction.scope(proprietes.scope());
        }
        ClientRegistration enregistrement = construction.build();
        ClientRegistrationRepository enregistrements = new InMemoryClientRegistrationRepository(enregistrement);

        RestClientClientCredentialsTokenResponseClient clientJeton = new RestClientClientCredentialsTokenResponseClient();
        clientJeton.setRestClient(RestClient.builder()
                .requestFactory(fabrique(proprietes))
                .configureMessageConverters(convertisseurs -> {
                    convertisseurs.addCustomConverter(new FormHttpMessageConverter());
                    convertisseurs.addCustomConverter(new OAuth2AccessTokenResponseHttpMessageConverter());
                })
                .defaultStatusHandler(new OAuth2ErrorResponseErrorHandler())
                .build());

        AuthorizedClientServiceOAuth2AuthorizedClientManager gestionnaire =
                new AuthorizedClientServiceOAuth2AuthorizedClientManager(enregistrements,
                        new InMemoryOAuth2AuthorizedClientService(enregistrements));
        gestionnaire.setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder()
                .clientCredentials(credentials -> credentials.accessTokenResponseClient(clientJeton))
                .build());
        return gestionnaire;
    }

    private static ClientHttpRequestFactory fabrique(ProprietesAnnoncesService proprietes) {
        // HTTP/1.1 : pas de tentative de mise a niveau h2c sur une adresse interne en clair.
        JdkClientHttpRequestFactory fabrique = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(proprietes.delaiConnexion())
                .build());
        fabrique.setReadTimeout(proprietes.delaiReponse());
        return fabrique;
    }
}
