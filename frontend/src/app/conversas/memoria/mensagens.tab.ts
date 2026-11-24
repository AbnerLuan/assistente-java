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
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subscription } from 'rxjs';
import { Mensagem } from '../../core/api';
import { BolhaMensagem, ItemDeBolha } from '../../atendimento/bolha/bolha-mensagem';
import { ConversasService, idDaRota } from '../conversas.service';
import { mensagemErro } from '../../shared/erro';
import { nomeDoChat } from '../../shared/telefone';
import { ItemDaConversa, LadoDaMensagem, montarLinhaDoTempo } from './linha-do-tempo';

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

const TAMANHO_PAGINA = 50;

// A Memória é do PESSOAL: os rótulos de hoje, não o vocabulário do atendimento.
const ROTULOS_DOS_LADOS: Record<LadoDaMensagem, string> = {
  contato: 'Usuário',
  ia: 'Assistente',
  atendente: 'Atendente',
};

// Spec 24b: as bolhas são as da aba Atendimento (BolhaMensagem).
@Component({
  selector: 'app-mensagens-tab',
  imports: [BolhaMensagem],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './mensagens.tab.css',
  template: `
    <section class="otz-card" aria-labelledby="mensagens-titulo">
      <div class="otz-secao__cabecalho">
        <h3 class="otz-secao__titulo" id="mensagens-titulo" tabindex="-1">Mensagens</h3>
      </div>
      @if (carregando() && !mensagens().length) {
        <div class="otz-estado" aria-busy="true">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
          <p class="otz-estado__titulo">Carregando mensagens</p>
          <span class="otz-esqueleto"></span>
          <span class="otz-esqueleto"></span>
          <span class="otz-esqueleto otz-esqueleto--bloco"></span>
        </div>
      } @else if (erro() && !mensagens().length) {
        <div class="otz-estado" role="alert">
          <img
            class="otz-estado__ilustracao"
            [src]="ilustracoes + '/generic-system-error.svg'"
            alt=""
          />
          <p class="otz-estado__titulo">Não conseguimos carregar as mensagens</p>
          <p class="otz-estado__texto">{{ erro() }}</p>
          <button class="otz-botao otz-botao--secundario" type="button" (click)="tentarDeNovo()">
            Tentar de novo
          </button>
        </div>
      } @else if (!mensagens().length) {
        <div class="otz-estado">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
          <p class="otz-estado__titulo">Nenhuma mensagem nesta conversa</p>
          <p class="otz-estado__texto">
            Elas aparecem aqui assim que alguém escrever; atualize para ver as novas.
          </p>
          <button class="otz-botao otz-botao--secundario" type="button" (click)="tentarDeNovo()">
            Atualizar
          </button>
        </div>
      } @else {
        <!-- Rolagem própria: abre no fim e, ao carregar as anteriores, não pula de lugar. -->
        <div #rolagem class="mensagens__rolagem" role="region" aria-label="Conversa" tabindex="0">
          <div class="mensagens__topo">
            @if (proximo() !== null) {
              <button
                class="otz-botao otz-botao--secundario"
                id="mensagens-carregar-mais"
                type="button"
                (click)="carregarMais()"
                [disabled]="carregando()"
              >
                @if (carregando()) {
                  <i class="pi pi-spin pi-spinner" aria-hidden="true"></i>Carregando…
                } @else {
                  <i class="pi pi-history" aria-hidden="true"></i>Carregar mais
                }
              </button>
            } @else {
              <span class="otz-tag otz-tag--neutra otz-tag--pequena">Início da conversa.</span>
            }
            @if (erro()) {
              <div class="otz-mensagem otz-mensagem--erro mensagens__erro" role="alert">
                <i class="pi pi-times-circle" aria-hidden="true"></i
                ><span>{{ erro() }} Use "Carregar mais" para tentar de novo.</span>
              </div>
            }
          </div>
          <ol class="mensagens__lista" aria-label="Mensagens">
            @for (item of itens(); track item.mensagem.id) {
              <li
                class="mensagens__item"
                [class.mensagens__item--inicio]="item.inicioDeSequencia"
                [attr.data-lado]="item.lado"
              >
                @if (item.separador) {
                  <div class="mensagens__dia">
                    <span class="otz-tag otz-tag--neutra otz-tag--pequena">{{ item.separador }}</span>
                  </div>
                }
                @if (item.autor) {
                  <span class="mensagens__autor">
                    <span class="mensagens__autor-nome">{{ item.autor }}</span>
                    @if (item.mensagem.autor_jid) {
                      <!-- Spec 40, D2: o telefone formatado distingue autores; o jid cru fica no title -->
                      <span class="mensagens__autor-jid" [title]="item.mensagem.autor_jid">{{ nomeAutor(item.mensagem.autor_jid) }}</span>
                    }
                  </span>
                }
                <app-bolha-mensagem [item]="bolha(item)" [rotulos]="rotulosDosLados" />
              </li>
            }
          </ol>
        </div>
      }
    </section>
  `,
})
export class MensagensTab {
  private readonly servico = inject(ConversasService);
  private readonly injector = inject(Injector);
  private readonly destroyRef = inject(DestroyRef);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  // Parâmetro :id da rota (conversa.id); nas abas, herdado da rota pai.
  readonly id = input.required<number, unknown>({ transform: idDaRota });

