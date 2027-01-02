import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { DOCUMENT, Location } from '@angular/common';
import { toSignal } from '@angular/core/rxjs-interop';
import { filter, interval, map, startWith } from 'rxjs';
import { AguardandoService } from '../atendimento/aguardando.service';
import { AuthService, NAVEGAR_PARA_FORA } from '../core/auth.service';
import { EuService } from '../core/eu.service';
import { naMesmaBaseDeListaEDetalhe, rolarAoNavegar } from '../core/rolagem-ao-navegar';
import { NumerosService, conexaoDoNumero } from '../numeros/numeros.service';
import { FaixaDaCobrancaService } from './faixa-de-cobranca.service';
import { FaixaVerComo } from './faixa-ver-como/faixa-ver-como';
import { IdentidadeService } from './identidade.service';
import { ItemDoMenuDoCliente, PainelDoClienteService } from './painel-do-cliente.service';
import { DadosCadastraisService } from './dados-cadastrais.service';
import { EmpresaService } from '../core/empresa.service';
import { TEMA_PADRAO, TemaService, temaValido } from './tema.service';
import { UsoService } from './uso.service';

// Spec UXC2: o atributo no <html> que liga o padrão visual do portal (alcança também os diálogos); sai junto com o casco
export const ATRIBUTO_DO_PORTAL = 'data-portal';

// Spec P, D10 (W3, item 6): abaixo de 720 px a barra fica embaixo (Início, Conversas, Esperando você e Mais); a partir dela, menu lateral com os mesmos
// itens. Era 1024 px; o menu lateral (15 rem) já deixa ~450 px de conteúdo em 720 px. O `cliente.css` repete este valor.
export const MEDIA_ESTREITA = '(max-width: 44.999rem)';

interface ItemDaBarra {
  id: 'inicio' | 'conversas' | 'esperando';
  rota: string;
  rotulo: string;
  // Q3, M3: o nome que cabe numa linha na barra de baixo ("Esperando você" quebrava em duas)
  rotuloDaBarra: string;
  icone: string;
  exato: boolean;
}

// O estado do WhatsApp se relê neste intervalo para a faixa "desconectado" (spec P, D8)
export const INTERVALO_DO_WHATSAPP_MS = 15_000;

// Configurar a IA, Meu WhatsApp e Equipe (P4) ficam no "Mais" do celular e no menu lateral (spec P, P2, D10)
// Plano e pagamento e Ajuda (P3) são de qualquer usuário do cliente, como a Minha conta: não dependem de função
interface ItemDoMais {
  id: 'indicadores' | 'agenda' | 'configurar' | 'agenda-configurar' | 'whatsapp' | 'relatorios' | 'envio-em-massa' | 'equipe' | 'plano' | 'ajuda';
  rota: string;
  rotulo: string;
  icone: string;
  sempre?: boolean;
}

const ITENS_DO_MAIS: ItemDoMais[] = [
  // Spec P1 (P1.3): os indicadores têm item no menu lateral, logo abaixo de Início, e no "Mais" do celular (a barra de baixo segue com 3 itens e o "Mais"); o servidor manda o item a quem tem
  // atendimento_indicadores, a mesma função da rota
  { id: 'indicadores', rota: '/cliente/indicadores', rotulo: 'Indicadores', icone: 'pi-chart-line' },
  // Spec AG3, DAG3.2: o calendário, para quem tem a função `agenda` (o servidor manda o item); fica no menu lateral depois de "Esperando você"
  { id: 'agenda', rota: '/cliente/agenda', rotulo: 'Agenda', icone: 'pi-calendar' },
  {
    id: 'configurar',
    rota: '/cliente/configurar',
    rotulo: 'Configurar a IA',
    icone: 'pi-sliders-h',
  },
  // Spec AG2, DAG2.17: o servidor manda o item só com a agenda disponível para o cliente e a permissão de editar a configuração
  { id: 'agenda-configurar', rota: '/cliente/agenda/configurar', rotulo: 'Agenda', icone: 'pi-calendar' },
  { id: 'whatsapp', rota: '/cliente/whatsapp', rotulo: 'Meu WhatsApp', icone: 'pi-whatsapp' },
  { id: 'relatorios', rota: '/cliente/relatorios', rotulo: 'Relatórios', icone: 'pi-chart-bar' },
  // Spec O, O5: só aparece se a equipe liberou a função para este cliente (o servidor manda o item no menu)
  { id: 'envio-em-massa', rota: '/cliente/envio-em-massa', rotulo: 'Envio em massa', icone: 'pi-send' },
  { id: 'equipe', rota: '/cliente/equipe', rotulo: 'Equipe', icone: 'pi-users' },
  {
    id: 'plano',
    rota: '/cliente/plano',
    rotulo: 'Plano e pagamento',
    icone: 'pi-credit-card',
    sempre: true,
  },
  {
    id: 'ajuda',
    rota: '/cliente/ajuda',
    rotulo: 'Ajuda',
    icone: 'pi-question-circle',
    sempre: true,
  },
];

