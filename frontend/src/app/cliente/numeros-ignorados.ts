import { HttpErrorResponse } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { AtendimentoService } from '../atendimento/atendimento.service';
import { ContatoIgnorado } from '../core/api';
import { EuService } from '../core/eu.service';
import { mensagemErro } from '../shared/erro';
import { BloqueadosDoNumero } from './bloqueados-do-numero';
import {
  contatoDaLista,
  erroDoNumero,
  mascararDigitado,
  numeroParaEnviar,
} from './mascara-do-telefone';

export const TEXTO_NUMEROS_IGNORADOS =
  'A IA não responde mensagens destes números. Use para contatos pessoais ou da sua equipe.';
export const LIMITE_POR_NUMERO = 200;
export const LIMITE_DO_APELIDO = 60;

// O erro do campo "contato" (422 no formato do corpo): a mensagem do servidor sem o nome técnico do campo.
function erroDoServidor(e: unknown): string {
  if (e instanceof HttpErrorResponse && e.status === 422 && Array.isArray(e.error?.detail)) {
    const item = (e.error.detail as { loc?: unknown[]; msg?: unknown }[]).find(
      (d) => Array.isArray(d.loc) && (d.loc[1] === 'contato' || d.loc[1] === 'apelido'),
    );
    if (item && typeof item.msg === 'string') return item.msg;
  }
  return mensagemErro(e, 'Não foi possível adicionar o número. Tente de novo.');
}

// A tela "IA não responde" (spec G, G3; spec O, O3), de um número conectado, igual para o cliente e para a equipe, com os dois tipos de contato:
//  - "Não é cliente" (contato_ignorado): colegas, família, fornecedores. A IA não responde, a conversa fica livre para a equipe e fica fora das métricas. A lista, "Adicionar
//    número" (máscara, DDD obrigatório, Brasil por padrão) e "Remover"; grava na mesma regra que "IA responde: Não" da conversa. O cliente mexe nesta.
//  - "Pediu para não ser atendido" (bloqueio_contato): silencia a conversa e é a lista de supressão. O cliente só vê; a equipe (`equipe`) bloqueia e desbloqueia.
// É a etapa "Números ignorados" de Configurar a IA e a aba Contatos da equipe.
@Component({
  selector: 'app-numeros-ignorados',
  imports: [BloqueadosDoNumero],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './cliente.css',
  template: `
    <section class="cliente-caixa" aria-labelledby="ignorados-titulo" data-ignorados>
      <h2 class="otz-secao__titulo" id="ignorados-titulo">Não é cliente</h2>
      <p class="otz-kpi__referencia" data-ignorados-texto>{{ texto }}</p>

      @if (erroDaLista(); as e) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="ignorados">
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
        </div>
      }
      @if (carregando()) {
        <div class="otz-estado" aria-busy="true"><p class="otz-estado__texto">Carregando…</p></div>
      } @else if (!lista().length && !erroDaLista()) {
        <p class="otz-estado__texto" data-ignorados-vazio>Nenhum número na lista.</p>
      }
      <ul class="cliente-lista" aria-label="Números que a IA não responde" data-ignorados-lista>
        @for (c of lista(); track c.contato) {
          <li class="cliente-linha" data-ignorado>
            <span class="cliente-linha__topo">
              <span class="cliente-linha__nome" data-apelido>{{ c.apelido || 'Sem apelido' }}</span>
              <span class="otz-kpi__referencia" data-numero>{{ numero(c.contato) }}</span>
            </span>
            @if (podeEditar()) {
              <button
                type="button"
                class="otz-botao otz-botao--secundario cliente-alvo"
                data-remover
                [attr.aria-label]="'Remover ' + (c.apelido || numero(c.contato))"
                [disabled]="ocupado()"
                (click)="remover(c)"
              >
                Remover
              </button>
            }
          </li>
        }
      </ul>

      @if (podeEditar()) {
        @if (cheia()) {
          <p class="otz-kpi__referencia" data-ignorados-cheia>
            A lista está cheia: são no máximo {{ limite }} números por WhatsApp conectado.
          </p>
        } @else {
          <form
            class="cliente-caixa"
            (submit)="$event.preventDefault(); adicionar()"
            data-ignorados-form
            novalidate
          >
            <label class="otz-campo__rotulo" for="ignorado-apelido">Apelido (opcional)</label>
            <input
              id="ignorado-apelido"
              class="otz-campo__controle"
              autocomplete="off"
              [maxLength]="limiteApelido"
              [value]="apelido()"
              (input)="apelido.set(valorDe($event))"
            />
            <label class="otz-campo__rotulo" for="ignorado-numero">Número com DDD</label>
            <input
              id="ignorado-numero"
              class="otz-campo__controle"
              type="tel"
              inputmode="tel"
              autocomplete="off"
              placeholder="(11) 99999-8888"
              [value]="numeroDigitado()"
              [attr.aria-invalid]="erroDoCampo() ? 'true' : null"
              [attr.aria-describedby]="erroDoCampo() ? 'ignorado-erro' : 'ignorado-ajuda'"
              (input)="digitar($event)"
            />
            <p class="otz-kpi__referencia" id="ignorado-ajuda">
              Brasil por padrão. Para outro país, comece com + e o código do país.
            </p>
            @if (erroDoCampo(); as e) {
              <p class="otz-campo__erro" id="ignorado-erro" role="alert" data-erro="ignorado-campo">
                <i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>{{ e }}</span>
              </p>
            }
            <button
              type="submit"
              class="otz-botao cliente-alvo"
              data-adicionar
              [disabled]="ocupado()"
            >
              Adicionar número
            </button>
          </form>
        }
      }
    </section>

    <app-bloqueados-do-numero [numeroId]="numeroId()" [equipe]="equipe()" (mudou)="mudou.emit()" />
  `,
})
export class NumerosIgnorados {
  // O número conectado de que é a lista
  readonly numeroId = input.required<number>();
  // Na equipe a tela também bloqueia e desbloqueia ("Pediu para não ser atendido"); no cliente esse tipo é só leitura
  readonly equipe = input(false);
  // Depois de mexer no bloqueio (a aba Contatos recarrega as conversas silenciadas)
  readonly mudou = output<void>();

