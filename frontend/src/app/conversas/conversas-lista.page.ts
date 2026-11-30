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
import { ActivatedRoute, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { Conversa } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { NumerosService } from '../numeros/numeros.service';
import { Avisos } from '../shared/avisos';
import { JanelaModal } from '../atendimento/dialogo/janela-modal';
import {
  ConversasService,
  FiltroConversas,
  erroAoAutorizar,
  perfilDaTela,
} from './conversas.service';
import { NovaConversaDialog } from './nova-conversa.dialog';
import { rotuloTipoDestino } from './destinos';
import { nomeDoChat } from '../shared/telefone';

// Spec 33: itens mostrados por vez; "Mostrar mais" acrescenta mais um bloco.
export const BLOCO_CONVERSAS = 100;

function normalizar(texto: string): string {
  return texto.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase();
}

// Busca por apelido, jid e telefone (o telefone é a parte numérica do jid), sem acento e sem caixa; e
// por número (instância) pelo numero_id. Pura: a lista inteira já veio do servidor.
export function filtrarConversas(lista: Conversa[], busca: string, numeroId: number | null): Conversa[] {
  const termo = normalizar(busca.trim());
  // Telefone digitado com máscara ("+55 (11) 9...") casa com os dígitos do jid
  const digitos = /^[\d\s+().-]+$/.test(termo) ? termo.replace(/\D/g, '') : '';
  return lista.filter((c) => {
    if (numeroId !== null && c.numero_id !== numeroId) return false;
    if (!termo) return true;
    return (
      normalizar(c.apelido ?? '').includes(termo) ||
      normalizar(c.jid).includes(termo) ||
      (digitos !== '' && c.jid.replace(/\D/g, '').includes(digitos))
    );
  });
}

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

// Spec 24b: design system. Detalhe e Memória abrem na coluna de detalhe (rotas filhas), como em Agentes.
// TODO(design-system): mestre-detalhe (docs/pendencias.md, seção 10).
// TODO(design-system): lista de itens com várias linhas (docs/pendencias.md, seção 10).
@Component({
  selector: 'app-conversas-lista-page',
  imports: [DatePipe, RouterLink, RouterLinkActive, RouterOutlet],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './conversas-lista.page.css',
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo" id="titulo-conversas">{{ titulo() }}</h1>
        <p class="otz-cabecalho-pagina__subtitulo">
          Conversas do WhatsApp autorizadas e pendentes. Escolha uma para ver o destino, a autorização e
          a memória.
        </p>
      </div>
      @if (podeCadastrar()) {
        <div class="otz-cabecalho-pagina__acoes">
          <button class="otz-botao" id="conversas-nova" type="button" (click)="cadastrar()">
            <i class="pi pi-plus" aria-hidden="true"></i>Nova conversa
          </button>
        </div>
      }
    </header>

    <div
      class="otz-grade conversas__grade"
      [class.conversas__grade--com-detalhe]="comDetalhe()"
      [class.conversas__grade--so-lista]="!comDetalhe() && !listaNormal()"
    >
      <section class="otz-card conversas__lista" aria-labelledby="conversas-titulo-lista">
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="conversas-titulo-lista" tabindex="-1">
            Lista de conversas
          </h2>
          @if (servico.lista().length) {
            <div class="otz-secao__contadores">
              <span class="otz-tag otz-tag--neutra" data-contagem>{{ contagem() }}</span>
            </div>
          }
        </div>

        <div
          class="otz-segmentado conversas__filtro"
          role="group"
          aria-label="Filtro de conversas"
        >
          @for (f of filtros; track f.valor) {
            <button
              class="otz-segmentado__opcao"
              type="button"
              [attr.data-filtro]="f.valor"
              [attr.aria-pressed]="servico.filtro() === f.valor"
              (click)="filtrar(f.valor)"
            >
              {{ f.rotulo }}
            </button>
          }
        </div>

        @if (servico.lista().length) {
          <div class="otz-filtros conversas__busca">
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="conversas-busca">Buscar por nome ou número</label>
              <input
                class="otz-campo__controle"
                id="conversas-busca"
                type="search"
                placeholder="Nome ou número"
                maxlength="100"
                [value]="busca()"
                (input)="mudarBusca($any($event.target).value)"
              />
            </div>
            @if (mostrarNumero()) {
              <div class="otz-campo">
                <label class="otz-campo__rotulo" for="conversas-numero">Número</label>
                <select
                  class="otz-campo__controle"
                  id="conversas-numero"
                  (change)="mudarNumero($any($event.target).value)"
                >
                  <option value="" [selected]="numeroId() === null">Todos</option>
                  @for (n of numeros.lista(); track n.id) {
                    <option [value]="'' + n.id" [selected]="numeroId() === n.id">{{ n.apelido }}</option>
                  }
                </select>
              </div>
            }
          </div>
        }

        @if (servico.carregando() && !servico.lista().length) {
          <div class="otz-estado" aria-busy="true">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
            <p class="otz-estado__titulo">Carregando conversas</p>
            <span class="otz-esqueleto otz-esqueleto--titulo"></span>
            <span class="otz-esqueleto"></span>
            <span class="otz-esqueleto"></span>
            <span class="otz-esqueleto otz-esqueleto--bloco"></span>
          </div>
        } @else if (servico.erro(); as mensagem) {
          <div class="otz-estado" role="alert">
            <img
              class="otz-estado__ilustracao"
              [src]="ilustracoes + '/generic-system-error.svg'"
              alt=""
            />
            <p class="otz-estado__titulo">Não conseguimos carregar as conversas</p>
            <p class="otz-estado__texto">{{ mensagem }}</p>
            <button class="otz-botao otz-botao--secundario" type="button" (click)="tentarDeNovo()">
              Tentar de novo
            </button>
          </div>
        } @else if (!servico.lista().length) {
          @switch (servico.filtro()) {
            @case ('pendentes') {
              <div class="otz-estado">
                <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
                <p class="otz-estado__titulo">Nenhuma conversa pendente</p>
                <p class="otz-estado__texto">
                  Quem escrever para o número sem autorização aparece aqui.
                </p>
                <button
                  class="otz-botao otz-botao--secundario"
                  type="button"
                  (click)="filtrar('todas')"
                >
                  Ver todas
                </button>
              </div>
            }
            @case ('autorizadas') {
              <div class="otz-estado">
                <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
                <p class="otz-estado__titulo">Nenhuma conversa autorizada</p>
                <p class="otz-estado__texto">
                  Autorize uma pendente para o assistente responder.
                </p>
                <button
                  class="otz-botao otz-botao--secundario"
                  type="button"
                  (click)="filtrar('pendentes')"
                >
                  Ver pendentes
                </button>
              </div>
            }
            @default {
              <div class="otz-estado">
                <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
                <p class="otz-estado__titulo">Nenhuma conversa ainda</p>
                <p class="otz-estado__texto">
                  Nenhuma conversa ainda: quando alguém escrever para o número, ela aparece aqui.
                </p>
                @if (podeCadastrar()) {
                  <button class="otz-botao" type="button" (click)="cadastrar()">
                    <i class="pi pi-plus" aria-hidden="true"></i>Nova conversa
                  </button>
                }
              </div>
            }
          }
        } @else if (!filtradas().length) {
          <div class="otz-estado" data-sem-resultado>
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
            <p class="otz-estado__titulo">Nenhuma conversa com esses filtros</p>
            <button class="otz-botao otz-botao--secundario" type="button" (click)="limparFiltros()">
              Limpar filtros
            </button>
          </div>
        } @else {
          <ul class="conversas__itens" aria-label="Conversas">
            @for (c of visiveis(); track c.id) {
              <li class="conversas__item" [attr.data-conversa]="c.id">
                <a
                  class="conversas__link"
                  [routerLink]="['/conversas', c.id]"
                  routerLinkActive="conversas__link--atual"
                  #ativo="routerLinkActive"
                  ariaCurrentWhenActive="page"
                >
                  <span class="conversas__linha">
                    <!-- Spec 40, D2: apelido, telefone ou "Grupo"; o jid cru fica em Detalhes técnicos, no detalhe. -->
                    <span class="conversas__apelido" [class.conversas__apelido--ausente]="!c.apelido">{{ nome(c) }}</span>
                    @if (c.ultima_mensagem_em) {
                      <time class="conversas__quando" [attr.datetime]="c.ultima_mensagem_em">
                        {{ c.ultima_mensagem_em | date: 'dd/MM HH:mm' }}
                      </time>
                    }
                  </span>
                  <span class="conversas__linha conversas__linha--secundaria">
                    <!-- Número (instância) por onde a conversa chega: o mesmo jid pode estar em dois. -->
                    <span class="conversas__numero" title="Número">
                      <span class="otz-sr-only">Número:</span>
                      {{ c.numero_apelido ?? '#' + c.numero_id }}
                    </span>
                  </span>
                  <span class="conversas__linha conversas__linha--secundaria">
                    <span class="conversas__tipo">
                      <i
                        class="pi"
                        [class.pi-users]="c.tipo_jid === 'grupo'"
                        [class.pi-user]="c.tipo_jid !== 'grupo'"
                        aria-hidden="true"
                      ></i
                      >{{ c.tipo_jid === 'grupo' ? 'Grupo' : 'Individual' }}
                    </span>
                    <span
                      class="conversas__destino"
                      [class.conversas__destino--ausente]="!c.destino_tipo"
                    >
                      @if (c.destino_tipo) {
                        {{ c.destino_nome ?? '#' + c.destino_id }} ({{ rotuloTipo(c.destino_tipo) }})
                      } @else {
                        Sem destino
                      }
                    </span>
                    @if (c.autorizada) {
                      <span
                        class="otz-tag otz-tag--concluido otz-tag--pequena"
                        data-autorizada="true"
                      >
                        <i class="pi pi-check-circle" aria-hidden="true"></i>Autorizada
                      </span>
                    } @else {
                      <span
                        class="otz-tag otz-tag--externo otz-tag--pequena"
                        data-autorizada="false"
                      >
                        <i class="pi pi-clock" aria-hidden="true"></i>Pendente
                      </span>
                    }
                  </span>
                </a>
                <!-- Na conversa aberta quem autoriza é o detalhe, para os dois não divergirem. -->
                @if (!c.autorizada && !ativo.isActive && podeEditar()) {
                  <div class="conversas__acoes">
                    @if (c.destino_tipo) {
                      <button
                        class="otz-botao otz-botao--secundario"
                        type="button"
                        [attr.aria-label]="'Autorizar ' + nome(c)"
                        [disabled]="autorizando() === c.id"
                        (click)="autorizar(c)"
                      >
                        <i class="pi pi-check" aria-hidden="true"></i>Autorizar
                      </button>
                    } @else {
                      <!-- Spec 37, D12: sem destino não há o que autorizar; o detalhe é onde se define -->
                      <a
                        class="otz-botao otz-botao--secundario"
                        data-definir-destino
                        [routerLink]="['/conversas', c.id]"
                        [attr.aria-label]="'Definir destino de ' + nome(c)"
                      >
                        <i class="pi pi-sitemap" aria-hidden="true"></i>Definir destino
                      </a>
                    }
                  </div>
                }
              </li>
            }
          </ul>
          @if (visiveis().length < filtradas().length) {
            <div class="conversas__mais">
              <button class="otz-botao otz-botao--secundario" type="button" data-mostrar-mais (click)="mostrarMais()">
                Mostrar mais
              </button>
            </div>
          }
        }
      </section>

      <div class="conversas__detalhe">
        <router-outlet (activate)="comDetalhe.set(true)" (deactivate)="comDetalhe.set(false)" />
        @if (!comDetalhe() && listaNormal()) {
          <section class="otz-card" aria-label="Detalhe da conversa">
            <p class="conversas__escolha">
              Escolha uma conversa na lista para ver o destino, a autorização e a memória.
            </p>
          </section>
        }
      </div>
    </div>
  `,
})
export class ConversasListaPage implements OnInit {
  protected readonly servico = inject(ConversasService);
  private readonly status = inject(StatusService);
  protected readonly numeros = inject(NumerosService);
  private readonly janelas = inject(JanelaModal);
  private readonly avisos = inject(Avisos);
  private readonly router = inject(Router);
  private readonly rota = inject(ActivatedRoute);
  private readonly euService = inject(EuService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  // Spec 13: com só ver, sem cadastrar nem autorizar
  protected readonly podeEditar = computed(() => this.euService.podeEditar('conversas'));
  // Spec 29: no ATENDIMENTO o módulo abre as conversas sozinho, e o servidor só aceita o cadastro do
  // dono. Sem perfil conhecido, também não aparece.
  protected readonly podeCadastrar = computed(
    () =>
      this.podeEditar() && perfilDaTela(this.euService.eu(), this.status.status()) === 'PESSOAL',
  );

  // Spec U5, U27 (CAU5.27.5): no ATENDIMENTO o item do menu é "Conversas (técnico)" e o título da página diz o mesmo; no PESSOAL segue "Conversas"
  protected readonly titulo = computed(() =>
    perfilDaTela(this.euService.eu(), this.status.status()) === 'ATENDIMENTO' ? 'Conversas (técnico)' : 'Conversas',
  );

  protected readonly ilustracoes = ILUSTRACOES;
  protected readonly comDetalhe = signal(false);
  // O segundo de dois cliques rápidos chega antes de o diálogo cobrir o botão.
  private dialogoAberto = false;
  protected readonly autorizando = signal<number | null>(null);
  protected readonly rotuloTipo = rotuloTipoDestino;
  protected readonly nome = (c: Conversa): string => nomeDoChat(c.jid, c.apelido);
  protected readonly filtros: { valor: FiltroConversas; rotulo: string }[] = [
    { valor: 'todas', rotulo: 'Todas' },
    { valor: 'autorizadas', rotulo: 'Autorizadas' },
    { valor: 'pendentes', rotulo: 'Pendentes' },
  ];

  // Lista com itens e sem erro: só então a coluna de detalhe mostra o "Escolha uma conversa".
  protected readonly listaNormal = computed(
    () => this.servico.lista().length > 0 && !this.servico.erro(),
  );

  // Spec 33: busca e número são do painel (a lista inteira já veio do servidor)
  protected readonly busca = signal('');
  protected readonly numeroId = signal<number | null>(null);
  private readonly limite = signal(BLOCO_CONVERSAS);
  protected readonly filtradas = computed(() =>
    filtrarConversas(this.servico.lista(), this.busca(), this.numeroId()),
  );
  protected readonly visiveis = computed(() => this.filtradas().slice(0, this.limite()));
  protected readonly mostrarNumero = computed(
    () => this.euService.pode('numeros') && this.numeros.lista().length > 1,
  );
  private readonly comFiltroLocal = computed(() => this.busca().trim() !== '' || this.numeroId() !== null);

  protected readonly contagem = computed(() => {
    const total = this.servico.lista().length;
    const n = this.filtradas().length;
    if (this.comFiltroLocal()) return `${n} de ${total} conversas`;
    return total === 1 ? '1 conversa' : `${total} conversas`;
  });

  ngOnInit(): void {
    // Spec 40, D9: o link das pendentes no topo chega com ?filtro=pendentes
    const pedido = this.rota.snapshot.queryParamMap.get('filtro');
    this.servico.carregar(pedido === 'pendentes' || pedido === 'autorizadas' ? pedido : undefined);
    // Só para o seletor de número; uma carga, sem polling. Falha silenciosa: o seletor só não aparece.
    if (this.euService.pode('numeros') && !this.numeros.lista().length) this.numeros.carregar(true);
  }

  protected filtrar(filtro: FiltroConversas): void {
    this.limite.set(BLOCO_CONVERSAS);
    this.servico.carregar(filtro);
  }

  protected mudarBusca(valor: string): void {
    this.busca.set(valor);
    this.limite.set(BLOCO_CONVERSAS);
  }

  protected mudarNumero(valor: string): void {
    const id = Number(valor);
    this.numeroId.set(valor !== '' && Number.isSafeInteger(id) ? id : null);
    this.limite.set(BLOCO_CONVERSAS);
  }

  protected mostrarMais(): void {
    this.limite.update((l) => l + BLOCO_CONVERSAS);
  }

  protected limparFiltros(): void {
    this.busca.set('');
    this.numeroId.set(null);
    this.limite.set(BLOCO_CONVERSAS);
    this.focar(['#conversas-busca']);
  }

  protected tentarDeNovo(): void {
    this.servico.carregar();
    // O botão some durante a carga: o foco vai para o título da lista.
    this.focar(['#conversas-titulo-lista']);
  }

  protected cadastrar(): void {
    if (this.dialogoAberto || !this.podeCadastrar()) return;
    this.dialogoAberto = true;
    this.janelas
      .abrir<Conversa>(NovaConversaDialog, {
        idTitulo: 'nova-conversa-titulo',
        idDescricao: 'nova-conversa-descricao',
      })
      // Ao sair da tela (ex.: Voltar do navegador), a janela sai junto.
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((conversa) => {
        this.dialogoAberto = false;
        if (!conversa) return;
        this.status.atualizar();
        void this.router.navigate(['/conversas', conversa.id]);
      });
  }

  protected autorizar(c: Conversa): void {
    if (this.autorizando()) return;
    this.autorizando.set(c.id);
    this.servico.alterar(c.id, { autorizada: true }).subscribe({
      next: () => {
        this.status.atualizar();
        this.avisos.sucesso('Conversa autorizada.');
        if (this.destroyRef.destroyed) return;
        this.autorizando.set(null);
        // O item autorizado perde o botão (ou sai da lista de pendentes).
        this.focar([`[data-conversa="${c.id}"] .conversas__acoes button`, '#conversas-titulo-lista'], true);
      },
      error: (e: unknown) => {
        this.avisos.erro(
          erroAoAutorizar(e),
          'Não foi possível autorizar. Abra a conversa e confira o destino.',
        );
        if (this.destroyRef.destroyed) return;
        this.autorizando.set(null);
        this.focar([`[data-conversa="${c.id}"] .conversas__acoes button`, '#conversas-titulo-lista'], true);
      },
    });
  }

  // Foco depois da próxima renderização, no primeiro destino que existir. Com `soSePerdido`, só se o
  // foco caiu no body (o botão que o tinha sumiu ou ficou desabilitado). Fora da tela, nada: sem view,
  // o afterNextRender lançaria NG0911.
  private focar(seletores: string[], soSePerdido = false): void {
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
          for (const seletor of seletores) {
            const alvo = this.host.nativeElement.querySelector<HTMLElement>(seletor);
            if (alvo && !(alvo instanceof HTMLButtonElement && alvo.disabled)) {
              alvo.focus();
              return;
            }
          }
        },
      },
      { injector: this.injector },
    );
  }
}
