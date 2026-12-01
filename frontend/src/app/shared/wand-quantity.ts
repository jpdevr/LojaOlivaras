import { Component, computed, input, model } from '@angular/core';

@Component({
  selector: 'app-wand-quantity',
  template: `
    <label class="wand-quantity">
      <span>Quantidade</span>
      <input type="number" inputmode="numeric" min="1" [max]="limit()" step="1"
             [value]="value()" [disabled]="disabled()"
             (input)="update($event)" (blur)="normalize($event)">
    </label>
  `,
  styles: `
    .wand-quantity { display: flex; gap: .4rem; align-items: center; flex-wrap: wrap; }
    .wand-quantity input { width: 5.25rem; min-width: 0; }
  `,
})
export class WandQuantity {
  readonly max = input.required<number>();
  readonly disabled = input(false);
  readonly quantity = model(1);
  readonly limit = computed(() => Math.max(1, Math.min(99, this.max())));
  readonly value = computed(() => Math.min(this.limit(), this.quantity()));

  update(event: Event): void {
    const field = event.target as HTMLInputElement;
    if (field.validity.valid && Number.isInteger(field.valueAsNumber)) {
      this.quantity.set(field.valueAsNumber);
    }
  }

  normalize(event: Event): void {
    (event.target as HTMLInputElement).value = String(this.value());
  }
}
