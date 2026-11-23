import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { DatePipe } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable, Subscription } from 'rxjs';
import { Fato } from '../../core/api';
import { EuService } from '../../core/eu.service';
import { Ajuda } from '../../shared/ajuda/ajuda';
import { ConversasService, idDaRota } from '../conversas.service';
import { Avisos } from '../../shared/avisos';
import { Confirmacao, PerguntaConfirmacao } from '../../shared/confirmacao';
import { mensagemErro } from '../../shared/erro';
import { ComAlteracoesPendentes } from '../../shared/alteracoes-pendentes.guard';

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

@Component({
  selector: 'app-fatos-tab',
  imports: [DatePipe, Ajuda],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './fatos.tab.css',
  host: { '(window:beforeunload)': 'avisarAoFecharAba($event)' },
  template: `
    <section class="otz-card" aria-labelledby="fatos-titulo">
      <div class="otz-secao__cabecalho">
        <h3 class="otz-secao__titulo" id="fatos-titulo" tabindex="-1">Fatos</h3>
        @if (!carregando() && !erro() && fatos().length) {
          <div class="otz-secao__contadores">
            <span class="otz-tag otz-tag--neutra">{{ contagem() }}</span>
          </div>
        }
      </div>

      @if (!podeEditar()) {
        <!-- Spec 13: só ver, sem adicionar nem apagar -->
        <p class="fatos__so-leitura"><app-ajuda chave="acesso.soLeitura" [comRotulo]="true" /></p>
      } @else {
        <form class="fatos__form" (submit)="$event.preventDefault(); adicionar()">
          <div class="otz-campo fatos__campo">
            <label class="otz-campo__rotulo" for="novo-fato">Novo fato</label>
            <input
              class="otz-campo__controle"
              id="novo-fato"
              maxlength="500"
              autocomplete="off"
              placeholder="Ex.: prefere respostas curtas"
              [value]="texto()"
              (input)="texto.set(valorDe($event))"
            />
          </div>
          <button
            class="otz-botao"
            id="fatos-adicionar"
            type="submit"
            [disabled]="salvando() || !texto().trim()"
          >
            @if (salvando()) {
              <i class="pi pi-spin pi-spinner" aria-hidden="true"></i>Adicionando…
            } @else {
              <i class="pi pi-plus" aria-hidden="true"></i>Adicionar
            }
          </button>
        </form>
      }

      @if (carregando()) {
        <div class="otz-estado" aria-busy="true">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
          <p class="otz-estado__titulo">Carregando fatos</p>
          <span class="otz-esqueleto"></span>
          <span class="otz-esqueleto"></span>
        </div>
      } @else if (erro(); as mensagem) {
        <div class="otz-estado" role="alert">
          <img
            class="otz-estado__ilustracao"
            [src]="ilustracoes + '/generic-system-error.svg'"
            alt=""
          />
          <p class="otz-estado__titulo">Não conseguimos carregar os fatos</p>
          <p class="otz-estado__texto">{{ mensagem }}</p>
          <button class="otz-botao otz-botao--secundario" type="button" (click)="tentarDeNovo()">
            Tentar de novo
          </button>
        </div>
      } @else if (!fatos().length) {
        <div class="otz-estado">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
          <p class="otz-estado__titulo">Nenhum fato guardado para esta conversa</p>
          <p class="otz-estado__texto">
            Escreva um acima; o assistente também guarda os que perceber nas conversas.
          </p>
          @if (podeEditar()) {
            <button class="otz-botao otz-botao--secundario" type="button" (click)="focarCampo()">
              Adicionar fato
            </button>
          }
        </div>
      } @else {
        <div class="otz-tabela-rolagem fatos__rolagem">
          <table class="otz-tabela" aria-labelledby="fatos-titulo">
            <thead>
              <tr>
                <th scope="col">Fato</th>
                <th scope="col">Origem</th>
                <th scope="col">Criado em</th>
                @if (podeEditar()) {
                  <th scope="col"><span class="otz-sr-only">Ações</span></th>
                }
              </tr>
            </thead>
            <tbody>
              @for (f of fatos(); track f.id) {
                <tr [attr.data-fato]="f.id">
                  <td class="fatos__texto">{{ f.texto }}</td>
                  <td>
                    <span class="otz-tag otz-tag--neutra otz-tag--pequena">
                      {{ f.origem === 'auto' ? 'Automático' : 'Manual' }}
                    </span>
                  </td>
                  <td class="otz-num fatos__quando">{{ f.criado_em | date: 'dd/MM/yyyy HH:mm' }}</td>
                  @if (podeEditar()) {
                    <td class="fatos__acoes">
                      <button
                        class="otz-botao otz-botao--secundario"
                        type="button"
                        [attr.aria-label]="'Apagar fato: ' + f.texto"
                        [disabled]="removendo() === f.id"
                        (click)="remover(f)"
                      >
                        <i class="pi pi-trash" aria-hidden="true"></i>Apagar
                      </button>
                    </td>
                  }
                </tr>
              }
            </tbody>
          </table>
        </div>
      }
    </section>
  `,
})
export class FatosTab implements ComAlteracoesPendentes {
  private readonly servico = inject(ConversasService);
  private readonly confirmacao = inject(Confirmacao);
  private readonly avisos = inject(Avisos);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  // Parâmetro :id da rota (conversa.id); nas abas, herdado da rota pai.
  readonly id = input.required<number, unknown>({ transform: idDaRota });

