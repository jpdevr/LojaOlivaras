package br.com.olivaras.api.order.service;

import br.com.olivaras.api.order.repository.StoreOrderRepository;
import java.time.Duration;
import java.time.Instant;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderLifecycleService {
    public static final Duration FINISH_AFTER = Duration.ofMinutes(5);
    private final StoreOrderRepository orders;

    public OrderLifecycleService(StoreOrderRepository orders) { this.orders = orders; }

    @Scheduled(fixedDelayString = "${app.orders.lifecycle-interval-ms:1000}")
    @Transactional
    public void advanceDueOrders() {
        orders.advanceLifecycle(Instant.now());
    }
}
