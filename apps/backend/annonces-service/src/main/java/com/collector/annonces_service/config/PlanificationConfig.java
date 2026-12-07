package com.collector.annonces_service.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Active les taches planifiees (purge des objets de photos a supprimer). */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class PlanificationConfig {
}
