package br.com.olivaras.api.catalog.service;

import br.com.olivaras.api.catalog.dto.CatalogItemResponse;
import br.com.olivaras.api.catalog.entity.WandProductEntity;
import br.com.olivaras.api.catalog.repository.WandProductRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CatalogService {
    private static final int MAX_PAGE_SIZE = 100;
    private static final BigDecimal MAX_PRICE = new BigDecimal("9999999999.99");
    private final WandProductRepository products;

    public CatalogService(WandProductRepository products) { this.products = products; }

    @Transactional(readOnly = true)
    public Page<CatalogItemResponse> list(int page, int size) {
        Pageable pageable = pageable(page, size, Sort.by(Sort.Order.asc("name").ignoreCase(), Sort.Order.asc("id")));
        return products.findAllByActiveTrueAndCustomerOwnerIdIsNull(pageable).map(CatalogItemResponse::from);
    }

    @Transactional(readOnly = true)
    public Page<CatalogItemResponse> search(SearchFilters filters, int page, int size) {
        BigDecimal minimum = filters.minPrice() == null ? BigDecimal.ZERO : filters.minPrice();
        BigDecimal maximum = filters.maxPrice() == null ? MAX_PRICE : filters.maxPrice();
        if (minimum.signum() < 0 || minimum.compareTo(maximum) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Informe uma faixa de preço válida");
        }
        var name = new Sort.Order(filters.nameDirection(), "name").ignoreCase();
        var price = new Sort.Order(filters.priceDirection(), "priceGalleons");
        Sort sorting = switch (filters.sortBy()) {
            case "name" -> Sort.by(name, price);
            case "price" -> Sort.by(price, name);
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ordene por nome ou preço");
        };
        Pageable pageable = pageable(page, size, sorting.and(Sort.by("id")));
        return products.search(normalize(filters.term()), normalize(filters.wood()), normalize(filters.core()),
                normalize(filters.flexibility()), normalize(filters.maker()),
                normalize(filters.canonTier()).toUpperCase(Locale.ROOT), filters.onlyAvailable(),
                filters.exactAttributes(), minimum, maximum, pageable)
                .map(CatalogItemResponse::from);
    }

    @Transactional(readOnly = true)
    public FilterOptions filterOptions() {
        var options = products.findFilterOptions().stream()
                .collect(Collectors.groupingBy(WandProductRepository.FilterOption::getFacet,
                        Collectors.mapping(WandProductRepository.FilterOption::getValue, Collectors.toList())));
        return new FilterOptions(options.getOrDefault("wood", List.of()), options.getOrDefault("core", List.of()),
                options.getOrDefault("flexibility", List.of()), options.getOrDefault("maker", List.of()));
    }

    @Transactional(readOnly = true)
    public CatalogItemResponse detail(UUID id) {
        WandProductEntity product = products.findByIdAndActiveTrueAndCustomerOwnerIdIsNull(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Item não encontrado"));
        return CatalogItemResponse.from(product);
    }

    @Transactional(readOnly = true)
    public List<CatalogItemResponse> related(UUID id) {
        return products.findRelated(id).stream().map(CatalogItemResponse::from).toList();
    }

    private Pageable pageable(int page, int size, Sort sort) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Use page >= 0 e size entre 1 e " + MAX_PAGE_SIZE);
        }
        return PageRequest.of(page, size, sort);
    }

    private String normalize(String value) {
        // Sempre envia texto não nulo ao PostgreSQL. Parâmetros nulos usados
        // em expressões `:param is null` podem ser inferidos como bytea pelo driver.
        if (value == null || value.isBlank()) return "";
        return value.trim().toLowerCase(Locale.ROOT);
    }

    public record SearchFilters(String term, String wood, String core, String flexibility, String maker,
                                String canonTier, boolean onlyAvailable, boolean exactAttributes,
                                BigDecimal minPrice, BigDecimal maxPrice, String sortBy,
                                Sort.Direction nameDirection, Sort.Direction priceDirection) {}

    public record FilterOptions(List<String> woods, List<String> cores, List<String> flexibilities, List<String> makers) {}
}
