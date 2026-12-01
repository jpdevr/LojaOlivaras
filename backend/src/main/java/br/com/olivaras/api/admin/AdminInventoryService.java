package br.com.olivaras.api.admin;

import br.com.olivaras.api.catalog.entity.WandProductEntity;
import br.com.olivaras.api.catalog.repository.WandProductRepository;
import br.com.olivaras.api.catalog.service.CatalogImageStorage;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AdminInventoryService {
    private static final String HISTORY_COLUMNS = """
            SELECT id, product_id, product_name, event, stock_before, stock_after, changed_fields, occurred_at
            FROM inventory_event
            """;
    private static final RowMapper<InventoryEvent> TO_EVENT = (row, index) -> new InventoryEvent(
            row.getLong("id"), row.getObject("product_id", UUID.class), row.getString("product_name"),
            row.getString("event"), row.getObject("stock_before", Integer.class),
            row.getObject("stock_after", Integer.class), row.getString("changed_fields"),
            row.getObject("occurred_at", OffsetDateTime.class));

    private final WandProductRepository products;
    private final CatalogImageStorage images;
    private final JdbcTemplate jdbc;

    public AdminInventoryService(WandProductRepository products, CatalogImageStorage images, JdbcTemplate jdbc) {
        this.products = products;
        this.images = images;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public InventoryPage list(String search, int page, Availability availability, InventorySort sort) {
        Specification<WandProductEntity> filters = (product, query, builder) -> builder.isNull(product.get("customerOwnerId"));
        String term = search.strip().toLowerCase(Locale.ROOT);
        if (!term.isEmpty()) {
            filters = filters.and((product, query, builder) ->
                    builder.gt(builder.locate(builder.lower(product.get("name")), term), 0));
        }
        filters = switch (availability) {
            case ALL -> filters;
            case AVAILABLE -> filters.and((product, query, builder) ->
                    builder.and(builder.isTrue(product.get("active")), builder.gt(product.get("stock"), 0)));
            case LOW -> filters.and((product, query, builder) ->
                    builder.and(builder.isTrue(product.get("active")), builder.between(product.<Integer>get("stock"), 1, 4)));
            case OUT -> filters.and((product, query, builder) ->
                    builder.and(builder.isTrue(product.get("active")), builder.equal(product.get("stock"), 0)));
            case HIDDEN -> filters.and((product, query, builder) -> builder.isFalse(product.get("active")));
        };
        var result = products.findAll(filters, PageRequest.of(page, 20, sort.order));
        return new InventoryPage(result.map(InventoryItem::from).getContent(), result.getTotalPages(),
                result.getTotalElements());
    }

    @Transactional
    public InventoryItem create(NewWand request, List<MultipartFile> files) {
        if (files == null || files.size() != 3 || files.stream().anyMatch(MultipartFile::isEmpty)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Envie exatamente três imagens: uma capa e duas imagens extras");
        }
        if (request.stock() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Informe o estoque inicial");
        }
        WandProductEntity product = WandProductEntity.forSale(request.name().strip(), optional(request.wood()),
                optional(request.core()), request.lengthInches(), optional(request.flexibility()),
                optional(request.maker()), request.description().strip(), request.priceGalleons(), request.stock().intValueExact(),
                images.store(files));
        return InventoryItem.from(products.save(product));
    }

    @Transactional
    public InventoryItem update(UUID id, NewWand request, List<MultipartFile> files) {
        WandProductEntity product = editable(id);
        List<String> replacement = files == null || files.isEmpty() ? List.of() : images.store(files);
        product.editSaleDetails(request.name().strip(), optional(request.wood()), optional(request.core()),
                request.lengthInches(), optional(request.flexibility()), optional(request.maker()),
                request.description().strip(), request.priceGalleons(), replacement);
        return InventoryItem.from(product);
    }

    @Transactional
    public InventoryItem adjust(UUID id, int change) {
        if (change == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Informe uma quantidade diferente de zero");
        }
        WandProductEntity product = editable(id);
        if (!product.adjustStock(change)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "O ajuste ultrapassa o limite de unidades do estoque");
        }
        jdbc.queryForObject("select set_config('app.inventory_operation', 'adjustment', true)", String.class);
        return InventoryItem.from(product);
    }

    @Transactional
    public InventoryItem changeVisibility(UUID id, boolean active) {
        WandProductEntity product = editable(id);
        product.setActive(active);
        return InventoryItem.from(product);
    }

    @Transactional(readOnly = true)
    public List<InventoryEvent> recentHistory() {
        return jdbc.query(HISTORY_COLUMNS + " ORDER BY id DESC LIMIT 100", TO_EVENT);
    }

    @Transactional(readOnly = true)
    public List<InventoryEvent> history(UUID productId) {
        return jdbc.query(HISTORY_COLUMNS + " WHERE product_id = ? ORDER BY id DESC LIMIT 100", TO_EVENT, productId);
    }

    private WandProductEntity editable(UUID id) {
        return products.findByIdAndCustomerOwnerIdIsNull(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Varinha não encontrada no estoque"));
    }

    private static String optional(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    public record NewWand(
            @NotBlank @Size(max = 160) String name,
            @NotBlank @Size(max = 4000) String description,
            @NotNull @PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal priceGalleons,
            @PositiveOrZero @Max(Integer.MAX_VALUE) @Digits(integer = 10, fraction = 0) BigDecimal stock,
            @Size(max = 80) String wood,
            @Size(max = 120) String core,
            @Positive @Digits(integer = 3, fraction = 2) BigDecimal lengthInches,
            @Size(max = 100) String flexibility,
            @Size(max = 120) String maker) {}

    public record InventoryItem(UUID id, String name, BigDecimal priceGalleons, int stock, boolean active,
                                String description, String wood, String core, BigDecimal lengthInches,
                                String flexibility, String maker, String imageUrl, List<String> imageUrls) {
        static InventoryItem from(WandProductEntity product) {
            return new InventoryItem(product.getId(), product.getName(), product.getPriceGalleons(),
                    product.getStock(), product.isActive(), product.getDescription(), product.getWood(), product.getCore(),
                    product.getLengthInches(), product.getFlexibility(), product.getMaker(), product.getImageUrl(),
                    product.getImageUrls());
        }
    }

    public record InventoryPage(List<InventoryItem> items, int totalPages, long totalItems) {}

    public record InventoryEvent(long id, UUID productId, String productName, String event,
                                 Integer stockBefore, Integer stockAfter, String changedFields, OffsetDateTime occurredAt) {}

    public enum Availability { ALL, AVAILABLE, LOW, OUT, HIDDEN }

    public enum InventorySort {
        NAME(Sort.by(Sort.Order.asc("name").ignoreCase(), Sort.Order.asc("id"))),
        PRICE(Sort.by("priceGalleons", "name", "id")),
        STOCK(Sort.by("stock", "name", "id"));

        private final Sort order;

        InventorySort(Sort order) {
            this.order = order;
        }
    }
}
