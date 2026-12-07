package com.collector.messagerie_service.repository;

import com.collector.messagerie_service.PostgresDeTest;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Migration V1 appliquee dans un schema dedie du PostgreSQL de test : contraintes de la
 * messagerie, et absence de toute dependance aux tables des annonces (autre service, autre base).
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresDeTest.class)
class MigrationsFlywayTest {

    private static final String SCHEMA = "messagerie_v1";

    @Autowired
    private PostgreSQLContainer postgres;

    @Test
    void v1ContraintesDeLaMessagerieSansReferenceAuxAnnonces() throws SQLException {
        int executees = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .schemas(SCHEMA).load().migrate().migrationsExecuted;
        assertThat(executees).isEqualTo(1);

        // Aucune table ni cle etrangere vers les annonces : annonce_id est une reference logique.
        assertThat(lire("SELECT count(*) FROM information_schema.tables WHERE table_schema = '" + SCHEMA
                + "' AND table_name = 'annonce'")).isEqualTo("0");
        assertThat(lire("SELECT string_agg(ccu.table_name, ',') FROM information_schema.table_constraints tc "
                + "JOIN information_schema.constraint_column_usage ccu ON ccu.constraint_name = tc.constraint_name "
                + "AND ccu.constraint_schema = tc.constraint_schema "
                + "WHERE tc.constraint_type = 'FOREIGN KEY' AND tc.table_schema = '" + SCHEMA + "'"))
                .isEqualTo("conversation");

        String conversation = "INSERT INTO " + SCHEMA + ".conversation "
                + "(id, annonce_id, acheteur_id, vendeur_id, created_at, updated_at) VALUES ";
        executer(conversation + "(10, 1, 'acheteur', 'vendeur', now(), now()), "
                + "(11, 1, 'autre-acheteur', 'vendeur', now(), now()), "
                + "(20, 2, 'acheteur', 'vendeur', now(), now())");

        // Une seule conversation par acheteur et par annonce ; jamais avec soi-meme ; identifiants valides.
        assertThatThrownBy(() -> executer(conversation + "(12, 1, 'acheteur', 'vendeur', now(), now())"))
                .isInstanceOf(SQLException.class);
        assertThatThrownBy(() -> executer(conversation + "(13, 1, 'vendeur', 'vendeur', now(), now())"))
                .isInstanceOf(SQLException.class);
        assertThatThrownBy(() -> executer(conversation + "(14, 1, '', 'vendeur', now(), now())"))
                .isInstanceOf(SQLException.class);
        assertThatThrownBy(() -> executer(conversation + "(15, 0, 'acheteur', 'vendeur', now(), now())"))
                .isInstanceOf(SQLException.class);

        String message = "INSERT INTO " + SCHEMA + ".message (conversation_id, expediteur_id, contenu, created_at) VALUES ";
        executer(message + "(10, 'acheteur', 'Bonjour', now()), (20, 'acheteur', 'Toujours disponible ?', now())");
        // Message non vide, 2000 caracteres au plus, dans une conversation existante.
        assertThatThrownBy(() -> executer(message + "(10, 'acheteur', ' ' || chr(10) || chr(9), now())"))
                .isInstanceOf(SQLException.class);
        assertThatThrownBy(() -> executer(message + "(10, 'acheteur', repeat('x', 2001), now())"))
                .isInstanceOf(SQLException.class);
        assertThatThrownBy(() -> executer(message + "(99, 'acheteur', 'Perdu', now())"))
                .isInstanceOf(SQLException.class);
        executer(message + "(10, 'acheteur', repeat('x', 2000), now())");

        // Les messages disparaissent avec leur conversation (cle etrangere locale au service).
        executer("DELETE FROM " + SCHEMA + ".conversation WHERE id = 10");
        assertThat(lire("SELECT string_agg(contenu, ',') FROM " + SCHEMA + ".message")).isEqualTo("Toujours disponible ?");
    }

    private void executer(String sql) throws SQLException {
        try (Connection connexion = connexion(); Statement requete = connexion.createStatement()) {
            requete.execute(sql);
        }
    }

    private String lire(String sql) throws SQLException {
        try (Connection connexion = connexion();
             Statement requete = connexion.createStatement();
             ResultSet resultat = requete.executeQuery(sql)) {
            assertThat(resultat.next()).isTrue();
            String valeur = resultat.getString(1);
            assertThat(resultat.next()).isFalse();
            return valeur;
        }
    }

    private Connection connexion() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }
}
