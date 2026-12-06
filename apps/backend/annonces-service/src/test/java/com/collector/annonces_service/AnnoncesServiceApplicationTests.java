package com.collector.annonces_service;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest
// Base PostgreSQL de test isolee : migrations Flyway et validation Hibernate du schema.
@Import(PostgresDeTest.class)
class AnnoncesServiceApplicationTests {

	@Test
	void contextLoads() {
	}

}
