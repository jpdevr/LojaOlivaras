package br.com.olivaras.api.admin;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/lojaolivaras/api/admin")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Vendas e pedidos", description = "Métricas, pedidos e etiquetas de envio")
public class AdminController {
    private final AdminSalesService sales;
    private final AdminOrdersService orders;
    private final ShippingLabelPdfService shippingLabels;

    public AdminController(AdminSalesService sales, AdminOrdersService orders, ShippingLabelPdfService shippingLabels) {
        this.sales = sales;
        this.orders = orders;
        this.shippingLabels = shippingLabels;
    }

    @GetMapping("/sales")
    public AdminSalesService.Dashboard sales(@RequestParam(defaultValue = "30") @Min(1) @Max(90) int days,
            @RequestParam(required = false) AdminSalesService.Period period,
            @RequestParam(required = false) @Min(1900) @Max(9999) Integer year,
            @RequestParam(required = false) @Min(1) @Max(12) Integer month) {
        return sales.dashboard(days, period, year, month);
    }

    @GetMapping("/orders")
    public AdminOrdersService.OrderPage listOrders(@RequestParam(defaultValue = "") @Size(max = 160) String q,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) AdminOrdersService.Status status,
            @RequestParam(defaultValue = "RECENT") AdminOrdersService.Sort sort,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page) {
        return orders.list(q.strip(), date, status, sort, page);
    }

    @GetMapping("/orders/{id}")
    public AdminOrdersService.OrderDetails order(@PathVariable UUID id) {
        return orders.details(id);
    }

    @PatchMapping("/orders/{id}/status")
    public AdminOrdersService.OrderDetails updateStatus(@PathVariable UUID id, @Valid @RequestBody StatusChange request) {
        return orders.changeStatus(id, request.status());
    }

    @GetMapping(value = "/orders/{id}/shipping-label", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> shippingLabel(@PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("etiqueta-" + id + ".pdf").build().toString())
                .body(shippingLabels.create(id, orders.shippingAddress(id)));
    }

    public record StatusChange(@NotNull AdminOrdersService.Status status) {}
}
