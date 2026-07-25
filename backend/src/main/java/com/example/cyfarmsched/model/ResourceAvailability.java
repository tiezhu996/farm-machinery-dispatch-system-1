package com.example.cyfarmsched.model;

import java.util.List;

public record ResourceAvailability(
        List<Machine> availableMachines,
        List<Driver> availableDrivers) {
}
