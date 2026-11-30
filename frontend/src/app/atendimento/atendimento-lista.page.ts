import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  effect,
  OnInit,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { DatePipe } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { interval } from 'rxjs';
import { ConversaAtendimento } from '../core/api';
import { EuService } from '../core/eu.service';
import { NumerosService } from '../numeros/numeros.service';
import { CONTEXTO_DA_FICHA } from './contexto-da-ficha';
import { AtendimentoService, DESCRICAO_ESTADO, FiltroAtendimento, INTERVALO_ATENDIMENTO_MS, ROTULO_ESTADO } from './atendimento.service';
import { SeloEstado } from './selo-estado';
import { contatoLegivel } from '../shared/telefone';
import { ComoFunciona } from '../shared/ajuda/como-funciona';
import { Ajuda } from '../shared/ajuda/ajuda';
import { AtualizacaoComponent } from '../shared/atualizacao';
import { AguardandoService } from './aguardando.service';
import { IndicadoresService, LIMITES_INDICADORES } from './indicadores/indicadores.service';
import { Urgencia, minutosDeEspera, textoDeEspera, urgenciaDaEspera } from './espera';

// Spec 39, D10: o painel lembra se a ajuda da lista está recolhida (o localStorage pode lançar exceção).
const CHAVE_LEGENDA = 'atendimento.lista.legenda';
const CHAVE_COMO = 'atendimento.lista.como';

function lembrado(chave: string): boolean {
  try {
    return localStorage.getItem(chave) !== 'fechado';
  } catch {
    return true;
  }
}

function lembrar(chave: string, aberto: boolean): void {
  try {
    localStorage.setItem(chave, aberto ? 'aberto' : 'fechado');
  } catch {
    // sem armazenamento: a escolha vale só nesta visita
  }
}

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

