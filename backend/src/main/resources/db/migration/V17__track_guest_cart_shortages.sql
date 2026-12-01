CREATE TABLE guest_cart_shortage (
    cart_id UUID NOT NULL,
    transfer_id UUID NOT NULL,
    item_id UUID NOT NULL,
    quantity INT NOT NULL CHECK (quantity > 0),
    PRIMARY KEY (cart_id, transfer_id, item_id),
    FOREIGN KEY (cart_id, transfer_id) REFERENCES guest_cart_transfer (cart_id, transfer_id) ON DELETE CASCADE
);
