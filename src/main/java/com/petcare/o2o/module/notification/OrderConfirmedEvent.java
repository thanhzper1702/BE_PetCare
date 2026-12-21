package com.petcare.o2o.module.notification;

import java.util.UUID;

public record OrderConfirmedEvent(UUID orderId) {}