  private readonly euService = inject(EuService);
  protected readonly podeEditar = computed(() => this.euService.podeEditar('conversas'));

  protected readonly ilustracoes = ILUSTRACOES;
  protected readonly fatos = signal<Fato[]>([]);
  protected readonly carregando = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly texto = signal('');
  protected readonly salvando = signal(false);
  protected readonly removendo = signal<number | null>(null);

  protected readonly contagem = computed(() => {
    const n = this.fatos().length;
    return n === 1 ? '1 fato' : `${n} fatos`;
  });

  // Spec 37, D3: o fato digitado e ainda não adicionado.
  alteracoesPendentes(): boolean {
    return this.podeEditar() && this.texto().trim() !== '';
  }

  perguntarDescarte(pergunta: PerguntaConfirmacao): Observable<boolean> {
    return this.confirmacao.perguntar(pergunta);
  }

  protected avisarAoFecharAba(evento: BeforeUnloadEvent): void {
    if (this.alteracoesPendentes()) evento.preventDefault();
  }

  private carga?: Subscription;
  private dialogo?: Subscription;
  // Cada troca de conversa (e a destruição do componente) abre uma nova visita. Comparar só o
  // id não basta: o usuário pode sair de A e voltar para A antes de a resposta chegar.
  private visita = 0;

  constructor() {
    effect(() => {
      this.id();
      untracked(() => {
        this.visita++;
        // O texto digitado era para a conversa anterior, e o diálogo aberto também.
        this.dialogo?.unsubscribe();
        this.texto.set('');
        this.salvando.set(false);
        this.removendo.set(null);
        this.carregar();
      });
    });
    this.destroyRef.onDestroy(() => {
      this.visita++;
      this.carga?.unsubscribe();
    });
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  protected carregar(): void {
    const conversaId = this.id();
    this.carga?.unsubscribe();
    this.carregando.set(true);
    this.erro.set(null);
    this.fatos.set([]);
    this.carga = this.servico
      .fatos(conversaId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (f) => {
          this.fatos.set(f);
          this.carregando.set(false);
        },
        error: (e: unknown) => {
          this.carregando.set(false);
          this.erro.set(mensagemErro(e, 'Não foi possível carregar os fatos.'));
        },
      });
  }

  protected tentarDeNovo(): void {
    this.carregar();
    // O botão some durante a carga: o foco vai para o título do cartão.
    this.focar('#fatos-titulo');
  }

  protected focarCampo(): void {
    this.host.nativeElement.querySelector<HTMLInputElement>('#novo-fato')?.focus();
  }

