import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { catchError } from 'rxjs';
import { API_BASE_URL } from '../core/api';
import { adminSessionErrors } from './admin-api';

export interface WandDraft {
  name: string;
  description: string;
  priceGalleons: number | null;
  stock: number | null;
  wood: string;
  core: string;
  lengthInches: number | null;
  flexibility: string;
  maker: string;
}

export interface StockItem {
  id: string;
  name: string;
  priceGalleons: number;
  stock: number;
  active: boolean;
  description: string;
  wood?: string;
  core?: string;
  lengthInches?: number;
  flexibility?: string;
  maker?: string;
  imageUrl?: string;
  imageUrls: string[];
}

export interface StockQuery {
  search: string;
  page: number;
  availability: 'ALL' | 'AVAILABLE' | 'LOW' | 'OUT' | 'HIDDEN';
  sort: 'NAME' | 'PRICE' | 'STOCK';
}

export interface StockPage {
  items: StockItem[];
  totalPages: number;
  totalItems: number;
}

export interface StockEvent {
  id: number;
  productId: string;
  productName: string;
  event: 'CREATED' | 'EDITED' | 'ADJUSTMENT' | 'STOCK' | 'PUBLISHED' | 'HIDDEN';
  stockBefore?: number;
  stockAfter?: number;
  changedFields?: string;
  occurredAt: string;
}

@Injectable({ providedIn: 'root' })
export class AdminInventoryApi {
  private readonly http = inject(HttpClient);
  private readonly handleSessionError = adminSessionErrors();
  private readonly url = `${API_BASE_URL}/admin/inventory`;

  stock(query: StockQuery) {
    return this.http.get<StockPage>(this.url, { params: { ...query } })
      .pipe(catchError(this.handleSessionError));
  }

  saveWand(wand: WandDraft, images: File[], id?: string) {
    const form = new FormData();
    form.append('product', new Blob([JSON.stringify(wand)], { type: 'application/json' }));
    for (const image of images) form.append('images', image);
    const request = id
      ? this.http.put<StockItem>(`${this.url}/${id}`, form)
      : this.http.post<StockItem>(this.url, form);
    return request.pipe(catchError(this.handleSessionError));
  }

  adjustStock(id: string, change: number) {
    return this.http.patch<StockItem>(`${this.url}/${id}/stock`, { change })
      .pipe(catchError(this.handleSessionError));
  }

  setVisibility(id: string, active: boolean) {
    return this.http.patch<StockItem>(`${this.url}/${id}/visibility`, { active })
      .pipe(catchError(this.handleSessionError));
  }

  history(productId?: string) {
    const path = productId ? `${this.url}/${productId}/history` : `${this.url}/history`;
    return this.http.get<StockEvent[]>(path).pipe(catchError(this.handleSessionError));
  }
}
