package com.vsos.backend.service.accountrequest;

/** The durable delivery queue is dispatched only after the approval transaction commits. */
public record AccountProvisionedEvent(long requestId) {}