  protected adicionar(): void {
    const conversaId = this.id();
    const visita = this.visita;
    const enviado = this.texto();
    const texto = enviado.trim();
    if (!texto || this.salvando()) return;
    this.salvando.set(true);
    this.servico.adicionarFato(conversaId, texto).subscribe({
      next: (f) => {
        this.avisos.sucesso(this.naConversa(conversaId, 'Fato adicionado.'));
        if (visita === this.visita) {
          this.salvando.set(false);
          // O usuário pode ter começado outro fato enquanto este era salvo.
          if (this.texto() === enviado) this.texto.set('');
          // O Adicionar ficou desabilitado durante o envio: o foco volta ao campo.
          this.focar('#novo-fato', true);
        }
        // Voltou para a mesma conversa: a nova carga pode já ter trazido este fato.
        if (this.mostrando(conversaId) && !this.carregando() && !this.erro()) {
          this.fatos.update((l) => (l.some((x) => x.id === f.id) ? l : [...l, f]));
        }
      },
      error: (e: unknown) => {
        this.avisos.erro(e, 'Não foi possível adicionar o fato.', this.outraConversa(conversaId));
        if (visita === this.visita) {
          this.salvando.set(false);
          this.focar('#novo-fato', true);
        }
      },
    });
  }

  protected remover(fato: Fato): void {
    const conversaId = this.id();
    const visita = this.visita;
    this.dialogo?.unsubscribe();
    this.dialogo = this.confirmacao
      .perguntar({
        titulo: 'Apagar fato',
        mensagem: `Apagar "${fato.texto}"? O assistente deixa de levar isso em conta.`,
        confirmar: 'Apagar',
        perigo: true,
      })
      // Ao sair da tela com o diálogo aberto, ele sai junto.
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((ok) => {
        if (!ok || visita !== this.visita) return;
        this.removendo.set(fato.id);
        this.servico.removerFato(conversaId, fato.id).subscribe({
          next: () => {
            this.avisos.sucesso(this.naConversa(conversaId, 'Fato apagado.'));
            if (visita === this.visita) this.removendo.set(null);
            if (this.mostrando(conversaId)) {
              this.fatos.update((l) => l.filter((f) => f.id !== fato.id));
            }
            // A linha (e o botão que tinha o foco) sumiu: o foco vai para o título do cartão.
            if (visita === this.visita) this.focar('#fatos-titulo', true);
          },
          error: (e: unknown) => {
            this.avisos.erro(e, 'Não foi possível apagar o fato.', this.outraConversa(conversaId));
            if (visita !== this.visita) return;
            this.removendo.set(null);
            this.focar(`[data-fato="${fato.id}"] .fatos__acoes button`, true, '#fatos-titulo');
          },
        });
      });
  }

  // A lista na tela é desta conversa (na mesma visita ou numa nova visita a ela).
  private mostrando(conversaId: number): boolean {
    return !this.destroyRef.destroyed && Object.is(conversaId, this.id());
  }

  // Resposta que chega depois de trocar de conversa só avisa, dizendo de qual era.
  private naConversa(conversaId: number, mensagem: string): string {
    const outra = this.outraConversa(conversaId);
    return outra ? `${outra}: ${mensagem}` : mensagem;
  }

  private outraConversa(conversaId: number): string | undefined {
    return this.mostrando(conversaId) ? undefined : this.servico.rotulo(conversaId);
  }

  // Foco depois da próxima renderização. Com `soSePerdido`, só se o foco caiu no body (ou num botão
  // desabilitado). Fora da tela, nada: sem view, o afterNextRender lançaria NG0911.
  private focar(seletor: string, soSePerdido = false, reserva?: string): void {
    if (this.destroyRef.destroyed) return;
    afterNextRender(
      {
        write: () => {
          const ativo = document.activeElement;
          const perdido =
            !ativo ||
            ativo === document.body ||
            !ativo.isConnected ||
            (ativo instanceof HTMLButtonElement && ativo.disabled);
          if (soSePerdido && !perdido) return;
          const raiz = this.host.nativeElement;
          const alvo =
            raiz.querySelector<HTMLElement>(seletor) ??
            (reserva ? raiz.querySelector<HTMLElement>(reserva) : null);
          alvo?.focus();
        },
      },
      { injector: this.injector },
    );
  }
}