const ITENS: ItemDaBarra[] = [
  {
    id: 'inicio',
    rota: '/cliente',
    rotulo: 'Início',
    rotuloDaBarra: 'Início',
    icone: 'pi-home',
    exato: true,
  },
  {
    id: 'conversas',
    rota: '/cliente/conversas',
    rotulo: 'Conversas',
    rotuloDaBarra: 'Conversas',
    icone: 'pi-comments',
    exato: false,
  },
  {
    id: 'esperando',
    rota: '/cliente/esperando',
    rotulo: 'Esperando você',
    rotuloDaBarra: 'Esperando',
    icone: 'pi-clock',
    exato: false,
  },
];

// W3, item 2: o menu lateral em blocos. Cada bloco só mostra o que o servidor manda no `menu` (mais o que vale para qualquer pessoa: Plano,
// Minha conta e Ajuda); bloco sem item não aparece. Fale com a gente fica no pé, separado (o Sair é do menu do nome, Q4 N14).
interface ItemDoBloco {
  id: string;
  rota: string;
  rotulo: string;
  icone: string;
  exato: boolean;
  sempre: boolean;
}

const BLOCOS: { id: string; titulo: string; itens: string[] }[] = [
  { id: 'dia', titulo: 'Dia a dia', itens: ['inicio', 'indicadores', 'conversas', 'esperando', 'agenda', 'relatorios', 'envio-em-massa'] },
  { id: 'ajustes', titulo: 'Ajustes', itens: ['configurar', 'agenda-configurar', 'whatsapp', 'equipe'] },
  { id: 'conta', titulo: 'Conta', itens: ['plano', 'conta', 'ajuda'] },
];

const ITENS_DOS_BLOCOS = new Map<string, ItemDoBloco>(
  [
    ...ITENS.map((i) => ({
      id: i.id,
      rota: i.rota,
      rotulo: i.rotulo,
      icone: i.icone,
      exato: i.exato,
      sempre: false,
    })),
    ...ITENS_DO_MAIS.map((i) => ({ ...i, exato: false, sempre: !!i.sempre })),
    {
      id: 'conta',
      rota: '/cliente/conta',
      rotulo: 'Minha conta',
      icone: 'pi-user',
      exato: false,
      sempre: false,
    },
  ].map((i) => [i.id, i]),
);

