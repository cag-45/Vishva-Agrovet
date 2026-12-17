package com.zeltrio.vishva.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "processed_messages")
public class ProcessedMessage {

    @Id
    @Column(name = "message_id", length = 160)
    private String messageId;

    @Column(name = "processed_at", nullable = false)
    private LocalDateTime processedAt = LocalDateTime.now();

    public ProcessedMessage() {}

    public ProcessedMessage(String messageId) {
        this.messageId = messageId;
    }

    public String getMessageId() { return messageId; }
}
