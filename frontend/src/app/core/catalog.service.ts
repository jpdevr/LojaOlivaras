import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { API_BASE_URL } from './api';

export interface CatalogItem {
  id: string;
  slug: string;
  name: string;
  ownerName: string | null;
  wood: string | null;
  core: string | null;
  lengthInches: number | null;
  flexibility: string | null;
  maker: string | null;
  description: string;
  canonTier: string;
  sourceReference?: string;
  priceGalleons: number;
  available: boolean;
  stock: number;
  imageUrl: string | null;
  imageUrls?: string[];
}

export interface CatalogPage {
  content: CatalogItem[];
  totalElements: number;
  totalPages: number;
  number: number;
  size: number;
}

export interface CatalogFilters {
  minPrice: number | null;
  maxPrice: number | null;
  wood: string;
  core: string;
  flexibility: string;
  maker: string;
  canonTier: string;
  onlyAvailable: boolean;
}

export interface CatalogFilterOptions {
  woods: string[];
  cores: string[];
  flexibilities: string[];
  makers: string[];
}

export type SortDirection = 'ASC' | 'DESC';

export interface ProductSort {
  sortBy: 'name' | 'price';
  nameDirection: SortDirection;
  priceDirection: SortDirection;
}

export const defaultProductSort: ProductSort = { sortBy: 'name', nameDirection: 'ASC', priceDirection: 'ASC' };

@Injectable({ providedIn: 'root' })
export class CatalogService {
  private readonly http = inject(HttpClient);
  private readonly catalogUrl = `${API_BASE_URL}/catalogo`;

  list(page = 0, size = 100): Observable<CatalogPage> {
    const params = new HttpParams().set('page', page).set('size', size);
    return this.http.get<CatalogPage>(`${this.catalogUrl}/list-item`, { params });
  }

  search(query: string, page = 0, size = 100, filters?: CatalogFilters,
         sort: ProductSort = defaultProductSort): Observable<CatalogPage> {
    let params = new HttpParams().set('q', query).set('page', page).set('size', size)
      .set('sortBy', sort.sortBy).set('nameDirection', sort.nameDirection).set('priceDirection', sort.priceDirection);
    if (filters) {
      params = params.set('exactAttributes', true);
      for (const [key, value] of Object.entries(filters)) {
        if (value !== null && value !== '' && value !== false) params = params.set(key, value);
      }
    }
    return this.http.get<CatalogPage>(`${this.catalogUrl}/search`, { params });
  }

  filterOptions(): Observable<CatalogFilterOptions> {
    return this.http.get<CatalogFilterOptions>(`${this.catalogUrl}/filters`);
  }

  detail(itemId: string): Observable<CatalogItem> {
    return this.http.get<CatalogItem>(`${this.catalogUrl}/item-detail/${itemId}`);
  }

  related(itemId: string): Observable<CatalogItem[]> {
    return this.http.get<CatalogItem[]>(`${this.catalogUrl}/item-detail/${itemId}/related`);
  }
}
