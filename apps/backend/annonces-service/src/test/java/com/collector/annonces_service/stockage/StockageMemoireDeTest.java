package com.collector.annonces_service.stockage;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Remplace le stockage S3 par un stockage en memoire, isole pour chaque contexte de test. */
@TestConfiguration(proxyBeanMethods = false)
public class StockageMemoireDeTest {

    @Bean
    @Primary
    StockagePhotosMemoire stockagePhotosMemoire() {
        return new StockagePhotosMemoire();
    }
}
