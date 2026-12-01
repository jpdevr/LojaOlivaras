import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { defaultProductSort } from '../core/catalog.service';
import { WishlistService } from '../core/wishlist.service';
import { ProductSortControls } from '../shared/product-sort-controls';
import { StoreNavigation } from '../shared/store-navigation';
import { WandCard } from '../shared/wand-card';

@Component({
  selector: 'app-wishlist-page',
  imports: [ProductSortControls, StoreNavigation, WandCard],
  templateUrl: './wishlist-page.html',
})
export class WishlistPage {
  private readonly wishlist = inject(WishlistService);
  private readonly destroyRef = inject(DestroyRef);

  readonly items = this.wishlist.items;
  readonly loading = signal(true);
  readonly sort = signal(defaultProductSort);
  readonly errorMessage = signal<string | null>(null);
  private readonly collator = new Intl.Collator('pt-BR', { sensitivity: 'base' });

  readonly sortedItems = computed(() => {
    const { sortBy, nameDirection, priceDirection } = this.sort();
    const nameMultiplier = nameDirection === 'ASC' ? 1 : -1;
    const priceMultiplier = priceDirection === 'ASC' ? 1 : -1;
    return [...this.items()].sort((first, second) => {
      const name = nameMultiplier * this.collator.compare(first.name, second.name);
      const price = priceMultiplier * (first.priceGalleons - second.priceGalleons);
      return (sortBy === 'name' ? name || price : price || name) || first.itemId.localeCompare(second.itemId);
    });
  });

  constructor() {
    this.retry();
  }

  retry(): void {
    this.loading.set(true);
    this.errorMessage.set(null);
    this.wishlist.load().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => this.loading.set(false),
      error: () => {
        this.errorMessage.set('Não foi possível carregar sua wishlist. Tente novamente.');
        this.loading.set(false);
      },
    });
  }
}
