package com.zeltrio.vishva.service;

import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Routes captured inquiries to the matching Vishva Agrovet regional sales desk.
 */
@Component
public class RegionalDeskRouter {

    public String route(String districtRaw) {
        String d = districtRaw == null ? "" : districtRaw.toLowerCase(Locale.ROOT);
        if (d.matches(".*(nizamabad|kamareddy|karimnagar|adilabad|jagtial|nirmal|mancherial|dichpally).*")) {
            return "Nizamabad Plant Desk";
        }
        if (d.matches(".*(hyderabad|rangareddy|medak|sangareddy|siddipet|vikarabad|kondapur).*")) {
            return "Hyderabad Kondapur HO";
        }
        if (d.matches(".*(guntur|vijayawada|krishna|prakasam|nellore|ongole|godavari|vizag|kurnool|tirupati).*")) {
            return "Andhra Pradesh Desk";
        }
        if (d.matches(".*(warangal|khammam|nalgonda|suryapet|mahabubnagar).*")) {
            return "Telangana South Desk";
        }
        return "Central Dispatch Desk";
    }
}
