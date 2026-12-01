package br.com.olivaras.api.cart.service;

import br.com.olivaras.api.auth.entity.UserEntity;
import br.com.olivaras.api.auth.repository.UserRepository;
import br.com.olivaras.api.cart.dto.AddCartItemRequest;
import br.com.olivaras.api.cart.dto.CartLineResponse;
import br.com.olivaras.api.cart.dto.CartResponse;
import br.com.olivaras.api.cart.dto.GuestCartTransferRequest;
import br.com.olivaras.api.cart.dto.RemoveCartItemRequest;
import br.com.olivaras.api.cart.dto.UpdateCartQuantityRequest;
import br.com.olivaras.api.cart.entity.CartItemEntity;
import br.com.olivaras.api.cart.entity.ShoppingCartEntity;
import br.com.olivaras.api.cart.repository.CartItemRepository;
import br.com.olivaras.api.cart.repository.ShoppingCartRepository;
import br.com.olivaras.api.catalog.dto.CatalogItemResponse;
import br.com.olivaras.api.catalog.entity.WandProductEntity;
import br.com.olivaras.api.catalog.repository.WandProductRepository;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CartService {
    private static final int MAX_QUANTITY_PER_PRODUCT = 99;
    private final UserRepository users;
    private final ShoppingCartRepository carts;
    private final CartItemRepository items;
    private final WandProductRepository products;
    private final JdbcTemplate jdbc;

    public CartService(UserRepository users, ShoppingCartRepository carts,
                       CartItemRepository items, WandProductRepository products, JdbcTemplate jdbc) {
        this.users = users;
        this.carts = carts;
        this.items = items;
        this.products = products;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public CartResponse get(UUID userId) {
        List<CartItemEntity> lines = carts.findByUser_Id(userId)
                .map(cart -> items.findAllByCart_IdOrderByProduct_NameAsc(cart.getId()))
                .orElseGet(List::of);
        return response(lines);
    }

    @Transactional(readOnly = true)
    public CatalogItemResponse itemDetail(UUID userId, UUID itemId) {
        ShoppingCartEntity cart = carts.findByUser_Id(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Carrinho vazio"));
        return CatalogItemResponse.from(ownedLine(cart.getId(), itemId).getProduct());
    }

    @Transactional
    public CartResponse add(UUID userId, AddCartItemRequest request) {
        ShoppingCartEntity cart = lockedOrCreateCart(userId);
        WandProductEntity product = activeProduct(request.itemId(), userId);
        CartItemEntity line = items.findByCart_IdAndProduct_Id(cart.getId(), product.getId()).orElse(null);
        int newQuantity = request.quantity() + (line == null ? 0 : line.getQuantity());
        if (newQuantity > MAX_QUANTITY_PER_PRODUCT) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "O limite é de 99 unidades por produto no carrinho");
        }
        ensureStock(product, newQuantity);
        if (line == null) line = new CartItemEntity(cart, product, newQuantity);
        else line.setQuantity(newQuantity);
        items.saveAndFlush(line);
        return get(userId);
    }

    @Transactional
    public GuestCartTransfer transferGuestCart(UUID userId, GuestCartTransferRequest request) {
        ShoppingCartEntity cart = lockedOrCreateCart(userId);
        List<Integer> previous = jdbc.queryForList(
                "SELECT skipped_units FROM guest_cart_transfer WHERE cart_id = ? AND transfer_id = ?",
                Integer.class, cart.getId(), request.transferId());
        if (!previous.isEmpty()) {
            List<Shortage> shortages = jdbc.query("""
                    SELECT item_id, quantity FROM guest_cart_shortage
                    WHERE cart_id = ? AND transfer_id = ? ORDER BY item_id
                    """, (row, index) -> new Shortage(row.getObject("item_id", UUID.class), row.getInt("quantity")),
                    cart.getId(), request.transferId());
            return new GuestCartTransfer(previous.getFirst(), shortages);
        }

        Map<UUID, Integer> missing = new LinkedHashMap<>();
        for (AddCartItemRequest entry : request.items()) {
            WandProductEntity product = products.findByIdAndActiveTrueAndCustomerOwnerIdIsNull(entry.itemId()).orElse(null);
            if (product == null) {
                missing.merge(entry.itemId(), entry.quantity(), Integer::sum);
                continue;
            }
            CartItemEntity line = items.findByCart_IdAndProduct_Id(cart.getId(), product.getId()).orElse(null);
            int current = line == null ? 0 : line.getQuantity();
            int available = Math.min(MAX_QUANTITY_PER_PRODUCT, product.getStock()) - current;
            int accepted = Math.min(entry.quantity(), Math.max(0, available));
            if (accepted < entry.quantity()) {
                missing.merge(entry.itemId(), entry.quantity() - accepted, Integer::sum);
            }
            if (accepted == 0) continue;
            if (line == null) line = new CartItemEntity(cart, product, accepted);
            else line.setQuantity(current + accepted);
            items.save(line);
        }
        int skipped = missing.values().stream().mapToInt(Integer::intValue).sum();
        jdbc.update("INSERT INTO guest_cart_transfer (cart_id, transfer_id, skipped_units) VALUES (?, ?, ?)",
                cart.getId(), request.transferId(), skipped);
        List<Shortage> shortages = missing.entrySet().stream()
                .map(entry -> new Shortage(entry.getKey(), entry.getValue())).toList();
        jdbc.batchUpdate("""
                INSERT INTO guest_cart_shortage (cart_id, transfer_id, item_id, quantity) VALUES (?, ?, ?, ?)
                """, shortages, Math.max(1, shortages.size()), (statement, shortage) -> {
            statement.setObject(1, cart.getId());
            statement.setObject(2, request.transferId());
            statement.setObject(3, shortage.itemId());
            statement.setInt(4, shortage.quantity());
        });
        return new GuestCartTransfer(skipped, shortages);
    }

    public record Shortage(UUID itemId, int quantity) {}
    public record GuestCartTransfer(int skippedUnits, List<Shortage> skippedItems) {}

    @Transactional
    public CartResponse updateQuantity(UUID userId, UUID itemId, UpdateCartQuantityRequest request) {
        ShoppingCartEntity cart = lockedExistingCart(userId);
        CartItemEntity line = ownedLine(cart.getId(), itemId);
        if (request.quantity() > line.getQuantity()) {
            ensureStock(activeProduct(itemId, userId), request.quantity());
        }
        line.setQuantity(request.quantity());
        items.saveAndFlush(line);
        return get(userId);
    }

    @Transactional
    public CartResponse remove(UUID userId, RemoveCartItemRequest request) {
        ShoppingCartEntity cart = lockedExistingCart(userId);
        items.delete(ownedLine(cart.getId(), request.itemId()));
        items.flush();
        return get(userId);
    }

    @Transactional
    public CartResponse clear(UUID userId) {
        ShoppingCartEntity cart = carts.findByUserIdForUpdate(userId).orElse(null);
        if (cart != null) items.deleteAllByCart_Id(cart.getId());
        return get(userId);
    }

    private ShoppingCartEntity lockedOrCreateCart(UUID userId) {
        UserEntity user = users.findActiveByIdForUpdate(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Conta não encontrada"));
        return carts.findByUserIdForUpdate(userId).orElseGet(() -> carts.saveAndFlush(new ShoppingCartEntity(user)));
    }

    private ShoppingCartEntity lockedExistingCart(UUID userId) {
        users.findActiveByIdForUpdate(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Conta não encontrada"));
        return carts.findByUserIdForUpdate(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Carrinho vazio"));
    }

    private CartItemEntity ownedLine(UUID cartId, UUID itemId) {
        return items.findByCart_IdAndProduct_Id(cartId, itemId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Item não está no carrinho"));
    }

    private WandProductEntity activeProduct(UUID id, UUID userId) {
        return products.findPurchasable(id, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Item não encontrado"));
    }

    private void ensureStock(WandProductEntity product, int quantity) {
        if (quantity > product.getStock()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    product.getName() + ": " + product.getStock() + " unidade(s) disponível(is) em estoque");
        }
    }

    private CartResponse response(List<CartItemEntity> lines) {
        List<CartLineResponse> responses = lines.stream().map(CartLineResponse::from).toList();
        BigDecimal total = responses.stream().map(CartLineResponse::lineTotalGalleons)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        int count = responses.stream().mapToInt(CartLineResponse::quantity).sum();
        return new CartResponse(responses, total, count);
    }
}