  private readonly servico = inject(AtendimentoService);
  private readonly eu = inject(EuService);

  protected readonly texto = TEXTO_NUMEROS_IGNORADOS;
  protected readonly limite = LIMITE_POR_NUMERO;
  protected readonly limiteApelido = LIMITE_DO_APELIDO;
  protected readonly lista = signal<ContatoIgnorado[]>([]);
  protected readonly carregando = signal(true);
  protected readonly erroDaLista = signal<string | null>(null);
  protected readonly erroDoCampo = signal<string | null>(null);
  protected readonly apelido = signal('');
  protected readonly numeroDigitado = signal('');
  protected readonly ocupado = signal(false);
  protected readonly podeEditar = computed(() => this.eu.podeEditar('atendimento_bloqueios'));
  protected readonly cheia = computed(() => this.lista().length >= LIMITE_POR_NUMERO);
  protected readonly numero = contatoDaLista;

  constructor() {
    effect(() => {
      const id = this.numeroId();
      untracked(() => this.carregar(id));
    });
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  protected digitar(evento: Event): void {
    const campo = evento.target as HTMLInputElement;
    const colado = (evento as InputEvent).inputType === 'insertFromPaste';
    const mascarado = mascararDigitado(campo.value, this.numeroDigitado(), colado);
    campo.value = mascarado;
    this.numeroDigitado.set(mascarado);
    this.erroDoCampo.set(null);
  }

  private carregar(id: number): void {
    this.carregando.set(true);
    this.servico.ignorados(id).subscribe({
      next: (lista) => {
        if (id !== this.numeroId()) return;
        this.lista.set(lista);
        this.erroDaLista.set(null);
        this.carregando.set(false);
      },
      error: (e: unknown) => {
        if (id !== this.numeroId()) return;
        this.erroDaLista.set(mensagemErro(e, 'Não foi possível carregar a lista.'));
        this.carregando.set(false);
      },
    });
  }

  protected adicionar(): void {
    if (this.ocupado()) return;
    const erro = erroDoNumero(this.numeroDigitado());
    if (erro) {
      this.erroDoCampo.set(erro);
      return;
    }
    this.ocupado.set(true);
    const id = this.numeroId();
    this.servico
      .ignorar(id, numeroParaEnviar(this.numeroDigitado()), this.apelido().trim() || null)
      .subscribe({
        next: () => {
          this.ocupado.set(false);
          this.apelido.set('');
          this.numeroDigitado.set('');
          this.erroDoCampo.set(null);
          this.carregar(id);
        },
        error: (e: unknown) => {
          this.ocupado.set(false);
          this.erroDoCampo.set(erroDoServidor(e));
        },
      });
  }

  protected remover(c: ContatoIgnorado): void {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    const id = this.numeroId();
    this.servico.deixarDeIgnorar(id, c.contato).subscribe({
      next: () => {
        this.ocupado.set(false);
        this.carregar(id);
      },
      error: (e: unknown) => {
        this.ocupado.set(false);
        this.erroDaLista.set(mensagemErro(e, 'Não foi possível remover o número. Tente de novo.'));
      },
    });
  }
}
