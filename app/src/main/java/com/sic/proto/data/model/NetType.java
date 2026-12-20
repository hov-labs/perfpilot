package com.sic.proto.data.model;

/**
 * Electrical net classification used by DRC, current sizing, and EMC placement rules.
 */
public enum NetType {
    POWER,
    GND,
    SIGNAL,
    HIGH_CURRENT,
    SENSITIVE
}
