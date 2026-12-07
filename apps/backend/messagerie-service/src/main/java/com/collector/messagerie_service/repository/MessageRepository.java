package com.collector.messagerie_service.repository;

import com.collector.messagerie_service.model.Message;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/** Acces aux messages. Le droit de lecture est verifie sur la conversation avant tout appel. */
public interface MessageRepository extends JpaRepository<Message, Long> {

    /** Messages d'une conversation ; tri et page fournis par le Pageable (borne par le service). */
    Page<Message> findByConversationId(Long conversationId, Pageable pageable);
}