// O painel do cliente (spec P, D2 e D10): outro casco do mesmo app, desenhado para 360 px. O topo leva o nome da clínica (o logo vem na P3),
// as faixas empilham em ordem de gravidade, e "Deu Retorno" fica pequeno no rodapé (não é white-label).
@Component({
  selector: 'app-shell-do-cliente',
  imports: [RouterOutlet, RouterLink, RouterLinkActive, FaixaVerComo],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    class: 'cliente-app',
    '(document:click)': 'fecharPessoaFora($event)',
    '(document:keydown.escape)': 'aoApertarEsc()',
  },
  styleUrl: './shell-do-cliente.css',
  template: `
    <!-- Spec Z: o teclado pula o topo e o menu e cai no conteúdo (o estilo é o .otz-pular, em styles/pular-para-o-conteudo.css) -->
    <a class="otz-pular" href="#conteudo-principal" (click)="$event.preventDefault(); principal.focus()" data-pular>Pular para o conteúdo</a>
    @if (painel()?.ver_como || auth.emModoAcesso()) {
      <app-faixa-ver-como />
    }
    <header class="cliente-topo">
      @if (identidade.logoUrl(); as logo) {
        <img class="cliente-topo__logo" [src]="logo" alt="" data-logo />
      }
      <p class="cliente-topo__nome" data-clinica>{{ nomeDaClinica() }}</p>
      @if (painel()?.ver_como) {
        <span class="otz-tag otz-tag--novo otz-tag--pequena" data-equipe>
          <i class="pi pi-eye" aria-hidden="true"></i>Equipe Deu Retorno
        </span>
        <button
          type="button"
          class="cliente-link"
          data-telas-da-equipe
          (click)="irParaAsTelasDaEquipe()"
        >
          Telas da equipe
        </button>
      }
      @if (estreita()) {
        @if (situacaoDoWhatsapp(); as s) {
          <a
            class="cliente-whatsapp cliente-whatsapp--topo"
            routerLink="/cliente/whatsapp"
            [attr.data-situacao]="s.id"
            [attr.aria-label]="s.texto"
            data-whatsapp-situacao
          >
            <span class="cliente-whatsapp__ponto" aria-hidden="true"></span
            ><span class="cliente-whatsapp__texto">{{ s.curto }}</span>
          </a>
        }
      } @else {
        <div class="cliente-topo__direita" data-topo-direita>
          @if (situacaoDoWhatsapp(); as s) {
            <a
              class="cliente-whatsapp"
              routerLink="/cliente/whatsapp"
              [attr.data-situacao]="s.id"
              data-whatsapp-situacao
            >
              <span class="cliente-whatsapp__ponto" aria-hidden="true"></span>{{ s.texto }}
            </a>
          }
          <!-- Q4, N14: sem nome (/api/eu falhou ou não voltou) o botão continua, como "Minha conta": o Sair precisa estar sempre ao alcance -->
          @if (mostrarMenuDaPessoa() && (nomeDaPessoa() || 'Minha conta'); as pessoa) {
            <div class="cliente-pessoa" data-pessoa-caixa>
              <button
                type="button"
                class="cliente-pessoa__botao"
                aria-haspopup="menu"
                aria-controls="cliente-pessoa-menu"
                [attr.aria-expanded]="pessoaAberta()"
                data-pessoa
                (click)="pessoaAberta.set(!pessoaAberta())"
              >
                <i class="pi pi-user" aria-hidden="true"></i
                ><span class="cliente-pessoa__nome" data-pessoa-nome>{{ pessoa }}</span
                ><i class="pi pi-angle-down" aria-hidden="true"></i>
              </button>
              @if (pessoaAberta()) {
                <div
                  class="cliente-pessoa__menu"
                  id="cliente-pessoa-menu"
                  role="menu"
                  data-pessoa-menu
                >
                  @if (painelService.temNoMenu('conta')) {
                    <a
                      class="cliente-item"
                      role="menuitem"
                      routerLink="/cliente/conta"
                      data-pessoa-item="conta"
                      (click)="pessoaAberta.set(false)"
                    >
                      <i class="pi pi-user" aria-hidden="true"></i><span>Minha conta</span>
                    </a>
                  }
                  <!-- Spec U5 lote 3, U8: dentro do "ver como" não há "Sair" (derrubaria a sessão da equipe); a saída é o "Encerrar" da faixa -->
                  @if (!auth.emModoAcesso()) {
                    <button
                      type="button"
                      class="cliente-item"
                      role="menuitem"
                      data-pessoa-item="sair"
                      (click)="auth.sair()"
                    >
                      <i class="pi pi-sign-out" aria-hidden="true"></i><span>Sair</span>
                    </button>
                  }
                </div>
              }
            </div>
          }
        </div>
      }
    </header>

    @if (whatsappDesconectado()) {
      <div class="otz-mensagem otz-mensagem--erro cliente-faixa" role="alert" data-faixa="whatsapp">
        <i class="pi pi-exclamation-triangle" aria-hidden="true"></i>
        <span>{{ textoDaFaixa() }}</span>
        @if (painelService.temNoMenu('whatsapp')) {
          <a class="otz-botao otz-botao--secundario cliente-faixa__acao" routerLink="/cliente/whatsapp" data-reconectar
            >Reconectar</a
          >
        }
      </div>
    } @else if (faixa(); as f) {
      <div
        class="otz-mensagem cliente-faixa"
        [class.otz-mensagem--alerta]="f.tom === 'alerta'"
        [class.otz-mensagem--erro]="f.tom === 'erro'"
        [class.otz-mensagem--info]="f.tom === 'info'"
        role="status"
        data-faixa="cobranca"
      >
        <i class="pi pi-info-circle" aria-hidden="true"></i>
        <span>{{ f.texto }}</span>
        @if (f.pagar) {
          <a
            class="otz-botao otz-botao--secundario cliente-faixa__acao"
            [href]="f.pagar"
            target="_blank"
            rel="noopener noreferrer"
            >Pagar</a
          >
        }
      </div>
    } @else if (faixaDeUso(); as u) {
      <div
        class="otz-mensagem cliente-faixa"
        [class.otz-mensagem--alerta]="u.tom === 'alerta'"
        [class.otz-mensagem--erro]="u.tom === 'erro'"
        role="status"
        data-faixa="uso"
      >
        <i class="pi pi-info-circle" aria-hidden="true"></i>
        <span>{{ u.texto }}</span>
        <a class="otz-botao otz-botao--secundario cliente-faixa__acao" routerLink="/cliente/plano" data-ver-uso
          >Ver o uso</a
        >
      </div>
    }

    <div class="cliente-corpo">
      @if (!estreita()) {
        <nav class="cliente-lateral" aria-label="Menu do painel" data-menu="lateral">
          @for (bloco of blocos(); track bloco.id) {
            <div class="cliente-bloco" role="group" [attr.aria-labelledby]="'bloco-' + bloco.id">
              <p class="cliente-bloco__titulo" [id]="'bloco-' + bloco.id" data-bloco-titulo>
                {{ bloco.titulo }}
              </p>
              @for (item of bloco.itens; track item.id) {
                <a
                  class="cliente-item"
                  [routerLink]="item.rota"
                  routerLinkActive="cliente-item--ativo"
                  ariaCurrentWhenActive="page"
                  [routerLinkActiveOptions]="{ exact: item.exato }"
                  [attr.data-item]="item.id"
                >
                  <i class="pi" [class]="item.icone" aria-hidden="true"></i>
                  <span>{{ item.rotulo }}</span>
                  @if (item.id === 'esperando' && aguardando.temFila()) {
                    <span class="otz-tag otz-tag--erro otz-tag--pequena" data-contador="esperando">{{
                      aguardando.total()
                    }}</span>
                  }
                </a>
              }
            </div>
          }
          @if (painel()?.suporte; as s) {
            <div class="cliente-pe" data-pe>
              <a
                class="cliente-item"
                [href]="s.link"
                target="_blank"
                rel="noopener noreferrer"
                data-item="suporte"
              >
                <i class="pi pi-whatsapp" aria-hidden="true"></i><span>Fale com a gente</span
                ><i class="pi pi-external-link cliente-item__fora" aria-hidden="true"></i>
              </a>
            </div>
          }
        </nav>
      }
      <main #principal class="cliente-conteudo" id="conteudo-principal" tabindex="-1">
        @if (auth.acessoEncerrado()) {
          <section class="cliente-encerrado" aria-labelledby="cliente-encerrado-titulo" data-acesso-encerrado>
            <a class="cliente-voltar" [href]="enderecoDaFicha()" data-voltar-a-ficha (click)="$event.preventDefault(); voltarAFicha()">
              <i class="pi pi-arrow-left" aria-hidden="true"></i>Voltar à ficha do cliente
            </a>
            <i class="pi pi-lock cliente-encerrado__icone" aria-hidden="true"></i>
            <h1 class="cliente-encerrado__titulo" id="cliente-encerrado-titulo">Acesso encerrado</h1>
            <p class="cliente-encerrado__texto">
              O acesso da equipe a este cliente terminou. Para ver o cliente de novo, abra o "Ver como" pela ficha dele.
            </p>
          </section>
        } @else {
          <router-outlet />
        }
        <!-- Spec CN, CN2: o CNPJ ao lado da marca, no mesmo estilo discreto (fora da impressão) -->
        <p class="cliente-rodape" data-rodape>Deu Retorno@if (empresa.dados(); as e) {<span data-rodape-cnpj> · CNPJ {{ e.cnpj }}</span>}</p>
      </main>
    </div>

    @if (estreita()) {
      @if (maisAberto()) {
        <div class="cliente-mais-fundo" data-mais-fundo (click)="fecharMais()"></div>
        <div
          class="cliente-mais"
          id="cliente-mais"
          role="dialog"
          aria-label="Mais opções"
          data-mais
        >
          @for (bloco of blocosDoMais(); track bloco.id) {
            <div class="cliente-bloco" role="group" [attr.aria-labelledby]="'mais-' + bloco.id">
              <p class="cliente-bloco__titulo" [id]="'mais-' + bloco.id" data-bloco-titulo>
                {{ bloco.titulo }}
              </p>
              @for (item of bloco.itens; track item.id) {
                <a
                  class="cliente-item"
                  [routerLink]="item.rota"
                  routerLinkActive="cliente-item--ativo"
                  (click)="maisAberto.set(false)"
                  [attr.data-item]="item.id"
                >
                  <i class="pi" [class]="item.icone" aria-hidden="true"></i
                  ><span>{{ item.rotulo }}</span>
                </a>
              }
            </div>
          }
          <div class="cliente-pe" data-pe>
            @if (painel()?.suporte; as s) {
              <a
                class="cliente-item"
                [href]="s.link"
                target="_blank"
                rel="noopener noreferrer"
                data-item="suporte"
              >
                <i class="pi pi-whatsapp" aria-hidden="true"></i><span>Fale com a gente</span>
              </a>
            }
            @if (!auth.emModoAcesso()) {
              <button type="button" class="cliente-item" data-item="sair" (click)="auth.sair()">
                <i class="pi pi-sign-out" aria-hidden="true"></i><span>Sair</span>
              </button>
            }
          </div>
        </div>
      }
      <nav class="cliente-barra" aria-label="Menu do painel" data-menu="barra">
        @for (item of itens(); track item.id) {
          <a
            class="cliente-item cliente-item--barra"
            [routerLink]="item.rota"
            routerLinkActive="cliente-item--ativo"
                  ariaCurrentWhenActive="page"
            [routerLinkActiveOptions]="{ exact: item.exato }"
            [attr.data-item]="item.id"
            (click)="maisAberto.set(false)"
          >
            <i class="pi" [class]="item.icone" aria-hidden="true"></i>
            <span>{{ item.rotuloDaBarra }}</span>
            @if (item.id === 'esperando' && aguardando.temFila()) {
              <span
                class="otz-tag otz-tag--erro otz-tag--pequena cliente-contador"
                data-contador="esperando"
                >{{ aguardando.total() }}</span
              >
            }
          </a>
        }
        <button
          type="button"
          class="cliente-item cliente-item--barra"
          [class.cliente-item--ativo]="maisMarcado()"
          [attr.aria-current]="dentroDoMais() ? 'page' : null"
          data-item="mais"
          aria-haspopup="true"
          aria-controls="cliente-mais"
          [attr.aria-expanded]="maisAberto()"
          (click)="maisAberto.set(!maisAberto())"
        >
          <i class="pi pi-ellipsis-h" aria-hidden="true"></i><span>Mais</span>
        </button>
      </nav>
    }
  `,
})
export class ShellDoCliente {
  protected readonly auth = inject(AuthService);
  protected readonly aguardando = inject(AguardandoService);
  protected readonly painelService = inject(PainelDoClienteService);
  private readonly numeros = inject(NumerosService);
  private readonly cobranca = inject(FaixaDaCobrancaService);
  protected readonly identidade = inject(IdentidadeService);
  private readonly uso = inject(UsoService);
  private readonly tema = inject(TemaService);
  private readonly documento = inject(DOCUMENT);
  private readonly router = inject(Router);
  private readonly raiz = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly painel = this.painelService.painel;
  protected readonly faixa = this.cobranca.faixa;
  protected readonly faixaDeUso = this.uso.faixa;
  protected readonly maisAberto = signal(false);
  protected readonly estreita = signal(true);
  private readonly euService = inject(EuService);
  // W3, item 1: o menu da pessoa no topo (Minha conta e Sair)
  protected readonly pessoaAberta = signal(false);
  private readonly dadosCadastrais = inject(DadosCadastraisService);
  protected readonly empresa = inject(EmpresaService);
  private readonly local = inject(Location);
  private readonly navegarParaFora = inject(NAVEGAR_PARA_FORA);
  // U8: no "ver como" quem aparece no topo é o responsável da conta (o que o cliente vê), não o membro da equipe (/api/eu devolveria "Administrador")
  protected readonly nomeDaPessoa = computed(() => {
    if (this.auth.emModoAcesso()) return this.dadosCadastrais.visao()?.dados.responsavel_nome?.trim() || '';
    const eu = this.euService.eu();
    return eu?.nome?.trim() || eu?.login?.trim() || '';
  });
  // No "ver como" o menu do nome só existe se tiver o que mostrar (Minha conta): o "Sair" não existe lá
  protected readonly mostrarMenuDaPessoa = computed(() => !this.auth.emModoAcesso() || this.painelService.temNoMenu('conta'));
  // W3, item 1: a situação do WhatsApp no topo. Só para quem lê os números (Meu WhatsApp no menu) e depois da primeira leitura
  protected readonly situacaoDoWhatsapp = computed(() => {
    if (!this.painelService.temNoMenu('whatsapp') || !this.numeros.atualizadoEm()) return null;
    const ativos = this.numeros.lista().filter((n) => n.ativo);
    if (!ativos.length) return { id: 'nenhum', texto: 'WhatsApp: não conectado', curto: 'Não conectado' };
    // U5 lote 2: só o `conexao` do servidor. Quem caiu aparece pelo nome; o selo leva a Meu WhatsApp
    const caidos = ativos.filter((n) => conexaoDoNumero(n) === 'desconectado');
    if (caidos.length === 1) {
      const texto = `${caidos[0].apelido || 'Número'} desconectado`;
      return { id: 'desconectado', texto, curto: texto };
    }
    if (caidos.length > 1) {
      const texto = `${caidos.length} números desconectados`;
      return { id: 'desconectado', texto, curto: texto };
    }
    if (ativos.some((n) => conexaoDoNumero(n) === 'conectando'))
      return { id: 'conectando', texto: 'WhatsApp conectando…', curto: 'Conectando…' };
    if (ativos.every((n) => conexaoDoNumero(n) === 'conectado'))
      return { id: 'conectado', texto: 'WhatsApp conectado', curto: 'Conectado' };
    return null;
  });
  // Os blocos do menu lateral: só o que o servidor manda (e o que vale para todos), sem bloco vazio
  protected readonly blocos = computed(() =>
    BLOCOS.map((b) => ({
      id: b.id,
      titulo: b.titulo,
      itens: b.itens
        .map((id) => ITENS_DOS_BLOCOS.get(id))
        .filter(
          (i): i is ItemDoBloco =>
            !!i && (i.sempre || this.painelService.temNoMenu(i.id as ItemDoMenuDoCliente)),
        ),
    })).filter((b) => b.itens.length),
  );

