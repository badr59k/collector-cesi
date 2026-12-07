package com.collector.messagerie_service;

import com.collector.messagerie_service.annonce.ResolveurAnnonce;
import com.collector.messagerie_service.annonce.ResolveurAnnonceIndisponible;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Demarrage complet du service sur PostgreSQL 17 (Testcontainers) : migrations Flyway, schema
 * valide par Hibernate, securite. Sans configuration d'annonces-service, la resolution des annonces
 * echoue en mode ferme : aucune implementation permissive n'est jamais chargee.
 */
@SpringBootTest
@Import(PostgresDeTest.class)
class MessagerieServiceApplicationTests {

    @Autowired
    private ResolveurAnnonce resolveurAnnonce;

    @Test
    void demarreAvecUnResolveurDAnnoncesEnEchecFermeSansConfiguration() {
        assertThat(resolveurAnnonce).isInstanceOf(ResolveurAnnonceIndisponible.class);
    }
}
