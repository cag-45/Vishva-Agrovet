package com.zeltrio.vishva.crm;

import com.zeltrio.vishva.model.CustomerOrder;
import com.zeltrio.vishva.model.Lead;
import com.zeltrio.vishva.model.LeadStatus;
import com.zeltrio.vishva.repository.CustomerOrderRepository;
import com.zeltrio.vishva.security.PhoneNormalizer;
import com.zeltrio.vishva.security.PiiMasker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Default CRM connector backed by Vishva's PostgreSQL database.
 * Active automatically when CRM_PROVIDER=local (or omitted).
 */
@Component
@ConditionalOnProperty(name = "vishva.crm.provider", havingValue = "local", matchIfMissing = true)
public class LocalPostgresCrmConnector implements CrmConnector {

    private static final Logger log = LoggerFactory.getLogger(LocalPostgresCrmConnector.class);
    private final CustomerOrderRepository orderRepository;

    public LocalPostgresCrmConnector(CustomerOrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    @Override
    public String providerName() {
        return "local-postgres";
    }

    @Override
    public void pushNewLead(Lead lead) {
        log.debug("Local CRM mode: lead {} stored for desk {}",
                PiiMasker.maskPhone(lead.getPhone()), lead.getAssignedDesk());
    }

    @Override
    public void pushLeadStatusChange(String phone, LeadStatus status, String updatedByEmployee) {
        log.debug("Local CRM mode: lead {} marked {} by {}",
                PiiMasker.maskPhone(phone), status, updatedByEmployee);
    }

    @Override
    public Optional<CustomerOrder> lookupLiveOrder(String orderNoOrPhone) {
        if (orderNoOrPhone == null || orderNoOrPhone.isBlank()) return Optional.empty();
        Optional<CustomerOrder> byNo = orderRepository.findByOrderNoIgnoreCase(orderNoOrPhone.trim());
        if (byNo.isPresent()) return byNo;
        String normalized = PhoneNormalizer.normalize(orderNoOrPhone);
        List<CustomerOrder> byPhone = orderRepository.findTop5ByCustomerPhoneOrderByUpdatedAtDesc(normalized);
        return byPhone.isEmpty() ? Optional.empty() : Optional.of(byPhone.get(0));
    }
}
