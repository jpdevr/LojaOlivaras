import { Injectable, signal } from '@angular/core';

@Injectable({ providedIn: 'root' })
export class WandDetailsService {
  readonly itemId = signal<string | null>(null);
  readonly cartItemId = signal<string | null>(null);

  openFromCart(itemId: string): void {
    this.cartItemId.set(itemId);
    this.itemId.set(itemId);
  }
}