@Component({
  selector: 'app-atendimento-lista-page',
  imports: [DatePipe, RouterLink, RouterLinkActive, RouterOutlet, SeloEstado, ComoFunciona, Ajuda, AtualizacaoComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['./atendimento-lista.page.css', './atendimento-lista-fila.css', './atendimento-lista-conversa.css'],
  // Spec U3 (CAU3.5): com a conversa aberta, o corpo ocupa a altura que sobra no conteúdo (a conversa rola o histórico por dentro)
  host: { '[class.atendimento-lista__host--com-detalhe]': 'comDetalhe()' },
  template: `
    @if (!ficha) {
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo" id="titulo-atendimento">Atendimento</h1>
        <p class="otz-cabecalho-pagina__subtitulo">
          Conversas dos clientes com os números do atendimento, da mais recente para a mais antiga. Escolha uma para
          ver o histórico, o estado e o que a IA fez.
        </p>
      </div>
      @if (euService.pode('atendimento_sombra')) {
        <div class="otz-cabecalho-pagina__acoes">
          <a class="otz-botao otz-botao--secundario" routerLink="/atendimento/sombra">
            <i class="pi pi-eye" aria-hidden="true"></i>Sugestões da IA
          </a>
        </div>
      }
    </header>
    }

    <div class="atendimento-lista__corpo" [class.atendimento-lista__corpo--com-detalhe]="comDetalhe()">
      <div class="atendimento-lista__lista">
        <section class="otz-card" aria-label="Filtros">
          <div class="otz-filtros atendimento-lista__filtros">
            <div class="otz-campo atendimento-lista__campo">
              <label class="otz-campo__rotulo" for="atendimento-numero">Número</label>
              <select
                class="otz-campo__controle"
                id="atendimento-numero"
                (change)="filtrarNumero($any($event.target).value)"
              >
                <option value="" [selected]="servico.filtro().numeroId === null">Todos</option>
                @for (n of listaDeNumeros(); track n.id) {
                  <option [value]="'' + n.id" [selected]="servico.filtro().numeroId === n.id">{{ n.apelido }}</option>
                }
              </select>
            </div>
            @if (podeConfigurar() && servico.filtro().numeroId; as numeroId) {
              <div class="otz-campo atendimento-lista__campo--estreito">
                <span class="otz-campo__rotulo">Configuração</span>
                <div class="otz-secao__acoes">
                  <a
                    class="otz-botao otz-botao--icone"
                    [routerLink]="['/numeros', numeroId]"
                    [attr.aria-label]="rotuloConfigurar(numeroId)"
                    title="Configurar o número"
                  >
                    <i class="pi pi-cog" aria-hidden="true"></i>
                  </a>
                </div>
              </div>
            }
            <div class="otz-campo atendimento-lista__campo--estreito">
              <span class="otz-campo__rotulo" id="atendimento-rotulo-estado">Estado</span>
              <div class="otz-segmentado atendimento-lista__segmentado" role="group" aria-labelledby="atendimento-rotulo-estado">
                @for (f of filtrosEstado; track f.rotulo) {
                  <button
                    type="button"
                    class="otz-segmentado__opcao"
                    [attr.aria-pressed]="servico.filtro().estado === f.valor"
                    (click)="servico.filtrar({ estado: f.valor })"
                  >
                    {{ f.rotulo }}
                  </button>
                }
              </div>
            </div>
            <form
              class="otz-campo atendimento-lista__campo"
              role="search"
              aria-label="Buscar conversas"
              (submit)="buscar($event, campoBusca.value)"
            >
              <label class="otz-campo__rotulo" for="atendimento-busca">Buscar por nome ou número</label>
              <div class="atendimento-lista__busca">
                <input
                  #campoBusca
                  class="otz-campo__controle"
                  id="atendimento-busca"
                  type="search"
                  placeholder="Nome ou número"
                  maxlength="100"
                  [value]="servico.filtro().busca"
                />
                <button class="otz-botao otz-botao--secundario" type="submit">
                  <i class="pi pi-search" aria-hidden="true"></i>Buscar
                </button>
              </div>
            </form>
          </div>
        </section>

        @if (fila() > 0) {
          <div class="otz-mensagem otz-mensagem--alerta" role="status" data-faixa-fila>
            <i class="pi pi-clock" aria-hidden="true"></i>
            <span>
              {{ fila() === 1 ? '1 cliente aguardando' : fila() + ' clientes aguardando' }} ·
              <a routerLink="/atendimento/aguardando">Ver fila</a>
            </span>
          </div>
        }

        @if (servico.lista().length) {
          <app-atualizacao [atualizadoEm]="servico.atualizadoEm()" [falhaDesde]="servico.falhaDesde()" />
        }

        @if (servico.carregando() && !servico.lista().length) {
          <section class="otz-card" aria-label="Conversas">
            <div class="otz-estado" aria-busy="true">
              <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
              <p class="otz-estado__titulo">Carregando conversas</p>
              <span class="otz-esqueleto otz-esqueleto--titulo"></span>
              <span class="otz-esqueleto"></span>
              <span class="otz-esqueleto"></span>
              <span class="otz-esqueleto otz-esqueleto--bloco"></span>
            </div>
          </section>
        } @else if (servico.erro()) {
          <section class="otz-card" aria-label="Conversas">
            <div class="otz-estado" role="alert">
              <img class="otz-estado__ilustracao" [src]="ilustracoes + '/generic-system-error.svg'" alt="" />
              <p class="otz-estado__titulo">Não conseguimos carregar as conversas</p>
              <p class="otz-estado__texto">{{ servico.erro() }}</p>
              <button class="otz-botao otz-botao--secundario" type="button" (click)="servico.carregar()">
                Tentar de novo
              </button>
            </div>
          </section>
        } @else if (!servico.lista().length) {
          <section class="otz-card" aria-label="Conversas">
            @if (temFiltro()) {
              <div class="otz-estado">
                <img class="otz-estado__ilustracao" [src]="ilustracoes + '/search.svg'" alt="" />
                <p class="otz-estado__titulo">Nenhuma conversa com esses filtros</p>
                <p class="otz-estado__texto">
                  Troque o número, o estado ou a busca, ou limpe os filtros para ver todas.
                </p>
                <button class="otz-botao otz-botao--secundario" type="button" (click)="limparFiltros()">
                  Limpar filtros
                </button>
              </div>
            } @else {
              <div class="otz-estado">
                <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
                <p class="otz-estado__titulo">Nenhuma conversa ainda</p>
                <p class="otz-estado__texto">
                  As conversas aparecem aqui quando um cliente escrever para um dos números conectados.
                </p>
              </div>
            }
          </section>
        } @else {
          <section class="otz-card" aria-labelledby="atendimento-titulo-lista">
            <div class="otz-secao__cabecalho">
              <h2 class="otz-secao__titulo" id="atendimento-titulo-lista" #tituloLista tabindex="-1">Conversas</h2>
              <div class="otz-secao__contadores">
                <span class="otz-tag otz-tag--neutra" data-contagem>{{ contagem() }}</span>
              </div>
            </div>
            <!-- O que cada estado quer dizer: fora dos botões de filtro, para abrir também no toque. -->
            <button
              class="otz-botao otz-botao--secundario atendimento-lista__recolher"
              type="button"
              data-legenda-alternar
              aria-controls="atendimento-legenda"
              [attr.aria-expanded]="legendaAberta()"
              (click)="alternarLegenda()"
            >
              <i class="pi" [class]="legendaAberta() ? 'pi-chevron-up' : 'pi-chevron-down'" aria-hidden="true"></i>
              {{ legendaAberta() ? 'Ocultar legenda dos estados' : 'Mostrar legenda dos estados' }}
            </button>
            <ul
              id="atendimento-legenda"
              class="atendimento-lista__legenda"
              aria-label="Estados da conversa"
              [hidden]="!legendaAberta()"
            >
              <li class="atendimento-lista__legenda-item">
                <app-selo-estado [estado]="'ia'" />
                <span>{{ descricao.ia }}</span>
                <app-ajuda chave="atendimento.estado.ia" />
              </li>
              <li class="atendimento-lista__legenda-item">
                <app-selo-estado [estado]="'humano'" />
                <span>{{ descricao.humano }}</span>
                <app-ajuda chave="atendimento.estado.humano" />
              </li>
              <li class="atendimento-lista__legenda-item">
                <app-selo-estado [estado]="'silenciada'" />
                <span>{{ descricao.silenciada }}</span>
                <app-ajuda chave="atendimento.estado.silenciada" />
              </li>
            </ul>
            <div class="otz-tabela-rolagem">
              <table
                class="otz-tabela otz-tabela--compacta"
                [class.atendimento-lista__tabela--compacta]="comDetalhe()"
                aria-label="Conversas do atendimento"
              >
                <thead>
                  <tr>
                    <th scope="col">Cliente</th>
                    <th scope="col">Estado</th>
                    @if (!comDetalhe()) {
                      <th scope="col">Número</th>
                      <th scope="col">Última mensagem</th>
                      <th scope="col">Quando</th>
                    }
                  </tr>
                </thead>
                <tbody>
                  @for (c of servico.lista(); track c.conversa_id) {
                    <tr class="atendimento-lista__linha">
                      <td class="atendimento-lista__cliente">
                        <a
                          class="atendimento-lista__link"
                          [routerLink]="[...baseDasConversas(), c.conversa_id]"
                          routerLinkActive="atendimento-lista__link--ativo"
                          ariaCurrentWhenActive="page"
                        >
                          @if (c.nome) {
                            <strong>{{ c.nome }}</strong>
                          } @else {
                            <strong>Sem nome</strong>
                          }
                        </a>
                        <span class="atendimento-lista__jid" [title]="c.jid">{{ contato(c.jid) }}</span>
                        @if (comDetalhe()) {
                          <span class="atendimento-lista__resumo">
                            <span class="otz-sr-only">Número:</span>
                            {{ c.numero_apelido }}
                            @if (c.ultima_mensagem_em) {
                              ·
                              <time [attr.datetime]="c.ultima_mensagem_em">{{
                                c.ultima_mensagem_em | date: 'dd/MM HH:mm'
                              }}</time>
                            }
                          </span>
                          @if (c.ultima_mensagem) {
                            <span class="atendimento-lista__ultima">{{ c.ultima_mensagem }}</span>
                          }
                        }
                      </td>
                      <td>
                        <span class="atendimento-lista__estado">
                          <app-selo-estado [estado]="c.estado" />
                          @if (espera(c); as e) {
                            <span
                              class="otz-tag otz-tag--pequena"
                              [class]="classeEspera[e.urgencia]"
                              [attr.data-urgencia]="e.urgencia"
                              data-aguardando-ha
                            >
                              <i class="pi pi-clock" aria-hidden="true"></i>Aguardando há {{ e.texto }}
                            </span>
                          }
                          @if (c.bloqueado) {
                            <span class="otz-tag otz-tag--erro otz-tag--pequena" data-bloqueado>
                              <i class="pi pi-ban" aria-hidden="true"></i>Contato bloqueado
                            </span>
                          }
                        </span>
                      </td>
                      @if (!comDetalhe()) {
                        <td>{{ c.numero_apelido }}</td>
                        <td>
                          @if (c.ultima_mensagem) {
                            <span class="atendimento-lista__ultima" [title]="c.ultima_mensagem">{{
                              c.ultima_mensagem
                            }}</span>
                          }
                        </td>
                        <td class="atendimento-lista__quando">
                          @if (c.ultima_mensagem_em) {
                            <time [attr.datetime]="c.ultima_mensagem_em">{{
                              c.ultima_mensagem_em | date: 'dd/MM HH:mm'
                            }}</time>
                          }
                        </td>
                      }
                    </tr>
                  }
                </tbody>
              </table>
            </div>
            @if (servico.temMais() || servico.erroMais()) {
              <div class="otz-secao__acoes">
                @if (servico.erroMais(); as erroMais) {
                  <p class="otz-estado__texto" role="alert">{{ erroMais }}</p>
                }
                <button
                  #botaoMais
                  class="otz-botao otz-botao--secundario"
                  type="button"
                  [attr.aria-busy]="servico.carregandoMais()"
                  [disabled]="servico.carregandoMais()"
                  (click)="carregarMais()"
                >
                  @if (servico.carregandoMais()) {
                    Carregando…
                  } @else if (servico.erroMais()) {
                    Tentar de novo
                  } @else {
                    Carregar mais
                  }
                </button>
              </div>
            }
          </section>
        }

        @if (!comDetalhe()) {
          <section class="otz-card" aria-labelledby="atendimento-titulo-como">
            <div class="otz-secao__cabecalho">
              <h2 class="otz-secao__titulo" id="atendimento-titulo-como">Como funciona</h2>
              <button
                class="otz-botao otz-botao--secundario"
                type="button"
                data-como-alternar
                aria-controls="atendimento-como"
                [attr.aria-expanded]="comoAberto()"
                (click)="alternarComo()"
              >
                {{ comoAberto() ? 'Ocultar' : 'Mostrar' }}
              </button>
            </div>
            <div id="atendimento-como" class="atendimento-lista__como-funciona" [hidden]="!comoAberto()">
              <app-como-funciona chave="atendimento.estados" />
              <app-como-funciona chave="atendimento.transferencia" />
            </div>
          </section>
          @if (servico.lista().length) {
            <div class="otz-mensagem otz-mensagem--info" role="status">
              <i class="pi pi-info-circle" aria-hidden="true"></i>
              <span>
                Escolha uma conversa na lista para ver o histórico, o estado, as respostas da IA e as transferências.
              </span>
            </div>
          }
        }
      </div>

      <div class="atendimento-lista__detalhe" [hidden]="!comDetalhe()">
        <router-outlet (activate)="abriuDetalhe()" (deactivate)="fechouDetalhe()" />
      </div>
    </div>
  `,
})
export class AtendimentoListaPage implements OnInit {
  protected readonly servico = inject(AtendimentoService);
  protected readonly numeros = inject(NumerosService);
  protected readonly euService = inject(EuService);
  // Spec 13: a configuração e os bloqueios do número ficam na mesma tela
  // Spec O, O4: dentro da ficha do cliente (aba Conversas) o contexto vem de quem hospeda a tela: os números e os links são os do cliente, e nada leva à instalação
  protected readonly ficha = inject(CONTEXTO_DA_FICHA, { optional: true });
  protected readonly listaDeNumeros = computed(() => (this.ficha ? this.ficha.numeros() : this.numeros.lista()));
  protected readonly baseDasConversas = computed(() => (this.ficha ? this.ficha.baseDasConversas() : ['/atendimento']));
  protected readonly podeConfigurar = computed(
    () => !this.ficha && (this.euService.pode('atendimento_config') || this.euService.pode('atendimento_bloqueios')),
  );

  protected readonly ilustracoes = ILUSTRACOES;
  protected readonly descricao = DESCRICAO_ESTADO;
  protected readonly comDetalhe = signal(false);
  protected readonly legendaAberta = signal(lembrado(CHAVE_LEGENDA));
  protected readonly comoAberto = signal(lembrado(CHAVE_COMO));
  private readonly aguardandoServico = inject(AguardandoService);
  private readonly indicadores = inject(IndicadoresService);
  private readonly rota = inject(ActivatedRoute, { optional: true });
  // Quantos aguardam: o mesmo contador do menu (só existe para quem vê a fila).
  protected readonly fila = computed(() =>
    !this.ficha && this.euService.pode('atendimento_fila') ? (this.aguardandoServico.total() ?? 0) : 0,
  );
  private readonly agora = signal(Date.now());
  private readonly limiarMin = computed(
    () => this.indicadores.semResposta()?.sem_resposta_min ?? LIMITES_INDICADORES.semRespostaMin,
  );
  protected readonly classeEspera: Record<Urgencia, string> = {
    neutra: 'otz-tag--externo',
    alerta: 'otz-tag--andamento',
    erro: 'otz-tag--erro',
  };
  private rolagem = 0;
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly campoBusca = viewChild<ElementRef<HTMLInputElement>>('campoBusca');
  protected readonly contagem = computed(() => {
    const n = this.servico.lista().length;
    if (this.servico.temMais()) return `${n} conversas carregadas`;
    return n === 1 ? '1 conversa' : `${n} conversas`;
  });
  protected readonly contato = contatoLegivel;
  private readonly botaoMais = viewChild<ElementRef<HTMLElement>>('botaoMais');
  private readonly tituloLista = viewChild<ElementRef<HTMLElement>>('tituloLista');
  protected readonly filtrosEstado: { valor: FiltroAtendimento['estado']; rotulo: string }[] = [
    { valor: null, rotulo: 'Todos' },
    { valor: 'ia', rotulo: ROTULO_ESTADO.ia },
    { valor: 'humano', rotulo: ROTULO_ESTADO.humano },
    { valor: 'silenciada', rotulo: ROTULO_ESTADO.silenciada },
    { valor: 'aguardando', rotulo: this.ficha ? 'Esperando a equipe' : 'Aguardando' },
  ];

  constructor() {
    // Ao fim de cada "Carregar mais": o foco volta ao botão, ou ao título da tabela se o botão sumiu
    effect(() => {
      const carregando = this.servico.carregandoMais();
      const temMais = this.servico.temMais();
      const comErro = !!this.servico.erroMais();
      // Uma carga normal (troca de filtro) cancela o pedido de foco
      if (this.servico.carregando()) this.pediuMais = false;
      if (carregando || !this.pediuMais) return;
      this.pediuMais = false;
      afterNextRender(
        () => {
          const alvo = temMais || comErro ? this.botaoMais() : this.tituloLista();
          alvo?.nativeElement.focus();
        },
        { injector: this.injector },
      );
    });
    // Só enquanto a tela está aberta: o takeUntilDestroyed para o polling ao sair dela.
    interval(INTERVALO_ATENDIMENTO_MS)
      .pipe(takeUntilDestroyed())
      .subscribe(() => {
        this.agora.set(Date.now());
        this.servico.carregar(true);
      });
  }

  ngOnInit(): void {
    this.agora.set(Date.now());
    // Spec 39: os atalhos da página do número chegam com ?numero=ID (filtro inicial)
    const pedido = Number(this.rota?.snapshot.queryParamMap.get('numero'));
    // Spec O, O4: a fila geral e os atalhos da ficha abrem a aba já no filtro "Esperando a equipe" (?estado=aguardando)
    const esperando = this.ficha && this.rota?.snapshot.queryParamMap.get('estado') === 'aguardando';
    if (esperando) this.servico.filtrar({ estado: 'aguardando' });
    else if (Number.isSafeInteger(pedido) && pedido > 0) this.servico.filtrar({ numeroId: pedido });
    else this.servico.carregar();
    // O filtro por número usa a lista de Números: sem essa função, fica só "Todos"
    if (!this.ficha && this.euService.pode('numeros')) this.numeros.carregar(true);
  }

  private pediuMais = false;
  private readonly injector = inject(Injector);

  protected carregarMais(): void {
    this.pediuMais = true;
    this.servico.carregarMais();
    // Nada foi pedido (já carregando, sem mais páginas): a flag não fica armada
    if (!this.servico.carregandoMais()) this.pediuMais = false;
  }

  // Spec 39, D3: abaixo de 1024 px a lista some enquanto a conversa está aberta; a rolagem volta ao fechar.
  // Quem rola a página é o conteúdo do shell (overflow: auto), não a janela.
  private conteudo(): HTMLElement | null {
    return this.host.nativeElement.closest<HTMLElement>('.shell__conteudo');
  }

  protected abriuDetalhe(): void {
    const c = this.conteudo();
    this.rolagem = c?.scrollTop ?? 0;
    this.comDetalhe.set(true);
    // A conversa abre no topo, não com a rolagem herdada da lista
    afterNextRender(() => c?.scrollTo({ top: 0 }), { injector: this.injector });
  }

  protected fechouDetalhe(): void {
    this.comDetalhe.set(false);
    const y = this.rolagem;
    const c = this.conteudo();
    afterNextRender(() => c?.scrollTo({ top: y }), { injector: this.injector });
  }

  protected alternarLegenda(): void {
    this.legendaAberta.update((a) => !a);
    lembrar(CHAVE_LEGENDA, this.legendaAberta());
  }

  protected alternarComo(): void {
    this.comoAberto.update((a) => !a);
    lembrar(CHAVE_COMO, this.comoAberto());
  }

  // "Aguardando há X": só a conversa do colaborador com espera; a cor segue os limiares da spec 37 (D10).
  protected espera(c: ConversaAtendimento): { texto: string; urgencia: Urgencia } | null {
    if (c.estado !== 'humano' || !c.aguardando_humano_desde) return null;
    const minutos = minutosDeEspera(c.aguardando_humano_desde, this.agora());
    if (minutos === null) return null;
    return { texto: textoDeEspera(minutos), urgencia: urgenciaDaEspera(minutos, this.limiarMin()) };
  }

  protected rotuloConfigurar(numeroId: number): string {
    const apelido = this.listaDeNumeros().find((n) => n.id === numeroId)?.apelido;
    return apelido ? `Configurar o número ${apelido}` : 'Configurar o número';
  }

  protected filtrarNumero(valor: unknown): void {
    const id = typeof valor === 'string' && /^\d+$/.test(valor) ? Number(valor) : null;
    this.servico.filtrar({ numeroId: id });
  }

  protected buscar(evento: Event, busca: string): void {
    evento.preventDefault();
    this.servico.filtrar({ busca });
  }

  protected temFiltro(): boolean {
    const f = this.servico.filtro();
    return f.numeroId !== null || f.estado !== null || !!f.busca.trim();
  }

  protected limparFiltros(): void {
    // O [value] não muda quando a busca já era '': o rascunho não enviado sai à mão.
    const campo = this.campoBusca();
    if (campo) campo.nativeElement.value = '';
    this.servico.filtrar({ numeroId: null, estado: null, busca: '' });
  }
}
