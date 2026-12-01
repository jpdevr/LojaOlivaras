import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { FormsModule } from '@angular/forms';
import { EMPTY, Subject, catchError, switchMap } from 'rxjs';
import {
  CatalogFilterOptions, CatalogFilters, CatalogItem, CatalogService, ProductSort, defaultProductSort,
} from '../core/catalog.service';
import { AuthService } from '../core/auth.service';
import { WishlistService } from '../core/wishlist.service';
import { ProductSortControls } from '../shared/product-sort-controls';
import { StoreNavigation } from '../shared/store-navigation';
import { WandCard } from '../shared/wand-card';

const emptyFilters: CatalogFilters = {
  minPrice: null, maxPrice: null, wood: '', core: '', flexibility: '', maker: '', canonTier: '', onlyAvailable: false,
};

@Component({
  selector: 'app-catalog-page',
  imports: [FormsModule, ProductSortControls, StoreNavigation, WandCard],
  templateUrl: './catalog-page.html',
})
export class CatalogPage {
  private readonly catalog = inject(CatalogService);
  private readonly auth = inject(AuthService);
  private readonly wishlist = inject(WishlistService);
  private readonly route = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);
  private readonly pageRequests = new Subject<number>();
  private readonly appliedFilters = signal<CatalogFilters>(emptyFilters);

  readonly items = signal<CatalogItem[]>([]);
  readonly loading = signal(true);
  readonly errorMessage = signal<string | null>(null);
  readonly query = signal('');
  readonly currentPage = signal(0);
  readonly totalPages = signal(0);
  readonly totalResults = signal(0);
  readonly wishlistMessage = signal<string | null>(null);
  readonly filterOptions = signal<CatalogFilterOptions>({ woods: [], cores: [], flexibilities: [], makers: [] });
  readonly filterOptionsError = signal(false);
  readonly sort = signal(defaultProductSort);
  readonly activeFilterCount = computed(() => Object.values(this.appliedFilters())
    .filter((value) => value !== null && value !== '' && value !== false).length);

  draft = { ...emptyFilters };
  priceError = false;

  constructor() {
    if (this.auth.getCurrentUser()()?.role === 'CUSTOMER') {
      this.wishlist.load().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
        error: () => this.wishlistMessage.set('Não foi possível carregar seus favoritos.'),
      });
    }
    this.loadFilterOptions();

    this.pageRequests.pipe(
      switchMap((page) => {
        this.loading.set(true);
        this.errorMessage.set(null);
        this.currentPage.set(page);
        return this.catalog.search(this.query(), page, 20, this.appliedFilters(), this.sort()).pipe(
          catchError(() => {
            this.errorMessage.set('Não foi possível carregar o catálogo. Tente novamente.');
            this.loading.set(false);
            return EMPTY;
          }),
        );
      }),
      takeUntilDestroyed(this.destroyRef),
    ).subscribe((response) => {
      this.items.set(response.content);
      this.currentPage.set(response.number);
      this.totalPages.set(response.totalPages);
      this.totalResults.set(response.totalElements);
      this.loading.set(false);
    });

    this.route.queryParamMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((params) => {
      this.query.set(params.get('q')?.trim() ?? '');
      this.loadPage(0);
    });
  }

  loadPage(page: number): void {
    this.pageRequests.next(page);
  }

  loadFilterOptions(): void {
    this.filterOptionsError.set(false);
    this.catalog.filterOptions().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (options) => this.filterOptions.set(options),
      error: () => this.filterOptionsError.set(true),
    });
  }

  applyFilters(menu: HTMLDetailsElement): void {
    const { minPrice, maxPrice } = this.draft;
    this.priceError = (minPrice !== null && minPrice < 0) || (maxPrice !== null && maxPrice < 0)
      || (minPrice !== null && maxPrice !== null && minPrice > maxPrice);
    if (this.priceError) return;
    this.appliedFilters.set({ ...this.draft });
    this.closeFilters(menu);
    this.loadPage(0);
  }

  clearFilters(menu: HTMLDetailsElement): void {
    this.draft = { ...emptyFilters };
    this.applyFilters(menu);
  }

  closeFilters(menu: HTMLDetailsElement): void {
    menu.open = false;
    menu.querySelector('summary')?.focus();
  }

  changeSort(sort: ProductSort): void {
    this.sort.set(sort);
    this.loadPage(0);
  }
}
