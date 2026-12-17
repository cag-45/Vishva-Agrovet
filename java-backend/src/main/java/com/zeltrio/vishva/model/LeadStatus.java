package com.zeltrio.vishva.model;

/**
 * Lifecycle statuses matching NocoDB dropdowns and 7-day follow-up suppression rules.
 */
public enum LeadStatus {
    NEW,
    CONTACTED,
    QUOTED,
    CONVERTED,
    CLOSED,
    OPT_OUT;

    public boolean skipsFollowup() {
        return this == CONVERTED || this == CLOSED || this == OPT_OUT;
    }
}
