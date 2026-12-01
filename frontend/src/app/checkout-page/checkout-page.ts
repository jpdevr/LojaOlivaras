import { Component, DestroyRef, ElementRef, computed, inject, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { CartResponse, CartService } from '../core/cart.service';
import { CheckoutService, PaymentMethod, ShippingPolicy } from '../core/checkout.service';
import type { Address } from '../core/profile.service';
import { StoreNavigation } from '../shared/store-navigation';
import { apiErrorMessage } from '../core/api';
import { formatBrl } from '../shared/money';

@Component({
  selector: 'app-checkout-page',
  imports: [FormsModule, RouterLink, StoreNavigation],
  templateUrl: './checkout-page.html',
})
export class CheckoutPage {
  private readonly checkout = inject(CheckoutService);
  private readonly cartService = inject(CartService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly selectedIds = new Set(inject(ActivatedRoute).snapshot.queryParamMap.getAll('item'));
  private readonly cpfField = viewChild<ElementRef<HTMLInputElement>>('cpfField');

  readonly addresses = signal<Address[]>([]);
  readonly cart = signal<CartResponse | null>(null);
  readonly selectedItems = computed(() => (this.cart()?.items ?? [])
    .filter((item) => this.selectedIds.size === 0 || this.selectedIds.has(item.itemId)));
  readonly selectedTotal = computed(() => this.selectedItems().reduce((total, item) => total + item.lineTotalGalleons, 0));
  readonly shippingPolicy = signal<ShippingPolicy | null>(null);
  readonly shipping = computed(() => {
    const policy = this.shippingPolicy();
    return policy === null ? null : Math.round(this.selectedTotal() * 100) >= Math.round(policy.freeFrom * 100)
      ? 0 : policy.standard;
  });
  readonly formatMoney = formatBrl;
  readonly canConfirm = computed(() => {
    const items = this.selectedItems();
    return items.length > 0 && (this.selectedIds.size === 0 || this.selectedIds.size === items.length)
      && items.every((item) => item.available);
  });
  readonly loading = signal(true);
  readonly loadingCart = signal(true);
  readonly submitting = signal(false);
  readonly errorMessage = signal<string | null>(null);
  readonly shippingError = signal<string | null>(null);

  selectedAddressId = '';
  paymentMethod: PaymentMethod = 'PIX';
  cpf = '';
  cpfTouched = false;
  confirmAttempted = false;

  constructor() {
    this.loadShipping();
    this.checkout.listAddresses().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (addresses) => {
        this.addresses.set(addresses);
        this.selectedAddressId = addresses.find((address) => address.defaultAddress)?.id
          ?? addresses[0]?.id
          ?? '';
        this.loading.set(false);
      },
      error: (error: unknown) => {
        this.errorMessage.set(apiErrorMessage(error, 'Não foi possível carregar os endereços para entrega.'));
        this.loading.set(false);
      },
    });
    this.cartService.getCart().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (cart) => {
        this.cart.set(cart);
        this.loadingCart.set(false);
      },
      error: (error: unknown) => {
        this.errorMessage.set(apiErrorMessage(error, 'Não foi possível carregar o resumo do carrinho.'));
        this.loadingCart.set(false);
      },
    });
  }

  loadShipping(): void {
    this.shippingError.set(null);
    this.checkout.shipping().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (policy) => this.shippingPolicy.set(policy),
      error: (error: unknown) => this.shippingError.set(apiErrorMessage(error, 'Não foi possível consultar o frete.')),
    });
  }

  confirmOrder(): void {
    if (this.submitting() || !this.selectedAddressId || !this.canConfirm() || this.shipping() === null) return;
    this.cpfTouched = true;
    this.confirmAttempted = true;
    this.errorMessage.set(null);
    if (!this.validCpf()) {
      this.cpfField()?.nativeElement.focus();
      return;
    }
    this.submitting.set(true);
    this.checkout.confirm(this.selectedAddressId, this.paymentMethod, this.cpf.trim(),
      this.selectedItems().map((item) => item.itemId))
      .pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
        next: (order) => {
          this.cartService.refreshTotal();
          void this.router.navigate(['/orders', order.id]);
        },
        error: (error: unknown) => {
          this.errorMessage.set(apiErrorMessage(error, 'Não foi possível confirmar o pedido. Confira os dados e tente novamente.', 'cpf'));
          this.submitting.set(false);
        },
      });
  }

  validCpf(): boolean {
    const value = this.cpf.trim();
    if (!/^(?:\d{11}|\d{3}\.\d{3}\.\d{3}-\d{2})$/.test(value)) return false;
    const digits = value.replace(/\D/g, '');
    if (/^(\d)\1{10}$/.test(digits)) return false;

    for (const count of [9, 10]) {
      let sum = 0;
      for (let index = 0; index < count; index++) {
        sum += Number(digits[index]) * (count + 1 - index);
      }
      if ((sum * 10) % 11 % 10 !== Number(digits[count])) return false;
    }
    return true;
  }
}
