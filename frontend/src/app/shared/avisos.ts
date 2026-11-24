import { ChangeDetectionStrategy, Component, Injectable, inject, signal } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { mensagemErro } from './erro';

export interface Aviso {
  id: number;
  tipo: 'sucesso' | 'erro';
  mensagem: string;
}

// Spec 33: só o sucesso some sozinho; o erro fica até "Fechar aviso" (ou até sair por excesso).
const DURACAO_SUCESSO = 3000;
// Mais que isso na tela vira ruído; o mais antigo sai primeiro.
const MAXIMO_NA_TELA = 3;

@Injectable({ providedIn: 'root' })
export class Avisos {
  private readonly _lista = signal<Aviso[]>([]);
  readonly lista = this._lista.asReadonly();
  private proximoId = 1;

  sucesso(mensagem: string): void {
    this.mostrar('sucesso', mensagem);
  }

  // `conversa` prefixa a mensagem mesmo quando a API manda um detail (que substitui o padrão):
  // resposta que chega depois de trocar de conversa precisa dizer de qual era.
  erro(erro: unknown, padrao?: string, conversa?: string): void {
    const mensagem = mensagemErro(erro, padrao);
    this.mostrar('erro', conversa ? `${conversa}: ${mensagem}` : mensagem);
  }

  fechar(id: number): void {
    this._lista.update((l) => l.filter((a) => a.id !== id));
  }

  private mostrar(tipo: Aviso['tipo'], mensagem: string): void {
    const aviso: Aviso = { id: this.proximoId++, tipo, mensagem };
    this._lista.update((l) => [...l, aviso].slice(-MAXIMO_NA_TELA));
    if (tipo === 'sucesso') setTimeout(() => this.fechar(aviso.id), DURACAO_SUCESSO);
  }
}

// Fica no App, fora do Shell, para sobreviver à troca de página (ex.: "Agente excluído." ao voltar à lista).
// TODO(design-system): aviso flutuante (docs/pendencias.md, seção 10).
@Component({
  selector: 'app-avisos',
  imports: [NgTemplateOutlet],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './avisos.css',
  host: { class: 'avisos' },
  template: `
    <div role="status" aria-live="polite" class="avisos__regiao">
      @for (a of avisos.lista(); track a.id) {
        @if (a.tipo === 'sucesso') {
          <ng-container *ngTemplateOutlet="item; context: { $implicit: a }" />
        }
      }
    </div>
    <div role="alert" class="avisos__regiao">
      @for (a of avisos.lista(); track a.id) {
        @if (a.tipo === 'erro') {
          <ng-container *ngTemplateOutlet="item; context: { $implicit: a }" />
        }
      }
    </div>

    <ng-template #item let-a>
      <div
        class="otz-mensagem avisos__item"
        [class.otz-mensagem--sucesso]="a.tipo === 'sucesso'"
        [class.otz-mensagem--erro]="a.tipo === 'erro'"
        [attr.data-tipo]="a.tipo"
      >
        <i
          class="pi"
          [class.pi-check-circle]="a.tipo === 'sucesso'"
          [class.pi-times-circle]="a.tipo === 'erro'"
          aria-hidden="true"
        ></i>
        <p class="avisos__texto">{{ a.mensagem }}</p>
        <button
          type="button"
          class="otz-botao otz-botao--icone"
          aria-label="Fechar aviso"
          (click)="avisos.fechar(a.id)"
        >
          <i class="pi pi-times" aria-hidden="true"></i>
        </button>
      </div>
    </ng-template>
  `,
})
export class AvisosComponent {
  protected readonly avisos = inject(Avisos);
}
