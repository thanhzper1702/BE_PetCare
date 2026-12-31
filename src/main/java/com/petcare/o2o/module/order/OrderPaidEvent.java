package com.petcare.o2o.module.order;

/** Published once after a verified gateway payment or explicit counter collection. */
public record OrderPaidEvent(Order order) {}
