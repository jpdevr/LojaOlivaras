package br.com.olivaras.api.order.dto;

import br.com.olivaras.api.order.entity.StoreOrderEntity;
import java.time.Instant;
import java.util.UUID;

public record PaymentStatusResponse(
        UUID orderId,
        String orderStatus,
        String paymentMethod,
        String paymentStatus,
        String paymentReference,
        Instant orderCreatedAt,
        Instant paidAt,
        Instant estimatedDeliveryAt,
        Instant deliveredAt,
        String paymentInstructions,
        String qrCodeDataUri) {

    public static PaymentStatusResponse from(StoreOrderEntity order, String qrCodeDataUri) {
        return new PaymentStatusResponse(order.getId(), order.getStatus(), order.getPaymentMethod(),
                order.getPaymentStatus(), order.getPaymentReference(), order.getCreatedAt(),
                order.getPaidAt(), order.getEstimatedDeliveryAt(), order.getDeliveredAt(),
                order.getPaymentInstructions(), qrCodeDataUri);
    }
}
