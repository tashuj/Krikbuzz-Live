package com.krikbuzz.repo;

import com.krikbuzz.domain.ChatMessageEntity;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChatRepository extends JpaRepository<ChatMessageEntity, Long> {
    List<ChatMessageEntity> findByMatchIdOrderByIdDesc(String matchId, Pageable page);
}