  // Q3, M5: o "Mais" do celular tem os blocos do menu lateral; o que já está na barra (Início, Conversas, Esperando) não repete
  protected readonly blocosDoMais = computed(() =>
    this.blocos()
      .map((b) => ({ ...b, itens: b.itens.filter((i) => !ITENS.some((n) => n.id === i.id)) }))
      .filter((b) => b.itens.length),
  );
  // Q3, M4: a tela atual está dentro do "Mais" (qualquer rota do menu que não é da barra)
  private readonly url = toSignal(
    this.router.events.pipe(
      filter((e): e is NavigationEnd => e instanceof NavigationEnd),
      map((e) => e.urlAfterRedirects),
      startWith(this.router.url),
    ),
    { initialValue: this.router.url },
  );
  protected readonly dentroDoMais = computed(() => {
    const caminho = this.url().split(/[?#]/)[0];
    return [...ITENS_DO_MAIS.map((i) => i.rota), '/cliente/conta'].some(
      (rota) => caminho === rota || caminho.startsWith(rota + '/'),
    );
  });
  protected readonly maisMarcado = computed(() => this.dentroDoMais() || this.maisAberto());

  protected readonly nomeDaClinica = computed(() => {
    const c = this.painel()?.cliente;
    return c?.nome_exibicao?.trim() || c?.nome || '';
  });
  // Só o que o servidor diz que existe para esta pessoa (as funções dela)
  protected readonly itens = computed(() =>
    ITENS.filter((i) => this.painelService.temNoMenu(i.id)),
  );

  // Algum número ativo do cliente desconectado: a IA não responde (D8). Sem número ainda, ou sem leitura, nada a avisar
  protected readonly numerosCaidos = computed(() =>
    this.numeros.lista().filter((n) => n.ativo && conexaoDoNumero(n) === 'desconectado'),
  );
  protected readonly whatsappDesconectado = computed(() => this.numerosCaidos().length > 0);
  // A faixa diz quem caiu: com um número, o nome dele; com vários, quantos
  protected readonly textoDaFaixa = computed(() => {
    const caidos = this.numerosCaidos();
    if (caidos.length > 1) return `${caidos.length} números estão desconectados: a IA não responde por eles.`;
    const n = caidos[0];
    return n?.principal || this.numeros.lista().filter((x) => x.ativo).length < 2
      ? 'Seu WhatsApp está desconectado: a IA não está respondendo.'
      : `${n?.apelido || 'Um número'} está desconectado: a IA não responde por ele.`;
  });

  constructor() {
    // Antes da primeira pintura do casco: a fonte antiga não chega a aparecer
    this.documento.documentElement.setAttribute(ATRIBUTO_DO_PORTAL, '');
    // Spec U5, U2: trocar de página abre no topo; voltar do navegador restaura a posição
    // Só as abas do número no "ver como" ficam de fora; /cliente/conversas e /cliente/conversas/:id são telas separadas e a conversa abre no topo
    rolarAoNavegar(() => this.raiz.nativeElement.querySelector<HTMLElement>('main.cliente-conteudo'), { ignorar: naMesmaBaseDeListaEDetalhe });
    this.acompanharALargura();
    this.acompanharOWhatsapp();
    this.cobranca.carregar();
    this.uso.carregar();
    // O tema do painel (spec T): o padrão já na abertura, o do cliente quando a identidade responder; sai junto com o casco
    this.iniciarOTema();
    this.carregarOResponsavelDoAcesso();
    // O logo da clínica (P3): baixa quando o painel diz que há, e de novo se o painel mudar
    effect(() => {
      const temLogo = this.painel()?.cliente?.tem_logo;
      untracked(() => (temLogo ? this.identidade.carregarLogo() : this.identidade.soltar()));
    });
    // O contador do "Esperando você" só existe para quem pode ver a fila
    effect(() => {
      const ativo = this.painelService.temNoMenu('esperando');
      untracked(() => this.aguardando.acompanhar(ativo));
    });
    this.destroyRef.onDestroy(() => {
      this.aguardando.acompanhar(false);
      this.cobranca.limpar();
      this.uso.limpar();
      this.identidade.soltar();
      this.tema.limpar();
      this.documento.documentElement.removeAttribute(ATRIBUTO_DO_PORTAL);
    });
  }

  // U6: no "ver como" o tema do cliente fica guardado com o acesso (sessionStorage da aba); a aba recarregada ou já encerrada nasce com ele em vez de piscar no claro
  private iniciarOTema(): void {
    if (this.auth.emModoAcesso()) {
      const guardado = this.auth.temaDoAcesso();
      this.tema.aplicar(temaValido(guardado) ? guardado : TEMA_PADRAO);
      // Encerrado, nada é pedido ao servidor: o tema guardado é o que vale
      if (!this.auth.acessoEncerrado()) this.tema.iniciar();
      effect(() => {
        const atual = this.tema.tema();
        // Só o tema que veio da identidade do cliente: nunca o padrão de abertura nem o de uma leitura que falhou
        if (atual && this.tema.daIdentidade()) untracked(() => this.auth.guardarTemaDoAcesso(atual));
      });
      return;
    }
    this.tema.iniciar();
  }

  // U8: no "ver como" o nome e o e-mail do responsável vêm dos dados cadastrais da conta
  private carregarOResponsavelDoAcesso(): void {
    effect(() => {
      if (this.auth.emModoAcesso() && !this.auth.acessoEncerrado() && this.painelService.temNoMenu('conta')) {
        untracked(() => this.dadosCadastrais.carregar());
      }
    });
  }

  // U6: "Voltar à ficha do cliente" na tela de encerrado: esquece o que a aba guardava do acesso e leva esta aba à ficha (recarrega o painel da equipe, que usa a sessão dela na localStorage)
  protected voltarAFicha(): void {
    const endereco = this.enderecoDaFicha();
    this.auth.esquecerAcesso();
    this.navegarParaFora(endereco);
  }

  protected enderecoDaFicha(): string {
    const id = this.auth.clienteDoAcesso();
    return this.local.prepareExternalUrl(id ? '/equipe/clientes/' + id : '/equipe/clientes');
  }

  // O shell já relê os números a cada 15 s (só para quem tem Meu WhatsApp no menu) para a faixa "desconectado" aparecer e sumir sozinha
  private acompanharOWhatsapp(): void {
    effect((limpar) => {
      if (!this.painelService.temNoMenu('whatsapp')) return;
      untracked(() => this.numeros.carregar(true));
      const assinatura = interval(INTERVALO_DO_WHATSAPP_MS).subscribe(() =>
        this.numeros.carregar(true),
      );
      limpar(() => assinatura.unsubscribe());
    });
  }

  private acompanharALargura(): void {
    if (typeof matchMedia !== 'function') return;
    const consulta = matchMedia(MEDIA_ESTREITA);
    this.estreita.set(consulta.matches);
    const ouvinte = (e: { matches: boolean }) => this.estreita.set(e.matches);
    consulta.addEventListener('change', ouvinte);
    this.destroyRef.onDestroy(() => consulta.removeEventListener('change', ouvinte));
  }

  protected fecharMais(): void {
    this.maisAberto.set(false);
  }

  // Esc fecha o menu da pessoa (Q4, N13: o foco volta ao botão do nome) e o "Mais" (o foco volta ao botão da barra). Ouvido no documento: o foco pode estar fora do casco
  protected aoApertarEsc(): void {
    if (this.pessoaAberta()) {
      this.pessoaAberta.set(false);
      this.raiz.nativeElement.querySelector<HTMLElement>('[data-pessoa]')?.focus();
    }
    if (!this.maisAberto()) return;
    this.maisAberto.set(false);
    document.querySelector<HTMLElement>('[data-menu="barra"] [data-item="mais"]')?.focus();
  }

  protected fecharPessoaFora(evento: Event): void {
    if (!this.pessoaAberta()) return;
    const alvo = evento.target as Element | null;
    if (!alvo?.closest?.('[data-pessoa-caixa]')) this.pessoaAberta.set(false);
  }

  // D18: a equipe que olha o painel do cliente abre as telas dela, no mesmo cliente.
  protected irParaAsTelasDaEquipe(): void {
    this.painelService.telasDaEquipe.set(true);
    void this.router.navigateByUrl('/');
  }
}
