import { AfterViewInit, ChangeDetectionStrategy, Component, ElementRef, inject, input, output, signal } from '@angular/core';

// Spec K2, R2 e R3: a confirmação que a equipe vê dentro de cada ação, com o motivo pedido ali (3 a 500 caracteres) e o botão com o peso da ação.
@Component({
  selector: 'app-confirmacao-com-motivo',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: block;
    }
    .confirmacao__corpo {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-sm);
      max-width: 26.25rem;
    }
    .confirmacao__acoes {
      display: flex;
      flex-wrap: wrap;
      gap: var(--otz-space-sm);
    }
  `,
  template: `
    <section class="otz-card" role="alertdialog" aria-label="Confirmação" data-confirmacao>
      <div class="confirmacao__corpo">
        <h3 class="otz-secao__titulo" data-confirmacao-titulo>{{ titulo() }}</h3>
        @for (linha of linhas(); track $index) {
          <p>{{ linha }}</p>
        }
        <div class="otz-campo">
          <label class="otz-campo__rotulo" for="confirmacao-motivo">Motivo (3 a 500 caracteres)</label>
          <input class="otz-campo__controle" id="confirmacao-motivo" maxlength="500" autocomplete="off" data-motivo [value]="motivo()" (input)="motivo.set(valorDe($event))" />
        </div>
        @if (erro()) {
          <p class="otz-campo__erro" role="alert" data-erro-motivo><i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>{{ erro() }}</span></p>
        }
        <div class="confirmacao__acoes">
          <button type="button" class="otz-botao otz-botao--secundario" data-cancelar-confirmacao (click)="cancelada.emit()">Voltar</button>
          <button type="button" class="otz-botao" [class.otz-botao--perigo]="perigo()" data-confirmar (click)="confirmar()">{{ rotulo() }}</button>
        </div>
      </div>
    </section>
  `,
})
export class ConfirmacaoComMotivo implements AfterViewInit {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  readonly titulo = input.required<string>();
  readonly mensagem = input('');
  readonly rotulo = input.required<string>();
  readonly perigo = input(false);
  readonly confirmada = output<string>();
  readonly cancelada = output<void>();

  protected readonly motivo = signal('');
  protected readonly erro = signal('');

  // A confirmação abre perto do botão, mas pode ficar abaixo da dobra: traz para a vista (o jsdom não tem scrollIntoView).
  ngAfterViewInit(): void {
    this.host.nativeElement.scrollIntoView?.({ block: 'nearest' });
  }

  protected linhas(): string[] {
    return this.mensagem().split('\n').filter((l) => l.trim());
  }

  protected valorDe(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }

  protected confirmar(): void {
    const m = this.motivo().trim();
    if (m.length < 3 || m.length > 500) {
      this.erro.set('Informe o motivo (3 a 500 caracteres).');
      return;
    }
    this.erro.set('');
    this.confirmada.emit(m);
  }
}
