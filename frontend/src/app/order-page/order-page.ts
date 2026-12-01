import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { DatePipe } from '@angular/common';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { EMPTY, Subject, catchError, combineLatest, distinctUntilChanged, exhaustMap, map,
  startWith, switchMap, takeWhile, tap, timer } from 'rxjs';
import { CheckoutService, OrderResponse } from '../core/checkout.service';
import { formatBrl } from '../shared/money';
import { orderLabels, orderSteps } from '../shared/order-labels';
import { StoreNavigation } from '../shared/store-navigation';
import { apiErrorMessage } from '../core/api';

@Component({
  selector: 'app-order-page',
  imports: [DatePipe, RouterLink, StoreNavigation],
  templateUrl: './order-page.html',
  styleUrl: './order-page.css',
})
export class OrderPage {
  readonly formatMoney = formatBrl;
  private readonly checkout = inject(CheckoutService);
  private readonly route = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);
  private readonly reloads = new Subject<void>();

  readonly labels = orderLabels;
  readonly steps = orderSteps;
  readonly order = signal<OrderResponse | null>(null);
  readonly qrCode = signal<string | null>(null);
  readonly loading = signal(true);
  readonly errorMessage = signal<string | null>(null);
  readonly statusError = signal<string | null>(null);
  readonly boletoError = signal<string | null>(null);
  readonly currentStep = computed(() => this.steps.findIndex((step) => step.status === this.order()?.status));

  constructor() {
    const orderIds = this.route.paramMap.pipe(map((params) => params.get('id')), distinctUntilChanged());
    combineLatest([orderIds, this.reloads.pipe(startWith(undefined))]).pipe(
      switchMap(([orderId]) => {
        if (!orderId) return EMPTY;

        this.loading.set(true);
        this.errorMessage.set(null);
        this.order.set(null);
        this.qrCode.set(null);
        this.statusError.set(null);
        this.boletoError.set(null);

        return this.checkout.getOrder(orderId).pipe(
          catchError((error: unknown) => {
            this.errorMessage.set(apiErrorMessage(error, 'Não foi possível carregar este pedido.'));
            this.loading.set(false);
            return EMPTY;
          }),
          tap((order) => {
            this.order.set(order);
            this.loading.set(false);
          }),
          switchMap((order) => order.status === 'DELIVERED' ? EMPTY : this.pollOrderStatus(orderId)),
        );
      }),
      takeUntilDestroyed(this.destroyRef),
    ).subscribe((status) => {
      this.qrCode.set(status.qrCodeDataUri);
      this.statusError.set(null);
      this.order.update((order) => order ? {
        ...order,
        status: status.orderStatus,
        paymentStatus: status.paymentStatus,
        paidAt: status.paidAt,
        estimatedDeliveryAt: status.estimatedDeliveryAt,
        deliveredAt: status.deliveredAt,
      } : order);
    });
  }

  retry(): void {
    this.reloads.next();
  }

  private pollOrderStatus(orderId: string) {
    return timer(0, 5000).pipe(
      exhaustMap(() => this.checkout.getPaymentStatus(orderId).pipe(
        catchError((error: unknown) => {
          this.statusError.set(apiErrorMessage(error, 'Não foi possível atualizar o status do pedido.'));
          return EMPTY;
        }),
      )),
      takeWhile((status) => status.orderStatus !== 'DELIVERED', true),
    );
  }

  downloadBoleto(): void {
    const orderId = this.order()?.id;
    if (!orderId) return;
    this.boletoError.set(null);
    this.checkout.downloadBoleto(orderId).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (pdf) => {
        const url = URL.createObjectURL(pdf);
        const link = document.createElement('a');
        link.href = url;
        link.download = `boleto-${orderId}.pdf`;
        link.click();
        URL.revokeObjectURL(url);
      },
      error: (error: unknown) => this.boletoError.set(apiErrorMessage(error, 'Não foi possível baixar o boleto.')),
    });
  }
}
