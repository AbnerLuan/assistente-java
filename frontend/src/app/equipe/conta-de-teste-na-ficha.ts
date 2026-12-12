import { ChangeDetectionStrategy, Component, DestroyRef, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ContaDeTesteMarcada, MarcaDeContaDeTeste } from '../core/api';
import { mensagemErro } from '../shared/erro';
import { ConfirmacaoComMotivo } from './confirmacao-com-motivo';
import { EquipeService } from './equipe.service';
import { SeloContaDeTesteComponent } from './selo-conta-de-teste';

// Spec X, lote 6 (X20, DX20.3): o cartão da ficha onde a equipe marca ou tira a marca de "conta de teste", com o motivo (fica no histórico, com quem e quando). A marca tira a conta dos totais e
// dos dias de teste; nunca desliga função. Só a equipe vê este cartão.
@Component({
  selector: 'app-conta-de-teste-na-ficha',
  imports: [ConfirmacaoComMotivo, SeloContaDeTesteComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: block;
    }
    .conta-de-teste {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-sm);
    }
    .conta-de-teste p {
      margin: 0;
    }
  `,
  template: `
    <section class="otz-card conta-de-teste" aria-labelledby="ficha-conta-de-teste" data-bloco="conta-de-teste">
      <div class="otz-secao__cabecalho">
        <h2 class="otz-secao__titulo" id="ficha-conta-de-teste">Conta de teste</h2>
        @if (marcada()) {
          <app-selo-conta-de-teste />
        }
      </div>
      @if (marcada()) {
        <p data-explicacao>
          Esta conta está marcada como teste: fica fora dos totais da equipe e o período de teste não conta nem vence (sem aviso, bloqueio ou e-mail de fim de teste). Ela continua
          funcionando normalmente: WhatsApp, IA, agenda, painel, envios e relatórios.
        </p>
        @if (marca(); as m) {
          <p class="otz-campo__ajuda" data-marca>
            Marcada em {{ data(m.em) }}{{ m.por ? ' por ' + m.por : '' }}. Motivo: {{ m.motivo }}
          </p>
        }
      } @else {
        <p data-explicacao>
          Marque só contas de demonstração ou de teste da equipe. A conta marcada sai dos totais e o período de teste dela não conta nem vence, mas nada nela é desligado.
        </p>
        @if (marca(); as m) {
          <p class="otz-campo__ajuda" data-marca>Marca retirada em {{ data(m.em) }}{{ m.por ? ' por ' + m.por : '' }}. Motivo: {{ m.motivo }}</p>
        }
      }
      @if (ok()) {
        <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-ok>
          <i class="pi pi-check-circle" aria-hidden="true"></i><span>{{ ok() }}</span>
        </div>
      }
      @if (erro(); as e) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-conta-de-teste>
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
        </div>
      }
      @if (confirmando()) {
        <app-confirmacao-com-motivo
          [titulo]="marcada() ? 'Tirar a marca de conta de teste?' : 'Marcar como conta de teste?'"
          [mensagem]="marcada() ? 'A conta volta aos totais e o teste dela volta a contar e a vencer.' : 'A conta sai dos totais da equipe e o período de teste dela deixa de contar e de vencer. Nada nela é desligado.'"
          [rotulo]="marcada() ? 'Tirar a marca' : 'Marcar como conta de teste'"
          (confirmada)="confirmar($event)"
          (cancelada)="confirmando.set(false)"
        />
      } @else {
        <div>
          <button type="button" class="otz-botao otz-botao--secundario" data-alternar-conta-de-teste [disabled]="enviando()" (click)="abrir()">
            {{ marcada() ? 'Tirar a marca de conta de teste' : 'Marcar como conta de teste' }}
          </button>
        </div>
      }
    </section>
  `,
})
export class ContaDeTesteNaFicha {
  private readonly equipe = inject(EquipeService);
  private readonly destruida = inject(DestroyRef);

  readonly clienteId = input.required<number>();
  readonly contaDeTeste = input(false);
  readonly ultimaMarca = input<MarcaDeContaDeTeste | null>(null);
  readonly mudou = output<ContaDeTesteMarcada>();

  protected readonly confirmando = signal(false);
  protected readonly enviando = signal(false);
  protected readonly ok = signal('');
  protected readonly erro = signal<string | null>(null);
  // O que o servidor acabou de dizer; antes do primeiro clique vale o que a ficha trouxe
  private readonly resposta = signal<ContaDeTesteMarcada | null>(null);

  protected marcada(): boolean {
    return this.resposta()?.conta_de_teste ?? this.contaDeTeste();
  }

  protected marca(): MarcaDeContaDeTeste | null {
    const r = this.resposta();
    return r ? r.marca : this.ultimaMarca();
  }

  protected abrir(): void {
    this.ok.set('');
    this.erro.set(null);
    this.confirmando.set(true);
  }

  protected data(instante: string): string {
    const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(instante);
    return m ? `${m[3]}/${m[2]}/${m[1]}` : instante;
  }

  protected confirmar(motivo: string): void {
    this.enviando.set(true);
    const alvo = !this.marcada();
    this.equipe
      .marcarContaDeTeste(this.clienteId(), alvo, motivo)
      .pipe(takeUntilDestroyed(this.destruida))
      .subscribe({
        next: (r) => {
          this.enviando.set(false);
          this.confirmando.set(false);
          this.resposta.set(r);
          this.ok.set(r.conta_de_teste ? 'Conta marcada como teste.' : 'Marca de conta de teste retirada.');
          this.mudou.emit(r);
        },
        error: (e: unknown) => {
          this.enviando.set(false);
          this.erro.set(mensagemErro(e, 'Não foi possível salvar. Tente de novo.'));
        },
      });
  }
}
