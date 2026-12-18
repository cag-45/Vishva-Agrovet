package com.zeltrio.vishva.repository;

import com.zeltrio.vishva.model.OrderTrackingEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OrderTrackingEventRepository extends JpaRepository<OrderTrackingEvent, Long> {
    List<OrderTrackingEvent> findByOrderIdOrderByEventTimeDesc(Long orderId);
}
