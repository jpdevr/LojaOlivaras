import { Component, DestroyRef, ElementRef, computed, effect, inject, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { finalize } from 'rxjs';
import { apiErrorMessage } from '../core/api';
import { formatBrl } from '../shared/money';
import { orderLabels } from '../shared/order-labels';
import {
  AdminApi, AdminOrderDetails, AdminOrderPage, OrderFilters, OrderStatus, SalesDashboard, SalesPeriod,
} from './admin-api';

const timeZone = 'America/Sao_Paulo';

function defaultFilters(): OrderFilters {
  return { q: '', date: '', status: '', sort: 'RECENT' };
}

@Component({
  selector: 'app-admin-sales',
  imports: [FormsModule],
  templateUrl: './admin-sales.html',
  styleUrl: './admin-sales.css',
})
export class AdminSales {
  private readonly api = inject(AdminApi);
  private readonly destroyRef = inject(DestroyRef);
  private readonly orderDialog = viewChild.required<ElementRef<HTMLDialogElement>>('orderDialog');
  private readonly ordersViewport = viewChild<ElementRef<HTMLDivElement>>('ordersViewport');
  private readonly dateTime = new Intl.DateTimeFormat('pt-BR', { dateStyle: 'short', timeStyle: 'short', timeZone });
  private readonly yearMonth = new Intl.DateTimeFormat('sv-SE', { year: 'numeric', month: '2-digit', timeZone });
  private readonly monthName = new Intl.DateTimeFormat('pt-BR', { month: 'short', timeZone: 'UTC' });
  readonly currentMonth = this.yearMonth.format(new Date());
  readonly currentYear = Number(this.currentMonth.slice(0, 4));
  readonly number = new Intl.NumberFormat('pt-BR');
  readonly formatBrl = formatBrl;
  readonly labels = orderLabels;
  readonly statuses: OrderStatus[] = ['CONFIRMED', 'AWAITING_PAYMENT', 'PAID', 'PROCESSING', 'SHIPPED', 'DELIVERED'];
  readonly origins = {
    EXISTING: 'Registro anterior', CHECKOUT: 'Pedido criado', AUTOMATIC: 'Atualização automática', ADMIN: 'Administração',
  };

  readonly period = signal<SalesPeriod>('MONTH');
  readonly month = signal(this.currentMonth);
  readonly year = signal(this.currentYear);
  readonly dashboard = signal<{ data: SalesDashboard; period: SalesPeriod } | null>(null);
  readonly metricsLoading = signal(true);
  readonly metricsError = signal<string | null>(null);
  readonly chartPeriod = computed(() => this.dashboard()?.period ?? this.period());
  private readonly metricsRefresh = signal(0);
  readonly maxRevenue = computed(() => Math.max(0, ...(this.dashboard()?.data.dailySales ?? []).map((entry) => entry.revenue)));

  filters = defaultFilters();
  private readonly appliedFilters = signal(defaultFilters());
  private readonly page = signal(0);
  readonly displayedPage = signal(0);
  readonly results = signal<AdminOrderPage | null>(null);
  readonly ordersLoading = signal(true);
  readonly ordersError = signal<string | null>(null);
  private readonly ordersRefresh = signal(0);

  private readonly selectedId = signal<string | null>(null);
  private readonly detailsRefresh = signal(0);
  readonly details = signal<AdminOrderDetails | null>(null);
  readonly detailsError = signal<string | null>(null);
  readonly statusMessage = signal('');
  readonly savingStatus = signal(false);
  readonly loadingLabel = signal(false);
  selectedStatus: OrderStatus | '' = '';

  constructor() {
    effect((onCleanup) => {
      const period = this.period();
      const monthValue = this.month();
      const year = period === 'MONTH' ? Number(monthValue.slice(0, 4)) : this.year();
      const month = Number(monthValue.slice(5, 7));
      this.metricsRefresh();
      this.metricsError.set(null);
      this.metricsLoading.set(true);
      const request = this.api.sales(period, year, month).subscribe({
        next: (data) => {
          this.dashboard.set({ data, period });
          this.metricsLoading.set(false);
        },
        error: (error: unknown) => {
          this.metricsError.set(apiErrorMessage(error, 'Não foi possível carregar as vendas.'));
          this.metricsLoading.set(false);
        },
      });
      onCleanup(() => request.unsubscribe());
    });

    effect((onCleanup) => {
      const filters = this.appliedFilters();
      const page = this.page();
      this.ordersRefresh();
      this.ordersError.set(null);
      this.ordersLoading.set(true);
      const request = this.api.orders(filters, page).subscribe({
        next: (data) => {
          if (page > 0 && !data.items.length) {
            this.page.set(Math.max(0, data.totalPages - 1));
            return;
          }
          this.results.set(data);
          this.displayedPage.set(page);
          this.ordersLoading.set(false);
        },
        error: (error: unknown) => {
          this.ordersError.set(apiErrorMessage(error, 'Não foi possível carregar os pedidos.'));
          this.ordersLoading.set(false);
        },
      });
      onCleanup(() => request.unsubscribe());
    });

    effect((onCleanup) => {
      const id = this.selectedId();
      this.detailsRefresh();
      this.details.set(null);
      this.detailsError.set(null);
      this.statusMessage.set('');
      this.selectedStatus = '';
      if (!id) return;
      const request = this.api.order(id).subscribe({
        next: (data) => this.details.set(data),
        error: (error: unknown) => this.detailsError.set(apiErrorMessage(error, 'Não foi possível abrir o pedido.')),
      });
      onCleanup(() => request.unsubscribe());
    });
  }

  setMonth(value: string): void {
    if (/^\d{4}-(0[1-9]|1[0-2])$/.test(value) && value >= '1900-01' && value <= this.currentMonth) this.month.set(value);
  }

  setYear(value: number): void {
    if (Number.isInteger(value) && value >= 1900 && value <= this.currentYear) this.year.set(value);
  }

  reloadMetrics(): void { this.metricsRefresh.update((revision) => revision + 1); }
  reloadOrders(): void { this.ordersRefresh.update((revision) => revision + 1); }
  reloadDetails(): void { this.detailsRefresh.update((revision) => revision + 1); }

  applyFilters(): void {
    this.page.set(0);
    this.appliedFilters.set({ ...this.filters });
    this.ordersViewport()?.nativeElement.scrollTo({ top: 0 });
  }

  clearFilters(): void {
    this.filters = defaultFilters();
    this.applyFilters();
  }

  goToPage(page: number): void {
    const results = this.results();
    if (!results || page < 0 || page >= results.totalPages || this.ordersLoading()) return;
    this.page.set(page);
    this.ordersViewport()?.nativeElement.scrollTo({ top: 0 });
  }

  openOrder(id: string): void {
    this.selectedId.set(id);
    this.orderDialog().nativeElement.showModal();
  }

  closeOrder(): void {
    if (!this.savingStatus()) this.orderDialog().nativeElement.close();
  }

  onDialogClose(): void { this.selectedId.set(null); }

  closeOnBackdrop(event: MouseEvent): void {
    if (event.target === event.currentTarget) this.closeOrder();
  }

  saveStatus(): void {
    const id = this.selectedId();
    const status = this.selectedStatus;
    if (!id || !status || this.savingStatus()) return;
    this.savingStatus.set(true);
    this.detailsError.set(null);
    this.statusMessage.set('');
    this.api.updateStatus(id, status).pipe(
      takeUntilDestroyed(this.destroyRef),
      finalize(() => this.savingStatus.set(false)),
    ).subscribe({
      next: (data) => {
        this.details.set(data);
        this.selectedStatus = '';
        this.statusMessage.set('Status atualizado.');
        this.reloadOrders();
      },
      error: (error: unknown) => this.detailsError.set(apiErrorMessage(error, 'Não foi possível alterar o status.')),
    });
  }

  downloadShippingLabel(): void {
    const id = this.selectedId();
    if (!id || this.loadingLabel()) return;
    this.loadingLabel.set(true);
    this.detailsError.set(null);
    this.api.shippingLabel(id).pipe(
      takeUntilDestroyed(this.destroyRef),
      finalize(() => this.loadingLabel.set(false)),
    ).subscribe({
      next: (pdf) => {
        if (this.selectedId() !== id) return;
        const url = URL.createObjectURL(pdf);
        const link = document.createElement('a');
        link.href = url;
        link.download = `etiqueta-${id}.pdf`;
        link.click();
        setTimeout(() => URL.revokeObjectURL(url), 1000);
      },
      error: (error: unknown) => {
        if (this.selectedId() === id) this.detailsError.set(apiErrorMessage(error, 'Não foi possível baixar a etiqueta.'));
      },
    });
  }

  formatDate(value: string): string { return this.dateTime.format(new Date(value)); }

  formatBucket(date: string): string {
    return this.chartPeriod() === 'YEAR'
      ? this.monthName.format(new Date(date)).replace('.', '')
      : `${date.slice(8, 10)}/${date.slice(5, 7)}`;
  }
}