  protected readonly ilustracoes = ILUSTRACOES;
  protected readonly rotulosDosLados = ROTULOS_DOS_LADOS;
  protected readonly nomeAutor = (jid: string): string => nomeDoChat(jid);
  protected readonly mensagens = signal<Mensagem[]>([]);
  protected readonly itens = computed(() => montarLinhaDoTempo(this.mensagens()));
  protected readonly proximo = signal<number | null>(null);
  protected readonly carregando = signal(false);
  protected readonly erro = signal<string | null>(null);

  private readonly rolagem = viewChild<ElementRef<HTMLElement>>('rolagem');
  private busca?: Subscription;

  constructor() {
    effect(() => {
      this.id();
      untracked(() => this.recarregar());
    });
  }

  // A hora só vai na última bolha de uma sequência do mesmo lado, autor e dia, como antes.
  protected bolha(item: ItemDaConversa): ItemDeBolha {
    return {
      lado: item.lado,
      tipo: item.tipo,
      texto: item.texto,
      criadoEm: item.hora ? item.criadoEm : null,
    };
  }

  protected tentarDeNovo(): void {
    this.recarregar();
    // O botão some durante a carga: o foco vai para o título do cartão.
    this.focar('#mensagens-titulo');
  }

  protected recarregar(): void {
    this.mensagens.set([]);
    this.proximo.set(null);
    this.buscar(null);
  }

  protected carregarMais(): void {
    const cursor = this.proximo();
    if (cursor !== null && !this.carregando()) this.buscar(cursor);
  }

  private buscar(antesDe: number | null): void {
    const conversaId = this.id();
    // Página de outra conversa (ou de antes de recarregar) que ainda não voltou não serve mais.
    // Object.is porque o id inválido da rota é NaN, e NaN !== NaN descartaria o próprio erro.
    this.busca?.unsubscribe();
    this.carregando.set(true);
    this.erro.set(null);
    this.busca = this.servico
      .mensagens(conversaId, antesDe, TAMANHO_PAGINA)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (pagina) => {
          if (!Object.is(conversaId, this.id())) return;
          // As anteriores entram em cima: guarda a distância até o fim para a tela não pular.
          const el = this.rolagem()?.nativeElement;
          const ateOFim = el ? el.scrollHeight - el.scrollTop : 0;
          // Evita duplicar se a mesma página chegar duas vezes; a ordem fica com a linha do tempo.
          const vistos = new Set(this.mensagens().map((m) => m.id));
          this.mensagens.update((l) => [...l, ...pagina.mensagens.filter((m) => !vistos.has(m.id))]);
          this.proximo.set(pagina.proximo);
          this.carregando.set(false);
          afterNextRender(
            {
              write: () => {
                const e = this.rolagem()?.nativeElement;
                if (e) e.scrollTop = antesDe === null ? e.scrollHeight : e.scrollHeight - ateOFim;
                // O "Carregar mais" ficou desabilitado durante a carga (ou sumiu, sem mais páginas):
                // o foco volta a ele, ou à região, e não fica no body.
                if (antesDe !== null && document.activeElement === document.body) {
                  const botao = this.host.nativeElement.querySelector<HTMLElement>(
                    '#mensagens-carregar-mais',
                  );
                  (botao ?? e)?.focus();
                }
              },
            },
            { injector: this.injector },
          );
        },
        error: (e: unknown) => {
          if (!Object.is(conversaId, this.id())) return;
          this.carregando.set(false);
          this.erro.set(mensagemErro(e, 'Não foi possível carregar as mensagens.'));
        },
      });
  }

  private focar(seletor: string): void {
    if (this.destroyRef.destroyed) return;
    afterNextRender(
      { write: () => this.host.nativeElement.querySelector<HTMLElement>(seletor)?.focus() },
      { injector: this.injector },
    );
  }
}
