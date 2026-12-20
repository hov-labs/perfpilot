package com.sic.proto.data.model;

/**
 * Electrical role of a component pin for polarity and schematic rule checks.
 */
public enum PinRole {
    PASSIVE,
    POWER_POS,
    POWER_NEG,
    SIGNAL,
    ANODE,
    CATHODE
}
