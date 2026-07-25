package com.example.cyfarmsched.model.dto;

import java.util.List;

/**
 * Request to take a resource out of service (machine breakdown or driver leave)
 * and reassign all its affected tasks to alternatives.
 */
public record BatchReorderRequest(
    String resourceType,   // "MACHINE" or "DRIVER"
    String resourceCode,   // machine code (e.g. "NJ-001") — null if driver
    Long driverId,         // driver id — null if machine
    String idempotencyKey, // scopes the CONFIRM action
    String reason
) {
    public boolean isMachine() { return "MACHINE".equals(resourceType); }
    public boolean isDriver() { return "DRIVER".equals(resourceType); }
}
