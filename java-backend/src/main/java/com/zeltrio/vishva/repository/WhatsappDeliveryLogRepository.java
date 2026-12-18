package com.zeltrio.vishva.repository;

import com.zeltrio.vishva.model.WhatsappDeliveryLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface WhatsappDeliveryLogRepository extends JpaRepository<WhatsappDeliveryLog, Long> {
    Optional<WhatsappDeliveryLog> findByWamid(String wamid);
}
