import { ChangeDetectorRef, Component, DestroyRef, ElementRef, effect, inject, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { Observable } from 'rxjs';
import { apiErrorMessage } from '../core/api';
import { formatBrl } from '../shared/money';
import { WandImage } from '../shared/wand-image';
import { AdminInventoryApi, StockEvent, StockItem, StockPage, StockQuery, WandDraft } from './admin-inventory-api';

type Editor = { type: 'create' }
  | { type: 'edit' | 'adjust' | 'visibility'; item: StockItem }
  | { type: 'history'; item?: StockItem };

@Component({
  selector: 'app-admin-inventory',
  imports: [FormsModule, WandImage],
  templateUrl: './admin-inventory.html',
})
export class AdminInventory {
  private readonly api = inject(AdminInventoryApi);
  private readonly changeDetector = inject(ChangeDetectorRef);
  private readonly destroyRef = inject(DestroyRef);
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('stockDialog');
  readonly criteria = signal<StockQuery>({ search: '', page: 0, availability: 'ALL', sort: 'NAME' });
  readonly stock = signal<StockPage | null>(null);
  readonly editor = signal<Editor | null>(null);
  readonly history = signal<StockEvent[] | null>(null);
  readonly loadFailed = signal(false);
  readonly saving = signal(false);
  readonly message = signal('');
  readonly error = signal('');
  readonly money = formatBrl;
  readonly date = new Intl.DateTimeFormat('pt-BR', { dateStyle: 'short', timeStyle: 'short' });
  readonly dateValue = Date.parse;
  readonly eventLabels: Record<StockEvent['event'], string> = {
    CREATED: 'Cadastrada', EDITED: 'Editada', ADJUSTMENT: 'Ajuste de estoque',
    STOCK: 'Movimentação de estoque', PUBLISHED: 'Publicada', HIDDEN: 'Ocultada',
  };
  readonly imageLabels = ['Imagem de capa', 'Imagem extra 1', 'Imagem extra 2'];
  selectedImages: (File | null)[] = [null, null, null];
  search = '';
  availability: StockQuery['availability'] = 'ALL';
  sort: StockQuery['sort'] = 'NAME';
  quantity: number | null = null;
  direction: 'in' | 'out' = 'in';
  draft = this.wandDraft();

  constructor() {
    effect((onCleanup) => {
      const query = this.criteria();
      this.loadFailed.set(false);
      this.stock.set(null);
      const request = this.api.stock(query).subscribe({
        next: (stock) => this.stock.set(stock),
        error: () => this.loadFailed.set(true),
      });
      onCleanup(() => request.unsubscribe());
    });

    effect((onCleanup) => {
      const editor = this.editor();
      if (editor?.type !== 'history') return;
      this.history.set(null);
      const request = this.api.history(editor.item?.id).subscribe({
        next: (history) => this.history.set(history),
        error: () => this.error.set('Não foi possível carregar as movimentações.'),
      });
      onCleanup(() => request.unsubscribe());
    });
  }

  filter(): void {
    this.criteria.set({ search: this.search.trim(), page: 0, availability: this.availability, sort: this.sort });
  }

  goToPage(page: number): void {
    this.criteria.update((query) => ({ ...query, page }));
  }

  beginWand(item?: StockItem): void {
    this.draft = this.wandDraft(item);
    this.selectedImages = [null, null, null];
    this.openEditor(item ? { type: 'edit', item } : { type: 'create' });
  }

  beginAdjustment(item: StockItem): void {
    this.quantity = null;
    this.direction = 'in';
    this.openEditor({ type: 'adjust', item });
  }

  beginVisibility(item: StockItem): void {
    this.openEditor({ type: 'visibility', item });
  }

  beginHistory(item?: StockItem): void {
    this.openEditor({ type: 'history', item });
  }

  cancel(): void {
    if (!this.saving()) this.dialog().nativeElement.close();
  }

  closeFromOutside(event: MouseEvent): void {
    const dialog = this.dialog().nativeElement;
    if (event.target !== dialog) return;
    const { left, right, top, bottom } = dialog.getBoundingClientRect();
    if (event.clientX < left || event.clientX > right || event.clientY < top || event.clientY > bottom) {
      this.cancel();
    }
  }

  get hasCompleteGallery(): boolean {
    return this.selectedImages.every((file) => file !== null);
  }

  selectImage(event: Event, index: number): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.item(0) ?? null;
    this.error.set('');
    if (file && (file.size === 0 || file.size > 5 * 1024 * 1024)) {
      input.value = '';
      this.selectedImages[index] = null;
      this.error.set('Cada imagem deve ter conteúdo e até 5 MB.');
      return;
    }
    this.selectedImages[index] = file;
  }

  saveWand(editId?: string): void {
    if (!editId && !Number.isInteger(this.draft.stock)) {
      this.error.set('Informe um número inteiro de unidades.');
      return;
    }
    if (!editId && !this.hasCompleteGallery) {
      this.error.set('Selecione a imagem de capa e as duas imagens extras para cadastrar.');
      return;
    }
    if (!this.selectedImages[0] && this.selectedImages.slice(1).some((file) => file !== null)) {
      this.error.set('Selecione uma nova capa para substituir a galeria.');
      return;
    }
    const wand = { ...this.draft, name: this.draft.name.trim(), description: this.draft.description.trim() };
    const images = this.selectedImages.filter((file): file is File => file !== null);
    this.save(this.api.saveWand(wand, images, editId),
      (item) => `${item.name} ${editId ? 'atualizada' : 'cadastrada'}.`);
  }

  adjustStock(item: StockItem): void {
    if (this.quantity === null || !Number.isInteger(this.quantity) || this.quantity <= 0) {
      this.error.set('Informe uma quantidade inteira maior que zero.');
      return;
    }
    const change = this.direction === 'in' ? this.quantity : -this.quantity;
    this.save(this.api.adjustStock(item.id, change), (updated) => `Estoque atualizado para ${updated.stock} unidade(s).`);
  }

  changeVisibility(item: StockItem): void {
    this.save(this.api.setVisibility(item.id, !item.active),
      (updated) => `${updated.name} ${updated.active ? 'publicada' : 'ocultada'}.`);
  }

  private openEditor(editor: Editor): void {
    this.error.set('');
    this.message.set('');
    this.editor.set(editor);
    this.changeDetector.detectChanges();
    this.dialog().nativeElement.showModal();
  }

  private save(request: Observable<StockItem>, onSaved: (item: StockItem) => string): void {
    if (this.saving()) return;
    this.saving.set(true);
    this.error.set('');
    request.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (item) => {
        this.saving.set(false);
        this.cancel();
        this.message.set(onSaved(item));
        this.goToPage(0);
      },
      error: (error: unknown) => {
        this.saving.set(false);
        this.error.set(apiErrorMessage(error, 'Não foi possível salvar. Tente novamente.'));
      },
    });
  }

  private wandDraft(item?: StockItem): WandDraft {
    return {
      name: item?.name ?? '',
      description: item?.description ?? '',
      priceGalleons: item?.priceGalleons ?? null,
      stock: item?.stock ?? 0,
      wood: item?.wood ?? '',
      core: item?.core ?? '',
      lengthInches: item?.lengthInches ?? null,
      flexibility: item?.flexibility ?? '',
      maker: item?.maker ?? '',
    };
  }
}
