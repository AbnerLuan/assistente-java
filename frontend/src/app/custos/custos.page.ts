import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { CustoDoDia } from '../core/api';
import { EuService } from '../core/eu.service';
import { formatarBrl, formatarInteiro, formatarUsd, lerUsd } from '../shared/moeda';
import { nomeDoChat } from '../shared/telefone';
import { COTACAO_USD_BRL_PADRAO } from '../shared/ajuda/textos';
import { AgentesService } from '../agentes/agentes.service';
import { CustosService, PERIODOS_CUSTOS } from './custos.service';
import { AjudaImports, ChaveAjuda } from '../shared/ajuda';

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

// "2026-10-12" -> "12/10", sem passar por Date (que leria como UTC e poderia trocar o dia).
function diaCurto(dia: string): string {
  const [, mes, d] = dia.split('-');
  return `${d}/${mes}`;
}

const CHAVE_COTACAO = 'assistente.cotacao_usd_brl';

function lerCotacao(): number {
  try {
    const v = Number(localStorage.getItem(CHAVE_COTACAO));
    return Number.isFinite(v) && v > 0 ? v : COTACAO_USD_BRL_PADRAO;
  } catch {
    return COTACAO_USD_BRL_PADRAO;
  }
}

// Spec 24b: design system. Destaques em otz-kpi e tabelas em otz-tabela-rolagem.
// TODO(design-system): gráfico de barras (docs/pendencias.md, seção 10). "Por dia" fica em barras
// simples com tokens; os valores de cada dia vão em texto para o leitor de tela.
@Component({
  selector: 'app-custos-page',
  imports: [RouterLink, AjudaImports],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './custos.page.css',
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo" id="titulo-custos" tabindex="-1">Custos</h1>
        <p class="otz-cabecalho-pagina__subtitulo">
          Gasto com a API da Anthropic (respostas, memória e buscas na web), em dólar, pelo preço de
          tabela.
        </p>
      </div>
    </header>

    <section class="otz-card">
      <app-como-funciona chave="custos.comoFunciona" />
    </section>

    <section class="otz-card" aria-label="Período e cotação">
      <div class="otz-filtros">
        <div class="otz-campo">
          <span class="otz-campo__rotulo" id="custos-periodo">Período</span>
          <div class="otz-segmentado" role="group" aria-labelledby="custos-periodo">
            @for (p of periodos; track p) {
              <button
                class="otz-segmentado__opcao"
                type="button"
                [attr.data-periodo]="p"
                [attr.aria-pressed]="dias() === p"
                (click)="mudarPeriodo(p)"
              >
                {{ p }} dias
              </button>
            }
          </div>
        </div>
        <div class="otz-campo">
          <label class="otz-campo__rotulo" for="custos-cotacao">Cotação do dólar (R$)</label>
          <input
            class="otz-campo__controle"
            id="custos-cotacao"
            inputmode="decimal"
            autocomplete="off"
            aria-describedby="custos-cotacao-usada"
            [value]="cotacaoTexto()"
            (input)="mudarCotacao(valorDe($event))"
          />
        </div>
      </div>
      <p class="custos__nota" id="custos-cotacao-usada" data-cotacao-usada>
        Estimativa em reais, sem consulta externa: cotação usada: {{ brl(cotacao()) }}
      </p>
    </section>

    @if (servico.carregando() && !servico.custos()) {
      <section aria-label="Números de destaque" aria-busy="true">
        <div class="otz-kpi-faixa">
          @for (d of destaques(); track d.rotulo) {
            <div class="otz-kpi">
              <span class="otz-kpi__rotulo">{{ d.rotulo }}</span>
              <span class="otz-esqueleto otz-esqueleto--titulo"></span>
            </div>
          }
        </div>
      </section>
      <section class="otz-card">
        <div class="otz-estado" aria-busy="true">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
          <p class="otz-estado__titulo">Carregando custos</p>
          <span class="otz-esqueleto otz-esqueleto--titulo"></span>
          <span class="otz-esqueleto"></span>
          <span class="otz-esqueleto otz-esqueleto--bloco"></span>
        </div>
      </section>
    } @else if (servico.erro(); as mensagem) {
      <section class="otz-card">
        <div class="otz-estado" role="alert">
          <img
            class="otz-estado__ilustracao"
            [src]="ilustracoes + '/generic-system-error.svg'"
            alt=""
          />
          <p class="otz-estado__titulo">Não conseguimos carregar os custos</p>
          <p class="otz-estado__texto">{{ mensagem }}</p>
          <button class="otz-botao otz-botao--secundario" type="button" (click)="tentarDeNovo()">
            Tentar de novo
          </button>
        </div>
      </section>
    } @else if (servico.custos(); as c) {
      <!-- Um dl por cartão: o ícone de ajuda fica no cartão, fora do dt (entraria no nome do total) e do dd. -->
      <section aria-label="Números de destaque">
        <div class="otz-kpi-faixa">
          @for (d of destaques(); track d.rotulo) {
            <div class="otz-kpi custos__kpi">
              <dl class="custos__kpi-dados">
                <dt class="otz-kpi__rotulo">{{ d.rotulo }}</dt>
                <dd class="otz-kpi__valor custos__kpi-valor">{{ valor(d.valor) }}</dd>
              </dl>
              <app-ajuda [chave]="d.ajuda" class="custos__kpi-ajuda" />
            </div>
          }
        </div>
      </section>

      @if (vazio()) {
        <section class="otz-card">
          <div class="otz-estado">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
            <p class="otz-estado__titulo">Nenhum gasto nos últimos {{ dias() }} dias</p>
            <p class="otz-estado__texto">
              Os custos aparecem aqui assim que um agente responder a uma conversa autorizada.
            </p>
            @if (podeConversas()) {
              <a class="otz-botao otz-botao--secundario" routerLink="/conversas">Ver conversas</a>
            }
          </div>
        </section>
      } @else {
        <section class="otz-card" aria-labelledby="titulo-serie">
          <div class="otz-secao__cabecalho">
            <h2 class="otz-secao__titulo" id="titulo-serie">Por dia</h2>
            <div class="otz-secao__contadores">
              <span class="otz-tag otz-tag--neutra">
                Últimos {{ dias() }} dias: {{ valor(c.periodo.total) }}
              </span>
            </div>
          </div>
          <p class="custos__selecionado" aria-live="polite" data-barra-selecionada>
            {{
              selecionada()
                ? selecionada()!.rotulo + ': ' + valor(selecionada()!.custo)
                : 'Toque ou foque uma barra para ver o valor do dia.'
            }}
          </p>
          <ol class="custos__barras" [attr.aria-label]="'Gasto por dia nos últimos ' + dias() + ' dias'">
            @for (b of barras(); track b.dia) {
              <li
                class="custos__dia"
                tabindex="0"
                [attr.data-dia]="b.dia"
                [title]="b.rotulo + ': ' + usd(b.custo)"
                (focus)="selecionar(b.dia)"
                (click)="selecionar(b.dia)"
                (mouseenter)="selecionar(b.dia)"
              >
                <span
                  class="custos__barra"
                  [class.custos__barra--vazia]="b.custo <= 0"
                  [style.height]="b.altura"
                  aria-hidden="true"
                ></span>
                <span class="otz-sr-only">{{ b.rotulo }}: {{ usd(b.custo) }}</span>
              </li>
            }
          </ol>
          <div class="custos__eixo" aria-hidden="true">
            <span>{{ rotuloInicio() }}</span>
            <span>{{ rotuloFim() }}</span>
          </div>
        </section>

        <section class="otz-card" aria-labelledby="titulo-conversas">
          <div class="otz-secao__cabecalho">
            <h2 class="otz-secao__titulo" id="titulo-conversas">Por conversa</h2>
          </div>
          <div class="otz-tabela-rolagem custos__rolagem">
            <table class="otz-tabela" aria-labelledby="titulo-conversas">
              <thead>
                <tr>
                  <th scope="col">Conversa</th>
                  <th scope="col" class="otz-num">Hoje</th>
                  <th scope="col" class="otz-num">Este mês</th>
                  <th scope="col" class="otz-num">{{ dias() }} dias</th>
                  <th scope="col" class="otz-num">Limite diário</th>
                </tr>
              </thead>
              <tbody>
                @for (l of c.por_conversa; track (l.conversa_id ?? 'apagada') + ':' + l.jid) {
                  <tr>
                    <td class="custos__celula-conversa">
                      <div class="custos__conversa">
                      @if (l.apagada) {
                        <em class="custos__ausente">Conversa apagada</em>
                      } @else {
                        <!-- Spec 37, D14: sem a função de Conversas, o nome fica sem link -->
                        @if (podeConversas()) {
                          <a class="custos__link" [routerLink]="['/conversas', l.conversa_id]">
                            {{ nome(l.jid, l.apelido) }}
                          </a>
                        } @else {
                          <span>{{ nome(l.jid, l.apelido) }}</span>
                        }
                        <details class="custos__tecnico">
                          <summary>Detalhes técnicos</summary>
                          <code class="custos__token">{{ l.jid }}</code>
                        </details>
                      }
                      </div>
                    </td>
                    <td class="otz-num">{{ usd(l.hoje) }}</td>
                    <td class="otz-num">{{ usd(l.mes) }}</td>
                    <td class="otz-num">{{ usd(l.periodo) }}</td>
                    <td class="otz-num">
                      @if (l.limite_diario_usd === null) {
                        <em class="custos__ausente">Sem limite</em>
                      } @else {
                        {{ usd(l.limite_diario_usd) }}
                      }
                    </td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        </section>

        <!-- Um abaixo do outro: lado a lado, as sete colunas de Por modelo não cabem a 1440 px. -->
        <section class="otz-card" aria-labelledby="titulo-agentes">
          <div class="otz-secao__cabecalho">
            <h2 class="otz-secao__titulo" id="titulo-agentes">Por agente</h2>
          </div>
          <div class="otz-tabela-rolagem custos__rolagem">
            <table class="otz-tabela" aria-labelledby="titulo-agentes">
              <thead>
                <tr>
                  <th scope="col">Agente</th>
                  <th scope="col" class="otz-num">{{ dias() }} dias</th>
                </tr>
              </thead>
              <tbody>
                @for (a of c.por_agente; track a.agente_id) {
                  <tr>
                    <td class="custos__celula-nome">
                      @if (a.nome !== null) {
                        @if (podeAgentes()) {
                          <a class="custos__link" [routerLink]="['/agentes', a.agente_id]">
                            {{ a.nome }}
                          </a>
                        } @else {
                          <span>{{ a.nome }}</span>
                        }
                      } @else {
                        <em class="custos__ausente">
                          {{ a.agente_id === null ? 'Sem agente' : 'Agente apagado' }}
                        </em>
                      }
                    </td>
                    <td class="otz-num">{{ usd(a.periodo) }}</td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        </section>

        <section class="otz-card" aria-labelledby="titulo-modelos">
          <div class="otz-secao__cabecalho">
            <span class="custos__rotulo">
              <h2 class="otz-secao__titulo" id="titulo-modelos">Por modelo</h2>
              <app-ajuda chave="custos.porModelo" />
            </span>
            <div class="otz-secao__acoes custos__cache">
              <app-ajuda chave="custos.cache" [comRotulo]="true" />
            </div>
          </div>
          <div class="otz-tabela-rolagem custos__rolagem">
            <table class="otz-tabela" aria-labelledby="titulo-modelos">
              <thead>
                <tr>
                  <th scope="col">Modelo</th>
                  <th scope="col" class="otz-num">{{ dias() }} dias</th>
                  <th scope="col" class="otz-num">Entrada</th>
                  <th scope="col" class="otz-num">Saída</th>
                  <th scope="col" class="otz-num">Cache lido</th>
                  <th scope="col" class="otz-num">Cache gravado</th>
                  <th scope="col" class="otz-num">Buscas</th>
                </tr>
              </thead>
              <tbody>
                @for (m of c.por_modelo; track m.modelo) {
                  <tr>
                    <td class="custos__celula-modelo">
                      {{ nomeModelo(m.modelo) }}
                      @if (nomeModelo(m.modelo) !== m.modelo) {
                        <span class="otz-sr-only">({{ m.modelo }})</span>
                      }
                    </td>
                    <td class="otz-num">{{ usd(m.periodo) }}</td>
                    <td class="otz-num">{{ inteiro(m.tokens_entrada) }}</td>
                    <td class="otz-num">{{ inteiro(m.tokens_saida) }}</td>
                    <td class="otz-num">{{ inteiro(m.tokens_cache_lido) }}</td>
                    <td class="otz-num">{{ inteiro(m.tokens_cache_gravado) }}</td>
                    <td class="otz-num">{{ inteiro(m.buscas_web) }}</td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
          <p class="custos__nota">Tokens somados no período.</p>
        </section>
      }
    }
  `,
})
export class CustosPage {
  protected readonly servico = inject(CustosService);
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly euService = inject(EuService);
  protected readonly podeConversas = computed(() => this.euService.pode('conversas'));
  protected readonly podeAgentes = computed(() => this.euService.pode('agentes'));
  protected readonly ilustracoes = ILUSTRACOES;
  protected readonly dias = this.servico.dias;
  protected readonly periodos = PERIODOS_CUSTOS;
  protected readonly usd = formatarUsd;
  protected readonly brl = formatarBrl;
  protected readonly nome = nomeDoChat;
  private readonly destroyRef = inject(DestroyRef);

  // Spec 40, D8: cotação fixa do painel (guardada neste navegador); o padrão vem de textos.ts
  protected readonly cotacao = signal(lerCotacao());
  protected readonly cotacaoTexto = signal(String(lerCotacao()).replace('.', ','));
  protected readonly selecionadaDia = signal<string | null>(null);
  private readonly nomesModelo = signal(new Map<string, string>());

  // "US$ 1,00 (≈ R$ 5,50)"
  protected valor(usd: number | null | undefined): string {
    const dolar = formatarUsd(usd);
    return typeof usd === 'number' ? `${dolar} (≈ ${formatarBrl(usd * this.cotacao())})` : dolar;
  }

  protected nomeModelo(id: string): string {
    return this.nomesModelo().get(id) ?? id;
  }

  protected mudarPeriodo(dias: number): void {
    if (dias === this.dias()) return;
    this.selecionadaDia.set(null);
    this.servico.carregar(dias);
  }

  protected mudarCotacao(texto: string): void {
    this.cotacaoTexto.set(texto);
    const v = lerUsd(texto);
    if (v === null || v <= 0) return;
    this.cotacao.set(v);
    try {
      localStorage.setItem(CHAVE_COTACAO, String(v));
    } catch {
      // Sem armazenamento (modo privado): a cotação vale só nesta tela.
    }
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  protected selecionar(dia: string): void {
    this.selecionadaDia.set(dia);
  }

  protected readonly inteiro = formatarInteiro;

  protected readonly destaques = computed(() => {
    const c = this.servico.custos();
    return [
      { rotulo: 'Hoje', valor: c?.hoje, ajuda: 'custos.hoje' satisfies ChaveAjuda },
      { rotulo: 'Últimos 7 dias', valor: c?.ultimos_7_dias, ajuda: 'custos.semana' satisfies ChaveAjuda },
      { rotulo: 'Este mês', valor: c?.mes_atual, ajuda: 'custos.mes' satisfies ChaveAjuda },
    ];
  });

  protected readonly vazio = computed(() => {
    const c = this.servico.custos();
    return !c || (!c.periodo.total && !c.por_conversa.length);
  });

  // Altura relativa ao dia mais caro; um dia com gasto, por menor que seja, fica visível.
  protected readonly barras = computed(() => {
    const dias: CustoDoDia[] = this.servico.custos()?.por_dia ?? [];
    const maior = Math.max(0, ...dias.map((d) => d.custo));
    return dias.map((d) => ({
      dia: d.dia,
      custo: d.custo,
      rotulo: diaCurto(d.dia),
      altura: d.custo > 0 && maior > 0 ? `max(0.125rem, ${(d.custo / maior) * 100}%)` : null,
    }));
  });

  protected readonly selecionada = computed(() => this.barras().find((b) => b.dia === this.selecionadaDia()) ?? null);

  protected readonly rotuloInicio = computed(() => this.barras()[0]?.rotulo ?? '');
  protected readonly rotuloFim = computed(() => this.barras().at(-1)?.rotulo ?? '');

  constructor() {
    this.servico.carregar();
    // Só para o nome do modelo; sem a lista (ou sem a função de Agentes) aparece o id
    inject(AgentesService)
      .opcoes()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (o) => this.nomesModelo.set(new Map(o.modelos.map((m) => [m.id, m.nome]))),
        error: () => undefined,
      });
  }

  protected tentarDeNovo(): void {
    this.servico.carregar();
    // O botão some durante a carga: o foco vai para o título da página.
    afterNextRender(
      { write: () => this.host.nativeElement.querySelector<HTMLElement>('#titulo-custos')?.focus() },
      { injector: this.injector },
    );
  }
}
