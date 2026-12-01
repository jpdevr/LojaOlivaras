package br.com.olivaras.api.admin;

import br.com.olivaras.api.order.dto.OrderAddressResponse;
import br.com.olivaras.api.order.dto.OrderItemResponse;
import br.com.olivaras.api.order.repository.OrderItemRepository;
import br.com.olivaras.api.order.repository.StoreOrderRepository;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AdminOrdersService {
    private static final int PAGE_SIZE = 12;
    private static final String SELECT_SUMMARY = """
            SELECT o.id, o.created_at, o.recipient, u.profile_name, o.status, o.payment_method,
                   o.payment_status, o.total_galleons
            """;
    private static final String ORDER_FROM = """
            FROM store_order o
            JOIN app_user u ON u.id = o.customer_id
            """;
    private final JdbcClient jdbc;
    private final StoreOrderRepository orders;
    private final OrderItemRepository orderItems;

    public AdminOrdersService(JdbcClient jdbc, StoreOrderRepository orders, OrderItemRepository orderItems) {
        this.jdbc = jdbc;
        this.orders = orders;
        this.orderItems = orderItems;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public OrderPage list(String q, LocalDate date, Status status, Sort sort, int page) {
        StringBuilder filtered = new StringBuilder(ORDER_FROM).append(" WHERE true");
        Map<String, Object> params = new HashMap<>();
        if (!q.isBlank()) {
            filtered.append("""
                     AND (position(lower(:q) in o.id::text) > 0
                       OR position(lower(:q) in lower(o.recipient)) > 0
                       OR position(lower(:q) in lower(u.profile_name)) > 0)
                    """);
            params.put("q", q);
        }
        if (date != null) {
            filtered.append(" AND o.created_at >= :start AND o.created_at < :end");
            params.put("start", date.atStartOfDay(AdminSalesService.SALES_ZONE).toOffsetDateTime());
            params.put("end", date.plusDays(1).atStartOfDay(AdminSalesService.SALES_ZONE).toOffsetDateTime());
        }
        if (status != null) {
            filtered.append(" AND o.status = :status");
            params.put("status", status.name());
        }

        long total = jdbc.sql("SELECT COUNT(*) " + filtered).params(params).query(Long.class).single();
        List<OrderSummary> result = jdbc.sql(SELECT_SUMMARY + filtered + " ORDER BY " + sort.sql
                        + " LIMIT :limit OFFSET :offset")
                .params(params).param("limit", PAGE_SIZE).param("offset", (long) page * PAGE_SIZE)
                .query(AdminOrdersService::summary).list();
        return new OrderPage(result, total, Math.ceilDiv(total, PAGE_SIZE));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public OrderDetails details(UUID id) {
        return readDetails(id);
    }

    @Transactional
    public OrderDetails changeStatus(UUID id, Status requested) {
        OrderSummary current = jdbc.sql(SELECT_SUMMARY + ORDER_FROM + " WHERE o.id = :id FOR UPDATE OF o")
                .param("id", id).query(AdminOrdersService::summary).optional().orElseThrow(this::notFound);
        if (requested == current.status()) return readDetails(id);
        if (!allowedStatuses(current).contains(requested)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "O pedido mudou ou não pode avançar para esse status. Reabra o pedido para atualizar.");
        }
        jdbc.sql("SELECT set_config('olivaras.order_change_origin', 'ADMIN', true)").query(String.class).single();
        jdbc.sql("""
                UPDATE store_order
                SET status = :status, delivered_at = CASE WHEN :status = 'DELIVERED' THEN now() ELSE delivered_at END
                WHERE id = :id
                """).param("status", requested.name()).param("id", id).update();
        return readDetails(id);
    }

    @Transactional(readOnly = true)
    public OrderAddressResponse shippingAddress(UUID id) {
        OrderAddressResponse address = address(id);
        if (!shippingAvailable(address)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "O endereço de envio não está disponível");
        }
        return address;
    }

    private OrderDetails readDetails(UUID id) {
        OrderSummary order = jdbc.sql(SELECT_SUMMARY + ORDER_FROM + " WHERE o.id = :id")
                .param("id", id).query(AdminOrdersService::summary).optional().orElseThrow(this::notFound);
        OrderAddressResponse address = address(id);
        List<OrderItemResponse> items = orderItems.findAllByOrder_IdOrderByProductNameAsc(id).stream()
                .map(OrderItemResponse::from).toList();
        List<StatusChange> history = jdbc.sql("""
                SELECT id, previous_status, status, previous_payment_status, payment_status, origin, occurred_at
                FROM store_order_status_history WHERE order_id = :id ORDER BY id DESC
                """).param("id", id)
                .query((row, index) -> new StatusChange(row.getLong("id"), row.getString("previous_status"),
                        row.getString("status"), row.getString("previous_payment_status"),
                        row.getString("payment_status"), row.getString("origin"),
                        row.getObject("occurred_at", OffsetDateTime.class).toInstant())).list();
        return new OrderDetails(order, address, items, history, allowedStatuses(order), shippingAvailable(address));
    }

    private OrderAddressResponse address(UUID id) {
        return orders.findById(id).map(OrderAddressResponse::from).orElseThrow(this::notFound);
    }

    private boolean shippingAvailable(OrderAddressResponse address) {
        return !"00000000".equals(address.zipCode());
    }

    private List<Status> allowedStatuses(OrderSummary order) {
        if (!"SIMULATED_APPROVED".equals(order.paymentStatus())) return List.of();
        return switch (order.status()) {
            case CONFIRMED, AWAITING_PAYMENT, PAID -> List.of(Status.PROCESSING);
            case PROCESSING -> List.of(Status.SHIPPED, Status.DELIVERED);
            case SHIPPED -> List.of(Status.DELIVERED);
            case DELIVERED -> List.of();
        };
    }

    private ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Pedido não encontrado");
    }

    private static OrderSummary summary(ResultSet row, int index) throws SQLException {
        return new OrderSummary(row.getObject("id", UUID.class),
                row.getObject("created_at", OffsetDateTime.class).toInstant(), row.getString("recipient"),
                row.getString("profile_name"), Status.valueOf(row.getString("status")),
                row.getString("payment_method"), row.getString("payment_status"), row.getBigDecimal("total_galleons"));
    }

    public enum Status { CONFIRMED, AWAITING_PAYMENT, PAID, PROCESSING, SHIPPED, DELIVERED }

    public enum Sort {
        RECENT("o.created_at DESC, o.id DESC"),
        OLDEST("o.created_at ASC, o.id ASC"),
        TOTAL_HIGH("o.total_galleons DESC, o.created_at DESC, o.id DESC"),
        TOTAL_LOW("o.total_galleons ASC, o.created_at DESC, o.id DESC");

        private final String sql;

        Sort(String sql) { this.sql = sql; }
    }

    public record OrderSummary(UUID id, Instant createdAt, String recipient, String customerName, Status status,
                               String paymentMethod, String paymentStatus, BigDecimal total) {}

    public record OrderPage(List<OrderSummary> items, long totalItems, long totalPages) {}

    public record OrderDetails(OrderSummary order, OrderAddressResponse address, List<OrderItemResponse> items,
                               List<StatusChange> history, List<Status> allowedStatuses, boolean shippingAvailable) {}

    public record StatusChange(long id, String previousStatus, String status, String previousPaymentStatus,
                               String paymentStatus, String origin, Instant occurredAt) {}
}
