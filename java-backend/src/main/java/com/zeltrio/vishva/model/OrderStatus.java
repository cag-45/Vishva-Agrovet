package com.zeltrio.vishva.model;

/**
 * Standard order lifecycle statuses mapped from CRM/ERP dispatch events.
 */
public enum OrderStatus {
    CONFIRMED,
    PACKED,
    DISPATCHED,
    IN_TRANSIT,
    DELIVERED,
    DELAYED,
    CANCELLED
}
