package br.com.olivaras.api.admin;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AdminSalesService {
    static final ZoneId SALES_ZONE = ZoneId.of("America/Sao_Paulo");
    private final JdbcClient jdbc;

    public AdminSalesService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Dashboard dashboard(int days, Period period, Integer year, Integer month) {
        OffsetDateTime now = OffsetDateTime.now(SALES_ZONE);
        LocalDate today = now.toLocalDate();
        LocalDate firstDay = periodStart(today, days, period, year, month);
        LocalDate afterLastDay = switch (period == null ? Period.ROLLING : period) {
            case MONTH -> firstDay.plusMonths(1);
            case YEAR -> firstDay.plusYears(1);
            case ROLLING -> today.plusDays(1);
        };
        OffsetDateTime end = afterLastDay.isAfter(today)
                ? now : afterLastDay.atStartOfDay(SALES_ZONE).toOffsetDateTime();
        OffsetDateTime start = firstDay.atStartOfDay(SALES_ZONE).toOffsetDateTime();
        boolean yearly = period == Period.YEAR;
        Map<LocalDate, SettledSales> settled = jdbc.sql("""
                SELECT DATE_TRUNC(:bucket, o.paid_at AT TIME ZONE 'America/Sao_Paulo')::date AS day,
                       SUM(o.total_galleons) AS revenue, SUM(i.units) AS units, COUNT(*) AS orders
                FROM store_order o
                CROSS JOIN LATERAL (
                    SELECT COALESCE(SUM(quantity), 0) AS units
                    FROM store_order_item WHERE order_id = o.id
                ) i
                WHERE o.payment_status = 'SIMULATED_APPROVED' AND o.paid_at >= :start AND o.paid_at < :end
                GROUP BY day
                """).param("start", start).param("end", end)
                .param("bucket", yearly ? "month" : "day")
                .query((row, index) -> new SettledSales(row.getObject("day", LocalDate.class),
                        row.getBigDecimal("revenue"), row.getLong("units"), row.getLong("orders")))
                .stream().collect(Collectors.toMap(SettledSales::date, Function.identity()));

        long buckets = (yearly ? ChronoUnit.MONTHS : ChronoUnit.DAYS).between(firstDay, afterLastDay);
        List<DailySales> dailySales = LongStream.range(0, buckets)
                .mapToObj(index -> yearly ? firstDay.plusMonths(index) : firstDay.plusDays(index))
                .map(day -> settled.getOrDefault(day, new SettledSales(day, BigDecimal.ZERO, 0, 0)))
                .map(sales -> new DailySales(sales.date(), sales.revenue(), sales.units()))
                .toList();
        long orderCount = jdbc.sql("""
                SELECT COUNT(*) FROM store_order WHERE created_at >= :start AND created_at < :end
                """).param("start", start).param("end", end).query(Long.class).single();
        List<RecentOrder> recentOrders = jdbc.sql("""
                SELECT id, created_at, payment_status, total_galleons
                FROM store_order
                WHERE created_at >= :start AND created_at < :end
                ORDER BY created_at DESC, id DESC
                LIMIT 10
                """).param("start", start).param("end", end)
                .query((row, index) -> new RecentOrder(row.getObject("id", UUID.class),
                        row.getObject("created_at", OffsetDateTime.class).toInstant(),
                        row.getString("payment_status"), row.getBigDecimal("total_galleons")))
                .list();

        BigDecimal revenue = settled.values().stream().map(SettledSales::revenue)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        long units = settled.values().stream().mapToLong(SettledSales::units).sum();
        long paidOrders = settled.values().stream().mapToLong(SettledSales::orders).sum();
        BigDecimal average = paidOrders == 0 ? BigDecimal.ZERO
                : revenue.divide(BigDecimal.valueOf(paidOrders), 2, RoundingMode.HALF_UP);
        return new Dashboard(revenue, orderCount, units, average, dailySales, recentOrders);
    }

    private LocalDate periodStart(LocalDate today, int days, Period period, Integer year, Integer month) {
        if (period == null || period == Period.ROLLING) return today.minusDays(days - 1L);
        int calendarYear = year == null ? today.getYear() : year;
        int calendarMonth = period == Period.YEAR ? 1 : month == null ? today.getMonthValue() : month;
        LocalDate start = LocalDate.of(calendarYear, calendarMonth, 1);
        if (start.isAfter(today)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selecione um período que já começou");
        }
        return start;
    }

    public enum Period { MONTH, YEAR, ROLLING }

    private record SettledSales(LocalDate date, BigDecimal revenue, long units, long orders) {}

    public record DailySales(LocalDate date, BigDecimal revenue, long units) {}

    public record RecentOrder(UUID id, Instant createdAt, String paymentStatus, BigDecimal total) {}

    public record Dashboard(BigDecimal approvedRevenue, long orderCount, long unitsSold, BigDecimal averageTicket,
                            List<DailySales> dailySales, List<RecentOrder> recentOrders) {}
}
