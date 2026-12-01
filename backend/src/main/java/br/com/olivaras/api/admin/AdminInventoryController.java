package br.com.olivaras.api.admin;

import br.com.olivaras.api.admin.AdminInventoryService.Availability;
import br.com.olivaras.api.admin.AdminInventoryService.InventoryEvent;
import br.com.olivaras.api.admin.AdminInventoryService.InventoryItem;
import br.com.olivaras.api.admin.AdminInventoryService.InventoryPage;
import br.com.olivaras.api.admin.AdminInventoryService.InventorySort;
import br.com.olivaras.api.admin.AdminInventoryService.NewWand;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/lojaolivaras/api/admin/inventory")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Estoque", description = "Produtos, disponibilidade e movimentações")
public class AdminInventoryController {
    private final AdminInventoryService inventory;

    public AdminInventoryController(AdminInventoryService inventory) {
        this.inventory = inventory;
    }

    @GetMapping
    public InventoryPage list(@RequestParam(defaultValue = "") @Size(max = 160) String search,
                              @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page,
                              @RequestParam(defaultValue = "ALL") Availability availability,
                              @RequestParam(defaultValue = "NAME") InventorySort sort) {
        return inventory.list(search, page, availability, sort);
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public InventoryItem create(@Valid @RequestPart("product") NewWand request,
                                @RequestPart("images") List<MultipartFile> images) {
        return inventory.create(request, images);
    }

    @PutMapping(value = "/{id}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public InventoryItem update(@PathVariable UUID id, @Valid @RequestPart("product") NewWand request,
                                @RequestPart(value = "images", required = false) List<MultipartFile> images) {
        return inventory.update(id, request, images);
    }

    @PatchMapping("/{id}/stock")
    public InventoryItem adjust(@PathVariable UUID id, @Valid @RequestBody StockAdjustment request) {
        return inventory.adjust(id, request.change().intValueExact());
    }

    @PatchMapping("/{id}/visibility")
    public InventoryItem visibility(@PathVariable UUID id, @Valid @RequestBody Visibility request) {
        return inventory.changeVisibility(id, request.active());
    }

    @GetMapping("/history")
    public List<InventoryEvent> history() {
        return inventory.recentHistory();
    }

    @GetMapping("/{id}/history")
    public List<InventoryEvent> history(@PathVariable UUID id) {
        return inventory.history(id);
    }

    public record StockAdjustment(
            @NotNull @Min(Integer.MIN_VALUE) @Max(Integer.MAX_VALUE)
            @Digits(integer = 10, fraction = 0) BigDecimal change) {}

    public record Visibility(@NotNull Boolean active) {}
}
