import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, throwError } from 'rxjs';
import { AuthService } from '../core/auth.service';
import { API_BASE_URL } from '../core/api';
import type { OrderDeliveryAddress, OrderLine } from '../core/checkout.service';

export type SalesPeriod = 'MONTH' | 'YEAR';
export type OrderStatus = 'CONFIRMED' | 'AWAITING_PAYMENT' | 'PAID' | 'PROCESSING' | 'SHIPPED' | 'DELIVERED';
export type OrderSort = 'RECENT' | 'OLDEST' | 'TOTAL_HIGH' | 'TOTAL_LOW';

export interface SalesDashboard {
  approvedRevenue: number;
  orderCount: number;
  unitsSold: number;
  averageTicket: number;
  dailySales: { date: string; revenue: number; units: number }[];
}

export interface OrderFilters {
  q: string;
  date: string;
  status: OrderStatus | '';
  sort: OrderSort;
}

export interface AdminOrderSummary {
  id: string;
  createdAt: string;
  recipient: string;
  customerName: string;
  status: OrderStatus;
  paymentMethod: string;
  paymentStatus: string;
  total: number;
}

export interface AdminOrderPage {
  items: AdminOrderSummary[];
  totalItems: number;
  totalPages: number;
}

export interface AdminOrderDetails {
  order: AdminOrderSummary;
  items: OrderLine[];
  address: OrderDeliveryAddress;
  history: {
    id: number;
    previousStatus: OrderStatus | null;
    status: OrderStatus;
    previousPaymentStatus: string | null;
    paymentStatus: string;
    origin: 'EXISTING' | 'CHECKOUT' | 'AUTOMATIC' | 'ADMIN';
    occurredAt: string;
  }[];
  allowedStatuses: OrderStatus[];
  shippingAvailable: boolean;
}

export function adminSessionErrors() {
  const auth = inject(AuthService);
  const router = inject(Router);
  return (error: unknown) => {
    if (error instanceof HttpErrorResponse && (error.status === 401 || error.status === 403)) {
      auth.clearSession();
      void router.navigate(['/admin/entrar']);
    }
    return throwError(() => error);
  };
}

@Injectable({ providedIn: 'root' })
export class AdminApi {
  private readonly http = inject(HttpClient);
  private readonly handleSessionError = adminSessionErrors();
  private readonly url = `${API_BASE_URL}/admin`;

  sales(period: SalesPeriod, year: number, month: number) {
    return this.http.get<SalesDashboard>(`${this.url}/sales`, { params: { period, year, month } })
      .pipe(catchError(this.handleSessionError));
  }

  orders(filters: OrderFilters, page: number) {
    let params = new HttpParams().set('sort', filters.sort).set('page', page);
    if (filters.q.trim()) params = params.set('q', filters.q.trim());
    if (filters.date) params = params.set('date', filters.date);
    if (filters.status) params = params.set('status', filters.status);
    return this.http.get<AdminOrderPage>(`${this.url}/orders`, { params })
      .pipe(catchError(this.handleSessionError));
  }

  order(id: string) {
    return this.http.get<AdminOrderDetails>(`${this.url}/orders/${id}`)
      .pipe(catchError(this.handleSessionError));
  }

  updateStatus(id: string, status: OrderStatus) {
    return this.http.patch<AdminOrderDetails>(`${this.url}/orders/${id}/status`, { status })
      .pipe(catchError(this.handleSessionError));
  }

  shippingLabel(id: string) {
    return this.http.get(`${this.url}/orders/${id}/shipping-label`, { responseType: 'blob' })
      .pipe(catchError(this.handleSessionError));
  }
}
