import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  OnInit,
  afterNextRender,
  computed,
  inject,
  signal,
} from '@angular/core';
import { DatePipe } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ClienteDoSuporte, LinhaLog } from '../core/api';
import { StatusService } from '../core/status.service';
import { nomeDoCliente } from '../core/nome-do-cliente';
import { EquipeService } from '../equipe/equipe.service';
import { plural } from '../atendimento/indicadores/formato';
import { ComoFunciona } from '../shared/ajuda/como-funciona';
import { mensagemErro } from '../shared/erro';
import {
  FILTRO_PADRAO,
  FiltroLogs,
  ICONE_NIVEL,
  INTERVALO_LOGS_MS,
  LIMITES_LOGS,
  LogsService,
  NIVEIS_MINIMOS,
  NivelMinimo,
  PERIODOS,
  ROTULO_NIVEL,
  rotuloDaOrigem,
  TAG_NIVEL,
} from './logs.service';

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

// Spec 30: os logs do servidor desta instalação, do mais novo para o mais antigo. Dono e função "logs".
@Component({
  selector: 'app-logs-page',
  imports: [DatePipe, ComoFunciona],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './logs.page.css',
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo">Logs</h1>
        <p class="otz-cabecalho-pagina__subtitulo">
          O que o servidor registrou nos últimos {{ limites.dias }} dias, com filtro, busca e o detalhe de cada erro.
        </p>
      </div>
    </header>

    <section class="otz-card">
      <app-como-funciona chave="logs.comoFunciona" />
    </section>

    <section class="otz-card" aria-label="Filtros">
      <!-- Sem FormsModule: o ngModel poria classes ng-* fora do design system -->
      <form
        class="otz-filtros logs__filtros"
        novalidate
        aria-label="Filtros dos logs"
        (submit)="$event.preventDefault()"
      >
        <div class="otz-campo">
          <label class="otz-campo__rotulo" for="logs-nivel">Nível</label>
          <select
            class="otz-campo__controle"
            id="logs-nivel"
            name="nivel"
            (change)="mudarFiltro({ nivel: nivelDe($event) })"
          >
            @for (n of niveis; track n.valor) {
              <option [value]="n.valor" [selected]="filtro().nivel === n.valor">{{ n.rotulo }}</option>
            }
          </select>
        </div>
        <div class="otz-campo">
          <label class="otz-campo__rotulo" for="logs-origem">Origem</label>
          <select
            class="otz-campo__controle"
            id="logs-origem"
            name="origem"
            (change)="mudarFiltro({ origem: valorDe($event) })"
          >
            <!-- [selected] em cada opção: a lista chega depois do valor -->
            <option value="" [selected]="filtro().origem === ''">Todas</option>
            @for (o of opcoesDeOrigem(); track o) {
              <option [value]="o" [selected]="filtro().origem === o">{{ rotuloOrigem(o) }}</option>
            }
          </select>
        </div>
        @if (clientes().length) {
          <!-- Spec O, O6: só a equipe (a lista de clientes vem da área dela); os registros sem cliente (do sistema) aparecem em "Todos" -->
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="logs-cliente">Cliente</label>
            <select class="otz-campo__controle" id="logs-cliente" name="cliente" data-filtro="cliente" (change)="mudarFiltro({ clienteId: clienteDe($event) })">
              <option value="" [selected]="!filtro().clienteId">Todos (inclui o sistema)</option>
              @for (c of clientes(); track c.id) {
                <option [value]="c.id" [selected]="filtro().clienteId === c.id">{{ nomeDoCliente(c) }}</option>
              }
            </select>
          </div>
        }
        <div class="otz-campo">
          <label class="otz-campo__rotulo" for="logs-busca">Buscar</label>
          <input
            class="otz-campo__controle"
            id="logs-busca"
            name="busca"
            type="search"
            autocomplete="off"
            [attr.maxlength]="limites.busca"
            [value]="filtro().busca"
            (input)="mudarFiltro({ busca: valorDe($event) })"
          />
        </div>
        <div class="otz-campo logs__periodo">
          <span class="otz-campo__rotulo" id="logs-periodo-rotulo">Período</span>
          <span class="otz-segmentado" role="group" aria-labelledby="logs-periodo-rotulo" data-filtro="periodo">
            @for (p of periodos; track p.valor) {
              <button
                type="button"
                class="otz-segmentado__opcao"
                [attr.aria-pressed]="filtro().periodo === p.valor"
                [attr.data-periodo]="p.valor"
                (click)="mudarFiltro({ periodo: p.valor })"
              >
                {{ p.rotulo }}
              </button>
            }
          </span>
        </div>
        @if (filtro().periodo === 'intervalo') {
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="logs-desde">De</label>
            <input
              class="otz-campo__controle"
              id="logs-desde"
              name="desde"
              type="datetime-local"
              [value]="filtro().desde"
              (input)="mudarFiltro({ desde: valorDe($event) })"
              (change)="mudarFiltro({ desde: valorDe($event) })"
            />
          </div>
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="logs-ate">Até</label>
            <input
              class="otz-campo__controle"
              id="logs-ate"
              name="ate"
              type="datetime-local"
              [value]="filtro().ate"
              (input)="mudarFiltro({ ate: valorDe($event) })"
              (change)="mudarFiltro({ ate: valorDe($event) })"
            />
          </div>
        }
        <div class="logs__acoes-filtro">
          <!-- Spec 40, D10: os filtros valem na hora; Atualizar é só a ação manual -->
          <button
            class="otz-botao"
            type="button"
            data-acao="atualizar"
            [disabled]="carregando()"
            (click)="filtrar()"
          >
            <i class="pi pi-refresh" aria-hidden="true"></i>Atualizar
          </button>
          <button
            class="otz-botao otz-botao--secundario"
            type="button"
            data-acao="auto"
            [attr.aria-pressed]="automatico()"
            (click)="alternarAutomatico()"
          >
            <i class="pi" [class]="automatico() ? 'pi-pause' : 'pi-play'" aria-hidden="true"></i
            >Atualizar sozinho: {{ automatico() ? 'ligado' : 'desligado' }}
          </button>
        </div>
      </form>
    </section>

    <section class="otz-card" aria-labelledby="logs-titulo-resultado">
      <div class="otz-secao__cabecalho">
        <h2 class="otz-secao__titulo" id="logs-titulo-resultado" tabindex="-1">Registros</h2>
        @if (linhas().length) {
          <div class="otz-secao__contadores">
            <span class="otz-tag otz-tag--neutra">Mais novos primeiro</span>
          </div>
        }
      </div>
      @if (carregando() && !linhas().length) {
        <div class="otz-estado" aria-busy="true">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
          <p class="otz-estado__titulo">Carregando os logs</p>
          <span class="otz-esqueleto otz-esqueleto--titulo"></span>
          <span class="otz-esqueleto"></span>
          <span class="otz-esqueleto"></span>
          <span class="otz-esqueleto otz-esqueleto--bloco"></span>
        </div>
      } @else if (erro(); as mensagem) {
        <div class="otz-estado" role="alert">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/generic-system-error.svg'" alt="" />
          <p class="otz-estado__titulo">Não conseguimos carregar os logs</p>
          <p class="otz-estado__texto">{{ mensagem }}</p>
          <button class="otz-botao otz-botao--secundario" type="button" data-acao="tentar" (click)="tentarDeNovo()">
            Tentar de novo
          </button>
        </div>
      } @else if (!linhas().length) {
        <div class="otz-estado">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
          <p class="otz-estado__titulo">Nenhum registro no período.</p>
          <p class="otz-estado__texto">Mude o nível, a origem, a busca ou o período.</p>
        </div>
      } @else {
        <div class="otz-tabela-rolagem logs__rolagem">
          <table class="otz-tabela otz-tabela--compacta" aria-labelledby="logs-titulo-resultado">
            <thead>
              <tr>
                <th scope="col">Hora</th>
                <th scope="col">Nível</th>
                <th scope="col">Origem</th>
                <th scope="col">Mensagem</th>
              </tr>
            </thead>
            <tbody>
              @for (l of linhas(); track l.id) {
                <!-- Spec X, lote 4, X16: a linha inteira abre o registro (o botão da mensagem segue para quem usa o teclado); a seta diz que abre -->
                <tr class="logs__clicavel" [attr.data-nivel]="l.nivel" [attr.data-id]="l.id" (click)="alternar(l.id)">
                  <td class="logs__hora">{{ l.criado_em | date: 'dd/MM/yyyy HH:mm:ss' }}</td>
                  <td>
                    <span class="otz-tag otz-tag--pequena" [class]="tag(l.nivel)" data-nivel-tag>
                      <i class="pi" [class]="icone(l.nivel)" aria-hidden="true"></i>{{ rotulo(l.nivel) }}
                    </span>
                  </td>
                  <td class="logs__origem">
                    <span [title]="l.origem">{{ rotuloOrigem(l.origem) }}</span>
                  </td>
                  <td>
                    <button
                      type="button"
                      class="logs__linha"
                      data-acao="expandir"
                      [attr.aria-expanded]="aberta(l.id)"
                      [attr.aria-controls]="'log-detalhe-' + l.id"
                      [title]="aberta(l.id) ? 'Recolher' : 'Ver o registro inteiro'"
                      (click)="$event.stopPropagation(); alternar(l.id)"
                    >
                      <i class="pi logs__seta" [class]="aberta(l.id) ? 'pi-angle-up' : 'pi-angle-down'" aria-hidden="true" data-seta></i>{{ primeiraLinha(l.mensagem) }}
                    </button>
                  </td>
                </tr>
                @if (aberta(l.id)) {
                  <tr [attr.data-detalhe]="l.id">
                    <td colspan="4" [id]="'log-detalhe-' + l.id">
                      <div class="logs__detalhe">
                        <pre class="logs__bloco" data-bloco="mensagem">{{ l.mensagem }}</pre>
                        @if (l.traceback) {
                          <pre class="logs__bloco" data-bloco="traceback">{{ l.traceback }}</pre>
                        }
                        <div>
                          <button
                            type="button"
                            class="otz-botao otz-botao--secundario"
                            data-acao="copiar"
                            (click)="copiar(l)"
                          >
                            <i class="pi" [class]="copiado() === l.id ? 'pi-check' : 'pi-copy'" aria-hidden="true"></i
                            >{{ copiado() === l.id ? 'Copiado' : 'Copiar' }}
                          </button>
                        </div>
                        @if (erroCopia() === l.id) {
                          <p class="otz-campo__erro" role="alert">
                            <i class="pi pi-exclamation-circle" aria-hidden="true"></i>
                            Não foi possível copiar. Selecione o texto e copie com o teclado.
                          </p>
                        }
                      </div>
                    </td>
                  </tr>
                }
              }
            </tbody>
          </table>
        </div>
        <p class="otz-campo__ajuda logs__rodape" data-rodape role="status">
          Mostrando {{ plural(linhas().length, 'registro', 'registros') }}.@if (proximo() === null) { Não há mais registros no período. }
        </p>
        @if (erroMais(); as mensagem) {
          <div class="otz-mensagem otz-mensagem--erro logs__erro-mais" role="alert">
            <i class="pi pi-times-circle" aria-hidden="true"></i>
            <span>{{ mensagem }}</span>
            <button class="otz-botao otz-botao--secundario" type="button" data-acao="tentar-mais" (click)="mais()">
              Tentar de novo
            </button>
          </div>
        } @else if (proximo() !== null) {
          <div class="logs__mais">
            <button
              class="otz-botao otz-botao--secundario"
              type="button"
              data-acao="mais"
              [disabled]="carregando()"
              [attr.aria-busy]="carregando() ? 'true' : null"
              (click)="mais()"
            >
              <i class="pi" [class]="carregando() ? 'pi-spin pi-spinner' : 'pi-angle-down'" aria-hidden="true"></i
              >Carregar mais
            </button>
          </div>
        }
      }
    </section>
  `,
})
export class LogsPage implements OnInit {
  private readonly servico = inject(LogsService);
  private readonly statusService = inject(StatusService);
  private readonly equipe = inject(EquipeService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  protected readonly ilustracoes = ILUSTRACOES;
  protected readonly limites = LIMITES_LOGS;
  protected readonly niveis = NIVEIS_MINIMOS;
  protected readonly periodos = PERIODOS;

  // O que está nos campos; a busca usa o filtroAplicado, copiado no Atualizar.
  protected readonly filtro = signal<FiltroLogs>({ ...FILTRO_PADRAO });
  protected readonly filtroAplicado = signal<FiltroLogs>({ ...FILTRO_PADRAO });
  protected readonly linhas = signal<LinhaLog[]>([]);
  protected readonly proximo = signal<number | null>(null);
  protected readonly carregando = signal(false);
  // Erro da primeira página (estado de erro) e da página seguinte (as linhas ficam).
  protected readonly erro = signal<string | null>(null);
  protected readonly erroMais = signal<string | null>(null);
  protected readonly origens = signal<string[]>([]);
  protected readonly automatico = signal(false);
  private readonly abertas = signal<ReadonlySet<number>>(new Set());
  protected readonly copiado = signal<number | null>(null);
  protected readonly erroCopia = signal<number | null>(null);

  protected readonly plural = plural;
  protected readonly rotuloOrigem = rotuloDaOrigem;
  protected readonly nomeDoCliente = nomeDoCliente;
  // Spec O, O6: os clientes para o filtro "por cliente" (vazia fora da equipe: o servidor só deixa a equipe listar)
  protected readonly clientes = signal<ClienteDoSuporte[]>([]);
  private pausaDaBusca: ReturnType<typeof setTimeout> | null = null;

  protected readonly opcoesDeOrigem =computed(() => {
    const atual = this.filtro().origem;
    const todas = this.origens();
    return atual && !todas.includes(atual) ? [atual, ...todas] : todas;
  });

  // Só a resposta da busca mais recente vale (troca de filtro com uma página a caminho).
  private busca = 0;
  private temporizador: ReturnType<typeof setInterval> | null = null;
  private pausaDoCopiado: ReturnType<typeof setTimeout> | null = null;

  constructor() {
    const aoMudarVisibilidade = () => {
      this.reagendar();
      // Voltou para a aba: põe em dia sem esperar o próximo ciclo
      if (this.automatico() && !document.hidden) this.atualizarSilencioso();
    };
    document.addEventListener('visibilitychange', aoMudarVisibilidade);
    this.destroyRef.onDestroy(() => {
      document.removeEventListener('visibilitychange', aoMudarVisibilidade);
      this.parar();
      if (this.pausaDaBusca !== null) clearTimeout(this.pausaDaBusca);
      if (this.pausaDoCopiado !== null) clearTimeout(this.pausaDoCopiado);
    });
  }

  ngOnInit(): void {
    this.servico
      .origens()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        // A lista é só um atalho do filtro: se falhar, o filtro segue com "Todas"
        next: (r) => this.origens.set(Array.isArray(r?.itens) ? r.itens : []),
        error: () => this.origens.set([]),
      });
    // O filtro por cliente é da equipe com a chave do suporte; sem ela (ou sem permissão) o campo nem aparece
    if (this.statusService.status()?.recursos?.suporte === true) {
      this.equipe
        .clientesDoSuporte()
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe({ next: (lista) => this.clientes.set(Array.isArray(lista) ? lista : []), error: () => this.clientes.set([]) });
    }
    this.filtrar();
  }

  protected clienteDe(evento: Event): number | null {
    const id = Number(this.valorDe(evento));
    return Number.isSafeInteger(id) && id > 0 ? id : null;
  }

  protected tag(nivel: string): string {
    return Object.hasOwn(TAG_NIVEL, nivel) ? TAG_NIVEL[nivel as keyof typeof TAG_NIVEL] : 'otz-tag--neutra';
  }

  protected icone(nivel: string): string {
    return Object.hasOwn(ICONE_NIVEL, nivel) ? ICONE_NIVEL[nivel as keyof typeof ICONE_NIVEL] : 'pi-info-circle';
  }

  protected rotulo(nivel: string): string {
    return Object.hasOwn(ROTULO_NIVEL, nivel) ? ROTULO_NIVEL[nivel as keyof typeof ROTULO_NIVEL] : nivel;
  }

  protected primeiraLinha(mensagem: string): string {
    return mensagem.split('\n', 1)[0];
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement | HTMLSelectElement).value ?? '';
  }

  protected nivelDe(evento: Event): NivelMinimo {
    const valor = this.valorDe(evento);
    return this.niveis.some((n) => n.valor === valor) ? (valor as NivelMinimo) : 'INFO';
  }

  // Spec 40, D10: select, período e datas aplicam na hora; o texto da busca espera 300 ms sem digitar.
  protected mudarFiltro(parte: Partial<FiltroLogs>): void {
    const antes = this.filtro();
    const novo = { ...antes, ...parte };
    if (JSON.stringify(novo) === JSON.stringify(antes)) return;
    this.filtro.set(novo);
    if (this.pausaDaBusca !== null) clearTimeout(this.pausaDaBusca);
    this.pausaDaBusca = null;
    // De/Até só valem no período "intervalo"
    if (novo.periodo !== 'intervalo' && ('desde' in parte || 'ate' in parte)) return;
    if ('busca' in parte) {
      this.pausaDaBusca = setTimeout(() => {
        this.pausaDaBusca = null;
        this.filtrar();
      }, 300);
      return;
    }
    this.filtrar();
  }

  protected filtrar(): void {
    this.filtroAplicado.set({ ...this.filtro() });
    this.linhas.set([]);
    this.proximo.set(null);
    this.abertas.set(new Set());
    this.buscar(null);
  }

  protected tentarDeNovo(): void {
    this.filtrar();
    // O botão some com o carregando: o foco vai para o título da região.
    this.focar('#logs-titulo-resultado');
  }

  // A página seguinte da busca exibida (o mesmo antes_de também no Tentar de novo do erro).
  protected mais(): void {
    const antesDe = this.proximo();
    if (antesDe === null || this.carregando()) return;
    const tinhaErro = this.erroMais() !== null;
    this.buscar(antesDe);
    if (tinhaErro) this.focar('#logs-titulo-resultado');
  }

  private buscar(antesDe: number | null): void {
    const busca = ++this.busca;
    this.carregando.set(true);
    this.erro.set(null);
    this.erroMais.set(null);
    this.servico
      .pagina(this.filtroAplicado(), antesDe)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (p) => {
          if (busca !== this.busca) return;
          this.linhas.update((l) => [...l, ...(Array.isArray(p?.itens) ? p.itens : [])]);
          const proximo = typeof p?.proximo === 'number' ? p.proximo : null;
          this.proximo.set(proximo);
          this.carregando.set(false);
          // O botão desabilitado durante a carga perdeu o foco; na última página ele some.
          if (antesDe !== null) {
            this.focar(proximo === null ? '#logs-titulo-resultado' : '[data-acao="mais"]');
          }
        },
        error: (e: unknown) => {
          if (busca !== this.busca) return;
          const mensagem = mensagemErro(e, 'Não foi possível carregar os logs.');
          if (antesDe === null) this.erro.set(mensagem);
          else this.erroMais.set(mensagem);
          this.carregando.set(false);
          if (antesDe !== null) this.focar('[data-acao="tentar-mais"]');
        },
      });
  }

  // --- Linha expandida e Copiar ---

  protected aberta(id: number): boolean {
    return this.abertas().has(id);
  }

  protected alternar(id: number): void {
    this.abertas.update((a) => {
      const nova = new Set(a);
      if (!nova.delete(id)) nova.add(id);
      return nova;
    });
  }

  protected copiar(l: LinhaLog): void {
    const texto = [`${l.criado_em} ${l.nivel} ${l.origem}`, l.mensagem, l.traceback ?? '']
      .filter(Boolean)
      .join('\n');
    this.erroCopia.set(null);
    const clipboard = typeof navigator === 'undefined' ? undefined : navigator.clipboard;
    if (!clipboard) {
      this.erroCopia.set(l.id);
      return;
    }
    clipboard.writeText(texto).then(
      () => {
        if (this.destroyRef.destroyed) return;
        this.copiado.set(l.id);
        if (this.pausaDoCopiado !== null) clearTimeout(this.pausaDoCopiado);
        this.pausaDoCopiado = setTimeout(() => this.copiado.set(null), 2000);
      },
      () => {
        if (!this.destroyRef.destroyed) this.erroCopia.set(l.id);
      },
    );
  }

  // --- Atualizar sozinho: a cada 10 s, parado com a aba oculta ---

  protected alternarAutomatico(): void {
    this.automatico.update((a) => !a);
    this.reagendar();
  }

  private parar(): void {
    if (this.temporizador !== null) clearInterval(this.temporizador);
    this.temporizador = null;
  }

  private reagendar(): void {
    this.parar();
    if (!this.automatico() || document.hidden) return;
    this.temporizador = setInterval(() => this.atualizarSilencioso(), INTERVALO_LOGS_MS);
  }

  // Traz só o começo da lista e põe na frente o que é novo: o que já foi carregado, aberto ou rolado fica.
  private atualizarSilencioso(): void {
    if (this.carregando() || document.hidden) return;
    const busca = this.busca;
    this.servico
      .pagina(this.filtroAplicado(), null, LIMITES_LOGS.pagina, true)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (p) => {
          if (busca !== this.busca || this.carregando()) return;
          const itens = Array.isArray(p?.itens) ? p.itens : [];
          const atuais = this.linhas();
          const maior = atuais.length ? atuais[0].id : 0;
          const novos = itens.filter((i) => i.id > maior);
          // Mais novos do que cabe numa página: há um buraco, recomeça do topo
          if (!atuais.length || novos.length === itens.length) {
            this.linhas.set(itens);
            this.proximo.set(typeof p?.proximo === 'number' ? p.proximo : null);
          } else if (novos.length) {
            this.linhas.set([...novos, ...atuais]);
          }
          this.erro.set(null);
        },
        // Falha do ciclo automático: mantém o que está na tela; o próximo ciclo tenta de novo
        error: () => undefined,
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
