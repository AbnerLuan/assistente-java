import { ChangeDetectionStrategy, Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { AtendimentoService } from '../atendimento/atendimento.service';
import { MemoriaDoNumero } from '../core/api';
import { EuService } from '../core/eu.service';
import { mensagemErro } from '../shared/erro';

export const TEXTO_DE_LEMBRAR =
  'Quando ligado, a IA guarda o que ajuda a atender melhor (como a pessoa prefere ser chamada, interesses, preferência de dia e horário) e usa nas próximas conversas. Nunca guarda saúde, documentos, dados financeiros, religião, orientação nem nada de menor de idade. Você vê, corrige e apaga a memória de cada contato na conversa.';

// Spec M (M2): "Lembrar dos contatos entre conversas: Sim / Não" na etapa "Como a IA responde" de Configurar a IA. Só aparece quando a chave geral da memória está ligada.
@Component({
  selector: 'app-lembrar-dos-contatos',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './cliente.css',
  template: `
    @if (estado(); as e) {
      @if (e.chave_ativa) {
        <div class="cliente-caixa" role="radiogroup" aria-labelledby="lembrar-rotulo" data-lembrar>
          <span class="otz-campo__rotulo" id="lembrar-rotulo">Lembrar dos contatos entre conversas</span>
          <div class="cliente-acoes">
            <button
              type="button"
              role="radio"
              class="otz-botao otz-botao--secundario cliente-alvo cliente-opcao"
              data-lembrar-sim
              [attr.aria-checked]="e.lembrar"
              [disabled]="ocupado() || !podeEditar()"
              (click)="definir(true)"
            >
              @if (e.lembrar) {
                <i class="pi pi-check" aria-hidden="true"></i>
              }
              Sim
            </button>
            <button
              type="button"
              role="radio"
              class="otz-botao otz-botao--secundario cliente-alvo cliente-opcao"
              data-lembrar-nao
              [attr.aria-checked]="!e.lembrar"
              [disabled]="ocupado() || !podeEditar()"
              (click)="definir(false)"
            >
              @if (!e.lembrar) {
                <i class="pi pi-check" aria-hidden="true"></i>
              }
              Não
            </button>
          </div>
          <p class="otz-kpi__referencia" data-lembrar-texto>{{ texto }}</p>
          @if (erro(); as m) {
            <p class="otz-campo__erro" role="alert" data-erro="lembrar"><i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>{{ m }}</span></p>
          }
        </div>
      }
    }
  `,
})
export class LembrarDosContatos {
  readonly numeroId = input.required<number>();

  private readonly servico = inject(AtendimentoService);
  private readonly eu = inject(EuService);

  protected readonly texto = TEXTO_DE_LEMBRAR;
  protected readonly estado = signal<MemoriaDoNumero | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly podeEditar = computed(() => this.eu.podeEditar('cliente_config'));

  constructor() {
    effect(() => {
      const id = this.numeroId();
      untracked(() => {
        this.servico.memoriaDoNumero(id).subscribe({
          next: (e) => {
            if (id === this.numeroId()) this.estado.set(e);
          },
          // Sem a rota (outro perfil, sem permissão), a opção simplesmente não aparece
          error: () => this.estado.set(null),
        });
      });
    });
  }

  protected definir(lembrar: boolean): void {
    const atual = this.estado();
    if (!atual || this.ocupado() || atual.lembrar === lembrar) return;
    this.ocupado.set(true);
    this.erro.set(null);
    this.servico.lembrarDosContatos(this.numeroId(), lembrar).subscribe({
      next: (e) => {
        this.ocupado.set(false);
        this.estado.set(e);
      },
      error: (e: unknown) => {
        this.ocupado.set(false);
        this.erro.set(mensagemErro(e, 'Não foi possível salvar. Tente de novo.'));
      },
    });
  }
}
