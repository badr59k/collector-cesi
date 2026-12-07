package com.collector.messagerie_service;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * PostgreSQL 17 isole pour les tests qui ont besoin d'une vraie base.
 *
 * <p>Un conteneur Docker jetable est demarre puis detruit avec le contexte Spring.
 * {@code @ServiceConnection} remplace la configuration spring.datasource.* (et la variable
 * SPRING_DATASOURCE_URL de la CI) : la base du developpeur n'est donc jamais utilisee.
 * Le schema y est cree par les migrations Flyway, comme en production.
 */
@TestConfiguration(proxyBeanMethods = false)
public class PostgresDeTest {

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer("postgres:17-alpine");
    }
}
