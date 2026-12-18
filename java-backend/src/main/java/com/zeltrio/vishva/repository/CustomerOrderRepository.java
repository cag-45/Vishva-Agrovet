package com.zeltrio.vishva.repository;

import com.zeltrio.vishva.model.CustomerOrder;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CustomerOrderRepository extends JpaRepository<CustomerOrder, Long> {
    Optional<CustomerOrder> findByOrderNoIgnoreCase(String orderNo);
    List<CustomerOrder> findTop5ByCustomerPhoneOrderByUpdatedAtDesc(String customerPhone);
    List<CustomerOrder> findAllByOrderByUpdatedAtDesc();
}
