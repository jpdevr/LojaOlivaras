package br.com.olivaras.api.order.service;

import java.math.BigDecimal;

public record ShippingPolicy(BigDecimal standard, BigDecimal freeFrom) {
    public static final ShippingPolicy STORE = new ShippingPolicy(new BigDecimal("15.00"), new BigDecimal("150.00"));

    public BigDecimal amountFor(BigDecimal subtotal) {
        return subtotal.compareTo(freeFrom) >= 0 ? BigDecimal.ZERO : standard;
    }
}
