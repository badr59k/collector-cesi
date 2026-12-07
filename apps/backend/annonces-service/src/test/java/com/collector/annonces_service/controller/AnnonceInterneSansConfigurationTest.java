package com.collector.annonces_service.controller;

import com.collector.annonces_service.config.SecurityConfig;
import com.collector.annonces_service.service.AnnonceService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sans collector.interne.messagerie.client-id (valeur par defaut vide), la route interne refuse
 * tout, y compris un jeton technique complet : echec ferme.
 */
@WebMvcTest(AnnonceInterneController.class)
@Import(SecurityConfig.class)
class AnnonceInterneSansConfigurationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AnnonceService annonceService;

    @Test
    void jetonTechniqueRefuseTantQueLeClientNEstPasConfigure() throws Exception {
        mockMvc.perform(get("/api/interne/annonces/4/contact").with(AnnonceInterneControllerTest.jetonTechnique()))
                .andExpect(status().isForbidden());

        verifyNoInteractions(annonceService);
    }
}
