import { Component, model } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ProductSort } from '../core/catalog.service';

@Component({
  selector: 'app-product-sort-controls',
  imports: [FormsModule],
  host: { class: 'product-sort-controls', role: 'group', 'aria-label': 'Ordenação das varinhas' },
  template: `
    <label>
      Ordenar primeiro por
      <select [ngModel]="sort().sortBy" (ngModelChange)="change('sortBy', $event)">
        <option value="name">Nome</option>
        <option value="price">Preço</option>
      </select>
    </label>
    <label>
      Nome
      <select [ngModel]="sort().nameDirection" (ngModelChange)="change('nameDirection', $event)">
        <option value="ASC">A–Z</option>
        <option value="DESC">Z–A</option>
      </select>
    </label>
    <label>
      Preço
      <select [ngModel]="sort().priceDirection" (ngModelChange)="change('priceDirection', $event)">
        <option value="ASC">Menor primeiro</option>
        <option value="DESC">Maior primeiro</option>
      </select>
    </label>
  `,
})
export class ProductSortControls {
  readonly sort = model.required<ProductSort>();

  change<K extends keyof ProductSort>(field: K, value: ProductSort[K]): void {
    this.sort.update((sort) => ({ ...sort, [field]: value }));
  }
}
