package com.zeltrio.vishva.crm;

import com.zeltrio.vishva.model.CustomerOrder;
import com.zeltrio.vishva.model.Lead;
import com.zeltrio.vishva.model.LeadStatus;

import java.util.Optional;

/**
 * Decouples Vishva Agrovet's WhatsApp automation from whichever CRM/ERP vendor is plugged in.
 */
public interface CrmConnector {

    String providerName();

    void pushNewLead(Lead lead);

    void pushLeadStatusChange(String phone, LeadStatus status, String updatedByEmployee);

    Optional<CustomerOrder> lookupLiveOrder(String orderNoOrPhone);
}
