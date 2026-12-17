import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  computed,
  effect,
  HostListener,
  Injector,
  afterNextRender,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { DatePipe, NgTemplateOutlet } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter, map } from 'rxjs';
import { AguardandoService } from '../atendimento/aguardando.service';
import { AtualizacoesService } from '../equipe/atualizacoes.service';
import { CadastrosAguardandoService } from '../equipe/cadastros-aguardando.service';
import { LeadsNovosService } from '../equipe/leads/leads.service';
import { EsperandoContadorService } from '../equipe/esperando-contador.service';
import { AuthService, MOTIVO_RENOVAR, NAVEGAR_PARA_FORA, voltaInterna } from '../core/auth.service';
import { ROTAS_SO_PESSOAL } from '../core/perfil.guard';
import { MarcaService, nomeDaMarca } from '../core/marca.service';
import { StatusService, perfilDoStatus } from '../core/status.service';
import { EstadoEvolution, FuncaoPainel, PerfilInstalacao } from '../core/api';
import { EuService } from '../core/eu.service';
import { naMesmaBaseDeListaEDetalhe, rolarAoNavegar } from '../core/rolagem-ao-navegar';
import { mensagemErro } from '../shared/erro';
import { Ajuda } from '../shared/ajuda/ajuda';
import { TemaService } from '../cliente/tema.service';

// Spec 33: abaixo de 48rem o topo troca administração e sessão pelo menu "Conta".
const MEDIA_ESTREITA = '(max-width: 47.999rem)';

// Spec 40, D9: rótulo curto no topo (a 360 px o estado longo disputava espaço); o longo vai no title.
const ROTULO_ESTADO: Record<EstadoEvolution, string> = {
  open: 'WhatsApp ok',
  connecting: 'WhatsApp conectando',
  close: 'WhatsApp fora',
  indisponivel: 'WhatsApp fora',
};
const DESCRICAO_ESTADO: Record<EstadoEvolution, string> = {
  open: 'WhatsApp conectado',
  connecting: 'WhatsApp conectando',
  close: 'WhatsApp desconectado',
  indisponivel: 'WhatsApp: serviço de conexão indisponível',
};

// Variante do otz-tag por estado; o texto ao lado diz o estado (nunca só a cor).
const TAG_ESTADO: Record<EstadoEvolution, string> = {
  open: 'otz-tag--concluido',
  connecting: 'otz-tag--andamento',
  close: 'otz-tag--erro',
  indisponivel: 'otz-tag--erro',
};

interface ItemDoMenu {
  rota: string;
  rotulo: string;
  // Classe do PrimeIcons (pi-*)
  icone: string;
  // Mostra o contador da fila "Aguardando colaborador" (spec 07).
  contador?: boolean;
  // Spec 10: só no PESSOAL; no ATENDIMENTO não tem efeito (o guard das rotas também barra).
  soPessoal?: boolean;
  // Spec 13: a função que a tela pede; com nenhum, o item some. Sem função: qualquer sessão.
  funcao?: FuncaoPainel;
  // Spec 38, D1: o rótulo curto, embaixo do ícone no trilho estreito (abaixo de 1024 px).
  curto?: string;
  // Spec 13: só o administrador (Usuários e Auditoria).
  master?: boolean;
  // Spec U3 (CAU3.2): mostra quantos cadastros aguardam a aprovação da equipe.
  contadorCadastros?: boolean;
  // Spec LD, LD4: o contador dos leads do site em "novo"
  contadorLeads?: boolean;
  // Spec U5 (CAU5.24.1): mostra quantas conversas esperam a equipe, em todos os clientes.
  contadorEsperando?: boolean;
  // Spec H: o selo "Novo" com quantas atualizações o membro ainda não viu.
  seloAtualizacoes?: boolean;
  // Spec U3 (CAU3.1): o item só aparece com esta chave ligada em /api/status.recursos; desligada, a tela daria 404 na API.
  recurso?: 'suporte';
  // Spec O1: o item mora no grupo "Deu Retorno (demonstração)" da barra
  demonstracao?: boolean;
  // Spec O, O6 (D8): o item tem aba equivalente na ficha do cliente. Some para o administrador (a equipe, a quem a ficha serve); quem não é administrador não alcança a ficha e continua vendo o item
  naFicha?: boolean;
  // Spec menu-compacto: o grupo recolhível da equipe a que o item pertence (id em GRUPOS_DA_EQUIPE)
  grupo?: string;
}

// Spec menu-compacto (DMN1): os grupos recolhíveis do bloco "Deu Retorno" (a equipe); "Sistema" é o quarto, no fim da barra.
interface GrupoDoMenu {
  id: string;
  rotulo: string;
  // Rótulo curto, embaixo do ícone no trilho estreito
  curto: string;
  icone: string;
  itens: ItemDoMenu[];
}
const GRUPOS_DA_EQUIPE = [
  { id: 'atendimento-ia', rotulo: 'Atendimento e IA', curto: 'Atend.', icone: 'pi-headphones' },
  { id: 'clientes-cobranca', rotulo: 'Clientes e cobrança', curto: 'Clientes', icone: 'pi-building' },
  { id: 'equipe-painel', rotulo: 'Equipe', curto: 'Equipe', icone: 'pi-users' },
];
const ID_SISTEMA = 'sistema';
// A escolha aberto/fechado de cada grupo, lembrada no navegador (só o que a pessoa clicou)
const CHAVE_GRUPOS = 'assistente.menu-grupos';

function lerEscolhaDosGrupos(): Record<string, boolean> {
  try {
    const bruto = JSON.parse(localStorage.getItem(CHAVE_GRUPOS) ?? 'null') as unknown;
    if (!bruto || typeof bruto !== 'object' || Array.isArray(bruto)) return {};
    return Object.fromEntries(Object.entries(bruto).filter(([k, v]) => k !== ID_SISTEMA && typeof v === 'boolean')) as Record<string, boolean>;
  } catch {
    return {};
  }
}

function gravarEscolhaDosGrupos(escolha: Record<string, boolean>): void {
  try {
    localStorage.setItem(CHAVE_GRUPOS, JSON.stringify(escolha));
  } catch {
    // sem armazenamento (modo privado, cota): a escolha vale só nesta aba
  }
}

// Só no perfil ATENDIMENTO (/api/status.perfil), no topo: é a tela principal dessa instalação.
// Spec 38, D2: a ordem é Visão geral, Números, Atendimento, Aguardando, Sugestões da IA, Envio em massa,
// Conversas (técnico) e Documentação; Logs, Usuários e Auditoria vão para o grupo Administração.
const ITEM_VISAO_GERAL: ItemDoMenu = {
  rota: '/atendimento/indicadores',
  rotulo: 'Visão geral',
  curto: 'Geral',
  icone: 'pi-chart-bar',
  funcao: 'atendimento_indicadores',
};
const ITENS_ATENDIMENTO: ItemDoMenu[] = [
  { rota: '/atendimento', rotulo: 'Atendimento', curto: 'Atend.', icone: 'pi-headphones', funcao: 'atendimento_conversas' },
  {
    rota: '/atendimento/aguardando',
    rotulo: 'Esperando a equipe',
    curto: 'Fila',
    icone: 'pi-clock',
    contador: true,
    funcao: 'atendimento_fila',
  },
  {
    rota: '/atendimento/sombra',
    rotulo: 'Sugestões da IA',
    curto: 'Sugest.',
    icone: 'pi-eye',
    funcao: 'atendimento_sombra',
  },
  // Spec 26: só no ATENDIMENTO, com a função atendimento_envio_massa. Spec O5: volta ao menu; para o usuário de um cliente a função só existe se a equipe a liberou (o painel do cliente tem o
  // próprio item), e a equipe a vê no grupo da demonstração e opera a dos clientes na aba Envio em massa da ficha
  {
    rota: '/atendimento/envios',
    rotulo: 'Envio em massa',
    curto: 'Envios',
    icone: 'pi-send',
    funcao: 'atendimento_envio_massa',
  },
];

// Spec U5, U24 (CAU5.24.7): o grupo "Sistema" (recolhido), no fim da barra do ATENDIMENTO. Usuários saiu: vive em Pessoas (/equipe/pessoas). "Conversas (técnico)" fica no grupo,
// com a função que a tela pede; Documentação é de todos; Logs, com a função; Auditoria, só do administrador.
const ITENS_SISTEMA: ItemDoMenu[] = [
  { rota: '/conversas', rotulo: 'Conversas (técnico)', curto: 'Técnico', icone: 'pi-comments', funcao: 'conversas' },
  { rota: '/docs', rotulo: 'Documentação', curto: 'Docs', icone: 'pi-book' },
  { rota: '/logs', rotulo: 'Logs', curto: 'Logs', icone: 'pi-list', funcao: 'logs' },
  { rota: '/auditoria', rotulo: 'Auditoria', curto: 'Auditoria', icone: 'pi-history', master: true },
];

// Spec U3, D12: o grupo "Deu Retorno", só para o administrador (a equipe) no ATENDIMENTO. Clientes só com a chave do suporte ligada; Cadastros leva o contador dos que
// aguardam a aprovação; Planos e preços e a Prévia da régua não têm chave própria (as rotas respondem sempre; só as do Asaas dão 404 com a chave dele desligada).
// "Novo cliente" e "Registrar aceite" são botões da tela de Clientes.
const ITENS_DEU_RETORNO: ItemDoMenu[] = [
  { rota: '/equipe/clientes', grupo: 'clientes-cobranca', rotulo: 'Clientes', curto: 'Clientes', icone: 'pi-building', master: true, recurso: 'suporte' },
  // Spec O, O4 (CAO4.1): a fila única de conversas esperando a equipe, de todos os clientes
  { rota: '/equipe/esperando', grupo: 'atendimento-ia', rotulo: 'Esperando a equipe', curto: 'Fila geral', icone: 'pi-clock', master: true, contadorEsperando: true },
  { rota: '/equipe/cadastros', grupo: 'clientes-cobranca', rotulo: 'Cadastros', curto: 'Cadastros', icone: 'pi-inbox', master: true, contadorCadastros: true },
  // Spec LD, LD4: quem deixou o contato no site; leva o contador dos novos
  { rota: '/equipe/leads', grupo: 'clientes-cobranca', rotulo: 'Leads do site', curto: 'Leads', icone: 'pi-users', master: true, contadorLeads: true },
  { rota: '/equipe/planos', grupo: 'clientes-cobranca', rotulo: 'Planos e preços', curto: 'Planos', icone: 'pi-tag', master: true },
  { rota: '/equipe/cobranca/previa', grupo: 'clientes-cobranca', rotulo: 'Prévia dos avisos de cobrança', curto: 'Avisos', icone: 'pi-calendar', master: true },
  // Spec H: o que mudou no sistema, com o selo "Novo"
  { rota: '/equipe/atualizacoes', grupo: 'equipe-painel', rotulo: 'Atualizações', curto: 'Novidades', icone: 'pi-megaphone', master: true, seloAtualizacoes: true },
  // Spec T2 (K3: junto do bloco da equipe): a paleta do painel da equipe
  { rota: '/equipe/cores', grupo: 'equipe-painel', rotulo: 'Cores do painel', curto: 'Cores', icone: 'pi-palette', master: true },
  // Spec I2: Configurações › IA (regras fixas, modelos de segmento e ajustes padrão)
  { rota: '/equipe/ia', grupo: 'atendimento-ia', rotulo: 'Configurações da IA', curto: 'IA', icone: 'pi-sliders-h', master: true },
  // Spec U5, U24: Pessoas (a equipe do Deu Retorno e os usuários da conta da instalação); "Quem pode publicar a IA" (I2) abre de dentro dela. O servidor recusa quem não é o dono com 403 "administrador"
  { rota: '/equipe/pessoas', grupo: 'equipe-painel', rotulo: 'Pessoas', curto: 'Pessoas', icone: 'pi-users', master: true },
  // Spec O5: as funções extras de cada cliente (liga/desliga com motivo)
  { rota: '/equipe/acessos', grupo: 'clientes-cobranca', rotulo: 'Acessos do cliente', curto: 'Acessos', icone: 'pi-lock-open', master: true },
];

const ROTULO_PERFIL: Record<PerfilInstalacao, string> = {
  PESSOAL: 'Pessoal',
  ATENDIMENTO: 'Atendimento',
};

const PERFIS: { valor: PerfilInstalacao; rotulo: string }[] = [
  { valor: 'PESSOAL', rotulo: ROTULO_PERFIL.PESSOAL },
  { valor: 'ATENDIMENTO', rotulo: ROTULO_PERFIL.ATENDIMENTO },
];

function textoErroPasse(e: unknown, rotulo: string): string {
  const inicio = `Não foi possível abrir o painel ${rotulo}`;
  if (e instanceof HttpErrorResponse) {
    if (e.status === 0) return `${inicio}: sem conexão com o servidor. Tente de novo.`;
    // O 401 também leva ao login (auth.interceptor.ts): a sessão daqui venceu.
    if (e.status === 401) return `${inicio}: a sessão deste painel venceu. Entre de novo.`;
    if (e.status === 404) {
      return `${inicio}: o outro painel não está disponível agora.`;
    }
  }
  // O detail do backend pode ou não terminar em ponto; a frase de ação vem depois.
  const motivo = mensagemErro(e, 'erro no servidor').replace(/[.\s]+$/, '');
  return `${inicio}: ${motivo}. Tente de novo.`;
}

// Spec 40, D4: Conversas primeiro (é o uso diário e a tela inicial do PESSOAL)
const MENU: ItemDoMenu[] = [
  { rota: '/conversas', rotulo: 'Conversas', curto: 'Conversas', icone: 'pi-comments', funcao: 'conversas' },
  { rota: '/agentes', rotulo: 'Agentes', curto: 'Agentes', icone: 'pi-microchip-ai', soPessoal: true, funcao: 'agentes' },
  { rota: '/servicos', rotulo: 'Serviços', curto: 'Serviços', icone: 'pi-server', soPessoal: true, funcao: 'servicos' },
  { rota: '/numeros', rotulo: 'Números', curto: 'Números', icone: 'pi-mobile', funcao: 'numeros' },
  { rota: '/custos', rotulo: 'Custos', curto: 'Custos', icone: 'pi-dollar', soPessoal: true, funcao: 'custos' },
  { rota: '/docs', rotulo: 'Documentação', curto: 'Docs', icone: 'pi-book' },
];

// Comuns aos dois perfis: é o menu enquanto o perfil não chegou, com o status em erro ou com um
// perfil fora do contrato. Assim nada aparece e some depois.
const MENU_COMUM = MENU.filter((item) => !item.soPessoal);
// Spec 29: no ATENDIMENTO, Conversas é a visão técnica, ao lado do menu Atendimento (o mesmo rótulo
// do catálogo de permissões).
const ITEM = (rota: string) => MENU.find((item) => item.rota === rota)!;
// Spec O1: tudo o que opera os números da instalação fica sob "Deu Retorno (demonstração)"; Documentação fica solta.
const MENU_ATENDIMENTO: ItemDoMenu[] = [
  ...[
    ITEM_VISAO_GERAL,
    ITEM('/numeros'),
    ...ITENS_ATENDIMENTO,
    // Spec O, O6 (D8): o que tem aba na ficha (Indicadores, WhatsApp e IA, Conversas, Qualidade da IA, Envio em massa e, no menu geral, a fila de todos os clientes) some para o administrador; sem eles
    // o grupo some inteiro (spec U5, U24: "Conversas (técnico)" e Documentação foram para o grupo Sistema)
  ].map((item) => ({ ...item, demonstracao: true, naFicha: true })),
];

// Spec 18: telas já no design system do Otimiza. As outras continuam com o próprio espaçamento e a
// largura de antes dentro da casca nova, até a spec de redesign de cada uma. Comparação por prefixo:
// '/atendimento' cobre todas as telas do ATENDIMENTO (specs 20 e 21); '/numeros' (spec 21) vale nos
// dois perfis, porque a tela é a mesma. Spec 23: Usuários, Auditoria e Documentação, também nos dois.
// Spec 24a: Agentes e Serviços (só PESSOAL), com os editores das rotas filhas. Spec 24b: Conversas
// (detalhe e Memória nas rotas filhas) e Custos; com elas, nenhuma tela fica legada.
const TELAS_NO_DESIGN_SYSTEM = [
  '/atendimento/indicadores',
  '/atendimento',
  '/numeros',
  '/usuarios',
  '/auditoria',
  '/logs',
  '/docs',
  '/agentes',
  '/servicos',
  '/conversas',
  '/custos',
  // Spec T2: as telas da equipe (/equipe/*) já usam o design system
  '/equipe',
];

function segmentos(rota: string): string[] {
  return rota.split('/').filter(Boolean);
}

// O item ativo é o de rota mais longa que é prefixo da URL: /atendimento/12 ativa "Atendimento" e
// /atendimento/indicadores só "Visão geral". Assim nunca há dois itens ativos.
export function itemAtivo(rotas: string[], caminho: string[]): string | null {
  let melhor: string | null = null;
  let tamanho = 0;
  for (const rota of rotas) {
    const s = segmentos(rota);
    if (s.length > tamanho && s.every((parte, i) => caminho[i] === parte)) {
      melhor = rota;
      tamanho = s.length;
    }
  }
  return melhor;
}

@Component({
  selector: 'app-shell',
  imports: [RouterOutlet, RouterLink, RouterLinkActive, DatePipe, NgTemplateOutlet, Ajuda],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'otz-app' },
  styleUrls: ['./shell.css', './shell-menu.css'],
  template: `
    <header class="otz-topbar">
      <span class="otz-topbar__marca" data-marca>{{ nomeDaMarca() }}</span>
      <div class="otz-topbar__acoes shell__acoes">
        @if (statusService.status(); as s) {
          @if (s.numeros && noAtendimento()) {
            <!-- Spec 33: no ATENDIMENTO a conexão é de cada número; vale no lugar da tag do WhatsApp e da contagem. -->
            <span class="shell__grupo">
              @if (euService.pode('numeros')) {
                <a
                  class="otz-tag otz-tag--pequena shell__tag-link"
                  [class]="tagNumeros()"
                  routerLink="/numeros"
                  data-topo="numeros"
                  title="Abrir Números"
                >
                  <i class="pi pi-mobile" aria-hidden="true"></i>
                  {{ rotuloNumeros() }}
                </a>
              } @else {
                <span class="otz-tag otz-tag--pequena" [class]="tagNumeros()" data-topo="numeros">
                  <i class="pi pi-mobile" aria-hidden="true"></i>
                  {{ rotuloNumeros() }}
                </span>
              }
              <app-ajuda chave="topo.numeros" />
            </span>
          } @else {
            @if (s.evolution.estado) {
              <span class="shell__grupo">
                <span
                  class="otz-tag otz-tag--pequena"
                  [class]="tagEstado()"
                  [attr.data-estado]="s.evolution.estado"
                  [title]="
                    descricaoEstado() +
                    '. ' +
                    (s.ultima_mensagem_em
                      ? 'Última mensagem: ' + (s.ultima_mensagem_em | date: 'dd/MM/yyyy HH:mm')
                      : 'Nenhuma mensagem ainda')
                  "
                >
                  <i class="pi pi-whatsapp" aria-hidden="true"></i>
                  {{ rotuloEstado() }}
                  <span class="otz-sr-only">: {{ descricaoEstado() }}</span>
                </span>
                <app-ajuda chave="topo.whatsapp" />
              </span>
            }
            @if (!estreita()) {
              <span class="otz-kpi__referencia" data-topo="contagem">
                {{ s.conversas.autorizadas }} {{ s.conversas.autorizadas === 1 ? 'autorizada' : 'autorizadas' }}
                ·
                @if (euService.pode('conversas')) {
                  <!-- Spec 40, D9: as pendentes levam à lista já filtrada -->
                  <a
                    class="shell__link"
                    routerLink="/conversas"
                    [queryParams]="{ filtro: 'pendentes' }"
                    data-link-pendentes
                    >{{ s.conversas.pendentes }} {{ s.conversas.pendentes === 1 ? 'pendente' : 'pendentes' }}</a
                  >
                } @else {
                  {{ s.conversas.pendentes }} {{ s.conversas.pendentes === 1 ? 'pendente' : 'pendentes' }}
                }
              </span>
            }
          }
        } @else if (statusService.erro()) {
          <span class="otz-tag otz-tag--erro otz-tag--pequena shell__quebra" data-estado="erro">
            <i class="pi pi-exclamation-circle" aria-hidden="true"></i>
            Status indisponível: o servidor não respondeu, nova tentativa em 30 segundos
          </span>
        } @else if (!noAtendimento()) {
          <!-- Spec U5, U22: no ATENDIMENTO (perfil já sabido pelo <html>) a barra não mostra texto de carregamento -->
          <span class="otz-kpi__referencia">Consultando status…</span>
        }
        @if (outroPainel()) {
          <span class="shell__grupo">
            @if (erroPasse()) {
              <p class="otz-campo__erro shell__erro-passe" role="alert" data-erro="passe" [title]="erroPasse()">
                <i class="pi pi-exclamation-circle" aria-hidden="true"></i>
                <span class="shell__truncado">{{ erroPasse() }}</span>
              </p>
            }
            <span class="otz-segmentado" role="group" aria-label="Painel" data-seletor="perfil">
              @for (p of perfis; track p.valor) {
                <button
                  type="button"
                  class="otz-segmentado__opcao"
                  [attr.aria-pressed]="perfilAtual() === p.valor"
                  [attr.data-perfil]="p.valor"
                  [disabled]="indoParaOutro()"
                  (click)="irPara(p.valor)"
                >
                  {{ p.rotulo }}
                </button>
              }
            </span>
            <app-ajuda chave="topo.perfil" />
          </span>
        }
        @if (estreita()) {
          <!-- Spec 33: em tela estreita, administração e sessão ficam num menu só. -->
          <!-- TODO(design-system): menu suspenso (docs/pendencias.md, seção 10). -->
          <div class="shell__conta">
            <button
              type="button"
              class="otz-botao otz-botao--secundario"
              id="shell-conta-botao"
              data-conta-botao
              aria-haspopup="true"
              aria-controls="shell-conta-painel"
              [attr.aria-expanded]="contaAberta()"
              (click)="alternarConta()"
              (keydown.arrowdown)="abrirContaComFoco($event)"
            >
              <i class="pi pi-user" aria-hidden="true"></i>Conta
            </button>
            @if (contaAberta()) {
              <div
                class="shell__conta-painel"
                id="shell-conta-painel"
                data-conta-painel
                (keydown)="aoTeclarNoMenu($event)"
              >
                @if (euService.eu()?.tipo === 'master' && !noAtendimento()) {
                  <a class="shell__conta-item" routerLink="/usuarios" (click)="fecharConta()">
                    <i class="pi pi-users" aria-hidden="true"></i>Usuários
                  </a>
                  <a class="shell__conta-item" routerLink="/auditoria" (click)="fecharConta()">
                    <i class="pi pi-history" aria-hidden="true"></i>Auditoria
                  </a>
                }
                <!-- Spec C1: a equipe cria clientes (só ATENDIMENTO); qualquer usuário vê os termos -->
                @if (euService.eu()?.tipo === 'master' && noAtendimento()) {
                  <a class="shell__conta-item" routerLink="/equipe/clientes/novo" (click)="fecharConta()">
                    <i class="pi pi-user-plus" aria-hidden="true"></i>Novo cliente
                  </a>
                  @if (statusService.status()?.recursos?.suporte === true) {
                    <a class="shell__conta-item" routerLink="/equipe/clientes" (click)="fecharConta()">
                      <i class="pi pi-building" aria-hidden="true"></i>Clientes
                    </a>
                  }
                  <a class="shell__conta-item" routerLink="/equipe/cadastros" (click)="fecharConta()">
                    <i class="pi pi-inbox" aria-hidden="true"></i>Cadastros
                  </a>
                  <a class="shell__conta-item" routerLink="/equipe/cores" (click)="fecharConta()">
                    <i class="pi pi-palette" aria-hidden="true"></i>Cores do painel
                  </a>
                }
                @if (noAtendimento()) {
                  <a class="shell__conta-item" routerLink="/conta/termos" (click)="fecharConta()">
                    <i class="pi pi-file" aria-hidden="true"></i>Termos
                  </a>
                }
                @if (euService.eu() !== null && euService.pode('logs') && !noAtendimento()) {
                  <a class="shell__conta-item" routerLink="/logs" (click)="fecharConta()">
                    <i class="pi pi-list" aria-hidden="true"></i>Logs
                  </a>
                }
                <div class="shell__conta-sessao" data-topo="sessao">
                  @if (euService.eu(); as eu) {
                    <strong data-quem>
                      <span class="otz-sr-only">Logado como</span>
                      {{ eu.tipo === 'master' ? 'Administrador' : eu.nome }}
                    </strong>
                    @if (eu.tipo === 'usuario' && eu.login) {
                      <span data-login>{{ eu.login }}</span>
                    }
                  }
                  <span class="shell__sessao-acoes">
                    @if (euService.eu()?.tipo === 'usuario') {
                      <a class="shell__link" routerLink="/senha" (click)="fecharConta()">Trocar senha</a>
                    }
                    <button type="button" class="shell__link" data-sair (click)="fecharConta(); auth.sair()">
                      Sair
                    </button>
                  </span>
                </div>
              </div>
            }
          </div>
        } @else {
        @if (!noAtendimento() && (euService.eu()?.tipo === 'master' || (euService.eu() !== null && euService.pode('logs')))) {
            <!-- Spec 13: Usuários e Auditoria só para o administrador. Spec 30: Logs também para quem tem a função. -->
            <nav class="shell__grupo" aria-label="Administração do painel">
              @if (euService.eu()?.tipo === 'master') {
                <a
                  class="otz-botao otz-botao--icone"
                  routerLink="/usuarios"
                  routerLinkActive
                  ariaCurrentWhenActive="page"
                  aria-label="Usuários"
                  title="Usuários"
                >
                  <i class="pi pi-users" aria-hidden="true"></i>
                </a>
                <a
                  class="otz-botao otz-botao--icone"
                  routerLink="/auditoria"
                  routerLinkActive
                  ariaCurrentWhenActive="page"
                  aria-label="Auditoria"
                  title="Auditoria"
                >
                  <i class="pi pi-history" aria-hidden="true"></i>
                </a>
              }
              <a
                class="otz-botao otz-botao--icone"
                routerLink="/logs"
                routerLinkActive
                ariaCurrentWhenActive="page"
                aria-label="Logs"
                title="Logs"
              >
                <i class="pi pi-list" aria-hidden="true"></i>
              </a>
            </nav>
          }
          <div class="otz-topbar__perfil" data-topo="sessao">
            @if (euService.eu(); as eu) {
              <strong data-quem>
                <span class="otz-sr-only">Logado como</span>
                {{ eu.tipo === 'master' ? 'Administrador' : eu.nome }}
              </strong>
              @if (eu.tipo === 'usuario' && eu.login) {
                <span data-login>{{ eu.login }}</span>
              }
            }
            <span class="shell__sessao-acoes">
              @if (noAtendimento()) {
                <!-- Spec U3, CAU3.4: os termos também na barra larga (antes só havia no menu Conta da tela estreita) -->
                <a class="shell__link" routerLink="/conta/termos" data-termos>Termos</a>
              }
              @if (euService.eu()?.tipo === 'usuario') {
                <a class="shell__link" routerLink="/senha">Trocar senha</a>
              }
              <button type="button" class="shell__link" data-sair (click)="auth.sair()">Sair</button>
            </span>
          </div>
        }
      </div>
    </header>

    <aside class="otz-sidebar">
      <nav class="shell__menu" aria-label="Seções do painel">
        @if (deuRetorno().length) {
          <!-- Spec U3, D12 e K3: o grupo da equipe, no topo da barra. Spec menu-compacto: em grupos recolhíveis por assunto -->
          <div class="shell__equipe" role="group" aria-labelledby="shell-deu-retorno" data-grupo="deu-retorno">
            <span class="shell__grupo-titulo" id="shell-deu-retorno">Deu Retorno</span>
            @for (grupo of gruposDeuRetorno(); track grupo.id) {
              <ng-container *ngTemplateOutlet="grupoRecolhivel; context: { $implicit: grupo }" />
            }
          </div>
        }
        @if (menuDemonstracao().length) {
          <!-- Spec O1: a operação dos números da instalação, que é a conta de demonstração do Deu Retorno -->
          <div class="shell__equipe" role="group" aria-labelledby="shell-demonstracao" data-grupo="demonstracao">
            <span class="shell__grupo-titulo" id="shell-demonstracao">Deu Retorno (demonstração)</span>
            @for (item of menuDemonstracao(); track item.rota) {
              <ng-container *ngTemplateOutlet="itemMenu; context: { $implicit: item }" />
            }
          </div>
        }
        @for (item of menuSolto(); track item.rota) {
          <ng-container *ngTemplateOutlet="itemMenu; context: { $implicit: item }" />
        }
        @if (grupoSistema(); as grupo) {
          <!-- Spec U5, U24: Documentação, Conversas (técnico), Logs e Auditoria, recolhidos, no fim da barra -->
          <ng-container *ngTemplateOutlet="grupoRecolhivel; context: { $implicit: grupo }" />
        }
      </nav>
    </aside>

    <ng-template #grupoRecolhivel let-grupo>
      <div [class]="grupo.id === 'sistema' ? 'shell__administracao' : 'shell__subgrupo'" role="group" [attr.aria-label]="grupo.rotulo" [attr.data-grupo]="grupo.id">
        <button
          type="button"
          class="otz-sidebar__item shell__item shell__grupo-botao"
          [attr.data-grupo-botao]="grupo.id"
          [attr.data-sistema-botao]="grupo.id === 'sistema' ? '' : null"
          [attr.aria-controls]="grupoAberto(grupo.id) ? 'shell-grupo-' + grupo.id : null"
          [attr.aria-expanded]="grupoAberto(grupo.id)"
          [attr.aria-label]="rotuloDoGrupo(grupo)"
          (click)="alternarGrupo(grupo.id)"
        >
          <i class="pi" [class]="grupo.icone" aria-hidden="true"></i>
          <span class="shell__rotulo shell__rotulo--longo">{{ grupo.rotulo }}</span>
          <span class="shell__rotulo shell__rotulo--curto">{{ grupo.curto }}</span>
          <!-- DMN4: fechado, o título leva as marcas dos itens (Esperando a equipe, Cadastros, Novo); aberto, ficam nos itens -->
          @if (!grupoAberto(grupo.id)) {
            @for (marca of marcasDoGrupo(grupo); track marca.chave) {
              <span class="otz-tag otz-tag--pequena shell__contador shell__contador-grupo" [class]="marca.classe" [attr.data-contador-grupo]="marca.chave" aria-hidden="true">
                <span class="shell__rotulo--longo">{{ marca.texto }}</span><span class="shell__rotulo--curto">{{ marca.curto ?? marca.texto }}</span>
              </span>
            }
          }
          <i class="pi shell__seta" [class]="grupoAberto(grupo.id) ? 'pi-chevron-up' : 'pi-chevron-down'" aria-hidden="true"></i>
        </button>
        @if (grupoAberto(grupo.id)) {
          <div class="shell__grupo-itens" [id]="'shell-grupo-' + grupo.id">
            @for (item of grupo.itens; track item.rota) {
              <ng-container *ngTemplateOutlet="itemMenu; context: { $implicit: item }" />
            }
          </div>
        }
      </div>
    </ng-template>

    <ng-template #itemMenu let-item>
      <a
        class="otz-sidebar__item shell__item"
        [routerLink]="item.rota"
        [attr.aria-current]="ativo() === item.rota ? 'page' : null"
        [attr.aria-label]="rotuloDoItem(item)"
        [title]="rotuloDoItem(item)"
      >
        <i class="pi" [class]="item.icone" aria-hidden="true"></i>
        <!-- Spec 38, D1: o rótulo é visível; a partir de 1024 px o inteiro, abaixo o curto -->
        <span class="shell__rotulo shell__rotulo--longo" aria-hidden="true">{{ item.rotulo }}</span>
        <span class="shell__rotulo shell__rotulo--curto" aria-hidden="true">{{ item.curto ?? item.rotulo }}</span>
        @if (item.contadorCadastros && cadastros.temFila()) {
          <span class="otz-tag otz-tag--erro otz-tag--pequena shell__contador" data-contador="cadastros" aria-hidden="true">
            {{ cadastros.total() }}
          </span>
        }
        @if (item.contadorLeads && leadsNovos.temNovos()) {
          <span class="otz-tag otz-tag--erro otz-tag--pequena shell__contador" data-contador="leads" aria-hidden="true">
            {{ leadsNovos.total() }}
          </span>
        }
        @if (item.contadorEsperando && esperando.temFila()) {
          <span class="otz-tag otz-tag--erro otz-tag--pequena shell__contador" data-contador="esperando" aria-hidden="true">
            {{ esperando.total() }}
          </span>
        }
        @if (item.seloAtualizacoes && atualizacoes.novas() > 0) {
          <span class="otz-tag otz-tag--novo otz-tag--pequena shell__contador" data-contador="atualizacoes" aria-hidden="true">
            Novo {{ atualizacoes.novas() }}
          </span>
        }
        @if (item.contador && aguardando.temFila()) {
          <!-- TODO(design-system): contador no item do menu -->
          <span class="otz-tag otz-tag--erro otz-tag--pequena shell__contador" data-contador="aguardando" aria-hidden="true">
            {{ aguardando.total() }}
          </span>
        }
      </a>
    </ng-template>

    <main class="otz-conteudo shell__conteudo" [class.shell__conteudo--legado]="!telaNoDesignSystem()">
      @if (auth.vaiExpirar()) {
        <!-- Spec 41 D5: "Continuar conectado" renova a sessão no lugar; se falhar, leva ao login -->
        <div class="otz-mensagem otz-mensagem--alerta" role="alert" data-aviso-sessao>
          <i class="pi pi-clock" aria-hidden="true"></i>
          <span>Sua sessão vai expirar.</span>
          <button class="otz-botao otz-botao--secundario" type="button" data-continuar-conectado [disabled]="auth.renovando()" (click)="continuarConectado()">
            Continuar conectado
          </button>
        </div>
      }
      <router-outlet />
    </main>
  `,
})
export class Shell {
  protected readonly auth = inject(AuthService);
  protected readonly statusService = inject(StatusService);
  protected readonly euService = inject(EuService);
  protected readonly aguardando = inject(AguardandoService);
  protected readonly cadastros = inject(CadastrosAguardandoService);
  protected readonly leadsNovos = inject(LeadsNovosService);
  protected readonly esperando = inject(EsperandoContadorService);
  protected readonly atualizacoes = inject(AtualizacoesService);
  private readonly router = inject(Router);
  private readonly injector = inject(Injector);
  private readonly tema = inject(TemaService);
  private readonly marca = inject(MarcaService);
  // Spec U5, U22: o perfil vem do status e, enquanto ele não chega, do que o servidor escreveu no <html> (ATENDIMENTO); sem sessão, nenhum
  private readonly perfil = computed(() =>
    this.auth.autenticado() ? (perfilDoStatus(this.statusService.status()) ?? (this.marca.perfil() === 'ATENDIMENTO' ? 'ATENDIMENTO' : null)) : null,
  );
  // Só o ATENDIMENTO conhecido pelo atributo, sem status e sem /api/eu: a barra fica neutra (sem marca nem itens) até o papel chegar
  protected readonly carregandoOPapel = computed(
    () => this.auth.autenticado() && this.statusService.status() === null && this.marca.perfil() === 'ATENDIMENTO' && this.euService.eu() === null
      // Com o status e o /api/eu em falha o estado neutro acaba: volta ao menu comum e à marca, em vez de ficar em branco
      && !this.euService.falhou() && !this.statusService.erro(),
  );
  protected readonly noAtendimento = computed(() => this.perfil() === 'ATENDIMENTO');
  protected readonly nomeDaMarca = computed(() => (this.carregandoOPapel() ? '' : nomeDaMarca(this.perfil())));
  protected readonly menu = computed(() => {
    const perfil = this.perfil();
    if (this.carregandoOPapel()) return [];
    const doPerfil = perfil === 'ATENDIMENTO' ? MENU_ATENDIMENTO : perfil === 'PESSOAL' ? MENU : MENU_COMUM;
    // Spec 13: lido aqui para o computed acompanhar o /api/eu
    this.euService.eu();
    const administrador = this.euService.eu()?.tipo === 'master';
    return doPerfil.filter((item) => !(item.naFicha && administrador) && (!item.funcao || this.euService.pode(item.funcao)));
  });
  protected readonly menuDemonstracao = computed(() => this.menu().filter((item) => item.demonstracao));
  protected readonly menuSolto = computed(() => this.menu().filter((item) => !item.demonstracao));
  // Spec U5, U24: o grupo "Sistema", só no ATENDIMENTO e depois de saber quem entrou; Auditoria só para o administrador, os demais com a função de sempre.
  protected readonly sistema = computed(() => {
    if (this.perfil() !== 'ATENDIMENTO' || this.carregandoOPapel()) return [];
    this.euService.eu();
    return ITENS_SISTEMA.filter((item) =>
      item.master
        ? this.euService.eu()?.tipo === 'master'
        : (item.funcao !== 'logs' || this.euService.eu() !== null) && (!item.funcao || this.euService.pode(item.funcao)),
    );
  });
  // Spec U3, D12: o grupo "Deu Retorno" (a equipe), no ATENDIMENTO e só para o administrador; cada item com a chave dele ligada.
  protected readonly deuRetorno = computed(() => {
    if (this.perfil() !== 'ATENDIMENTO' || this.euService.eu()?.tipo !== 'master') return [];
    const recursos = this.statusService.status()?.recursos;
    return ITENS_DEU_RETORNO.filter((item) => !item.recurso || recursos?.[item.recurso] === true);
  });
  // Spec menu-compacto (CAMN.2): os grupos da equipe; um grupo sem itens (ex.: Clientes sem a chave do suporte) não aparece
  protected readonly gruposDeuRetorno = computed<GrupoDoMenu[]>(() =>
    GRUPOS_DA_EQUIPE.map((g) => ({ ...g, itens: this.deuRetorno().filter((item) => item.grupo === g.id) })).filter((g) => g.itens.length),
  );
  protected readonly grupoSistema = computed<GrupoDoMenu | null>(() =>
    this.sistema().length ? { id: ID_SISTEMA, rotulo: 'Sistema', curto: 'Sistema', icone: 'pi-cog', itens: this.sistema() } : null,
  );

  // Segmentos da URL atual, sem query nem fragmento
  private readonly caminho = toSignal(
    this.router.events.pipe(
      filter((e) => e instanceof NavigationEnd),
      map(() => this.caminhoAtual()),
    ),
    { initialValue: this.caminhoAtual() },
  );
  protected readonly ativo = computed(() =>
    itemAtivo(
      [...this.menu(), ...this.deuRetorno(), ...this.sistema()].map((item) => item.rota),
      this.caminho(),
    ),
  );
  // Spec menu-compacto (DMN3): o grupo da rota ativa abre sozinho; a escolha de quem clicou (lembrada no navegador) vale sobre a regra
  private readonly grupoDaRota = computed(() => {
    const grupos = [...this.gruposDeuRetorno(), ...(this.grupoSistema() ? [this.grupoSistema()!] : [])];
    return grupos.find((g) => g.itens.some((item) => item.rota === this.ativo()))?.id ?? null;
  });
  // Só os grupos da equipe têm memória no navegador; o Sistema (de todos, inclusive o usuário comum) fica de fora e volta à regra a cada navegação
  private readonly escolhaDosGrupos = signal<Record<string, boolean>>(lerEscolhaDosGrupos());
  private readonly escolhaDoSistema = signal<boolean | null>(null);
  protected readonly telaNoDesignSystem = computed(() => itemAtivo(TELAS_NO_DESIGN_SYSTEM, this.caminho()) !== null);

  // --- Topo em tela estreita (spec 33) ---

  private readonly destroyRef = inject(DestroyRef);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  protected readonly estreita = signal(false);
  protected readonly contaAberta = signal(false);

  constructor() {
    // Spec U5, U2: trocar de página abre no topo; voltar do navegador restaura a posição. Lista com detalhe e abas na mesma página (BASES_DE_LISTA_E_DETALHE)
    // ficam de fora: a tela guarda ou mantém a própria rolagem.
    rolarAoNavegar(() => this.host.nativeElement.querySelector<HTMLElement>('main.shell__conteudo'), { ignorar: naMesmaBaseDeListaEDetalhe });
    const consulta = typeof window.matchMedia === 'function' ? window.matchMedia(MEDIA_ESTREITA) : null;
    if (consulta) {
      this.estreita.set(consulta.matches);
      const mudou = (e: MediaQueryListEvent) => {
        this.estreita.set(e.matches);
        if (!e.matches) this.contaAberta.set(false);
      };
      consulta.addEventListener('change', mudou);
      this.destroyRef.onDestroy(() => consulta.removeEventListener('change', mudou));
    }
    // Navegar fecha o menu
    this.router.events
      .pipe(
        filter((e) => e instanceof NavigationEnd),
        takeUntilDestroyed(),
      )
      .subscribe(() => {
        this.contaAberta.set(false);
        // O Sistema não tem memória: volta à regra da rota ativa a cada navegação (como antes)
        this.escolhaDoSistema.set(null);
        this.reabrirGrupoDaRota();
      });
    // DMN3: entrar na rota de um grupo que a pessoa havia fechado o reabre (a escolha de fechado é descartada), a cada navegação (inclusive dentro do mesmo
    // grupo e em rota filha) e quando o menu fica pronto (o grupo da rota só se conhece depois do papel)
    effect(() => {
      this.grupoDaRota();
      untracked(() => this.reabrirGrupoDaRota());
    });
    // O contador da fila só existe no ATENDIMENTO com sessão; ao sair, para de consultar.
    effect(() => {
      // Spec 13: sem a função da fila, o contador nem consulta (o servidor responderia 403)
      const ativo = this.noAtendimento() && this.euService.pode('atendimento_fila');
      untracked(() => this.aguardando.acompanhar(ativo));
    });
    // Spec U3, CAU3.2: o contador de Cadastros só existe para a equipe no ATENDIMENTO; ao sair, para de consultar.
    effect(() => {
      const ativo = this.noAtendimento() && this.euService.eu()?.tipo === 'master';
      untracked(() => this.cadastros.acompanhar(ativo));
    });
    // Spec LD, LD4: o contador dos leads novos só existe para a equipe no ATENDIMENTO; ao sair, para de consultar.
    effect(() => {
      const ativo = this.noAtendimento() && this.euService.eu()?.tipo === 'master';
      untracked(() => this.leadsNovos.acompanhar(ativo));
    });
    // Spec U5, U24: o contador de "Esperando a equipe" (todos os clientes) só existe para a equipe no ATENDIMENTO; ao sair, para de consultar.
    effect(() => {
      const ativo = this.noAtendimento() && this.euService.eu()?.tipo === 'master';
      untracked(() => this.esperando.acompanhar(ativo));
    });
    // Spec H: o selo "Novo" de Atualizações só existe para a equipe no ATENDIMENTO; ao sair, para.
    effect(() => {
      const ativo = this.noAtendimento() && this.euService.eu()?.tipo === 'master';
      untracked(() => this.atualizacoes.acompanhar(ativo));
    });
    // Spec T2: no ATENDIMENTO o casco da equipe usa a marca Deu Retorno (data-tema no <html>, a paleta da instalação); no PESSOAL o atributo nunca existe. Sai junto com o casco.
    effect(() => {
      const atendimento = this.noAtendimento();
      const equipe = this.euService.eu()?.tipo === 'master';
      const eu = this.euService.eu();
      const falhou = this.euService.falhou();
      // Spec U5, U22: enquanto não se sabe quem entrou (eu nulo, sem falha) nada se aplica nem se apaga: a paleta guardada já vale desde o index.html
      if (atendimento && eu === null && !falhou) return;
      untracked(() => (atendimento ? this.tema.iniciarDaEquipe(equipe) : this.tema.limpar()));
    });
    this.destroyRef.onDestroy(() => this.tema.limpar());
    // Spec 10: o ATENDIMENTO pode chegar depois (primeira consulta com erro, guard já liberou); a
    // tela de Agentes, Serviços ou Custos aberta não existe nesse perfil e cai no atendimento.
    effect(() => {
      if (!this.noAtendimento()) return;
      untracked(() => {
        const url = this.router.parseUrl(this.router.url);
        const primeiro = url.root.children['primary']?.segments[0]?.path;
        if (primeiro && ROTAS_SO_PESSOAL.includes(primeiro)) {
          void this.router.navigateByUrl('/atendimento', { replaceUrl: true });
        }
      });
    });
  }

  private reabrirGrupoDaRota(): void {
    const id = this.grupoDaRota();
    const escolha = this.escolhaDosGrupos();
    if (id && escolha[id] === false) {
      const { [id]: _, ...resto } = escolha;
      this.escolhaDosGrupos.set(resto);
      gravarEscolhaDosGrupos(resto);
    }
  }

  protected grupoAberto(id: string): boolean {
    const escolha = id === ID_SISTEMA ? this.escolhaDoSistema() : this.escolhaDosGrupos()[id];
    return escolha ?? this.grupoDaRota() === id;
  }

  protected alternarGrupo(id: string): void {
    if (id === ID_SISTEMA) {
      this.escolhaDoSistema.set(!this.grupoAberto(id));
      return;
    }
    const escolha = { ...this.escolhaDosGrupos(), [id]: !this.grupoAberto(id) };
    this.escolhaDosGrupos.set(escolha);
    gravarEscolhaDosGrupos(escolha);
  }

  // DMN4: as marcas dos itens do grupo (Esperando a equipe, Cadastros, Novo n, fila), para o título do grupo fechado
  protected marcasDoGrupo(grupo: GrupoDoMenu): { chave: string; texto: string; curto?: string; classe: string; rotulo: string }[] {
    const marcas: { chave: string; texto: string; curto?: string; classe: string; rotulo: string }[] = [];
    for (const item of grupo.itens) {
      if (item.contadorEsperando && this.esperando.temFila()) marcas.push({ chave: 'esperando', texto: String(this.esperando.total()), classe: 'otz-tag--erro', rotulo: this.rotuloDoItem(item) });
      if (item.contadorLeads && this.leadsNovos.temNovos()) marcas.push({ chave: 'leads', texto: String(this.leadsNovos.total()), classe: 'otz-tag--erro', rotulo: this.rotuloDoItem(item) });
      if (item.contadorCadastros && this.cadastros.temFila()) marcas.push({ chave: 'cadastros', texto: String(this.cadastros.total()), classe: 'otz-tag--erro', rotulo: this.rotuloDoItem(item) });
      if (item.seloAtualizacoes && this.atualizacoes.novas() > 0) marcas.push({ chave: 'atualizacoes', texto: `Novo ${this.atualizacoes.novas()}`, curto: String(this.atualizacoes.novas()), classe: 'otz-tag--novo', rotulo: this.rotuloDoItem(item) });
    }
    return marcas;
  }

  // O nome do botão do grupo fechado leva as marcas: "Atendimento e IA, Esperando a equipe: 3"
  protected rotuloDoGrupo(grupo: GrupoDoMenu): string | null {
    if (this.grupoAberto(grupo.id)) return null;
    const marcas = this.marcasDoGrupo(grupo);
    return marcas.length ? [grupo.rotulo, ...marcas.map((m) => m.rotulo)].join(', ') : null;
  }

  protected alternarConta(): void {
    this.contaAberta.update((aberta) => !aberta);
    if (this.contaAberta()) this.focarItemDaConta(0);
  }

  // Spec 40, D12: seta para baixo no botão também abre o menu
  protected abrirContaComFoco(evento: Event): void {
    evento.preventDefault();
    if (!this.contaAberta()) this.contaAberta.set(true);
    this.focarItemDaConta(0);
  }

  private itensDaConta(): HTMLElement[] {
    return Array.from(
      this.host.nativeElement.querySelectorAll<HTMLElement>('[data-conta-painel] a, [data-conta-painel] button'),
    );
  }

  // O foco vai ao item depois que o painel aparece
  private focarItemDaConta(indice: number): void {
    afterNextRender(
      { write: () => this.itensDaConta()[indice]?.focus() },
      { injector: this.injector },
    );
  }

  // Setas, Home e End percorrem os itens; Tab fecha o menu e segue o foco normal
  protected aoTeclarNoMenu(evento: KeyboardEvent): void {
    if (evento.key === 'Tab') {
      this.contaAberta.set(false);
      return;
    }
    const itens = this.itensDaConta();
    if (!itens.length) return;
    const atual = itens.indexOf(document.activeElement as HTMLElement);
    let novo: number;
    if (evento.key === 'ArrowDown') novo = (atual + 1) % itens.length;
    else if (evento.key === 'ArrowUp') novo = (atual - 1 + itens.length) % itens.length;
    else if (evento.key === 'Home') novo = 0;
    else if (evento.key === 'End') novo = itens.length - 1;
    else return;
    evento.preventDefault();
    itens[novo].focus();
  }

  protected continuarConectado(): void {
    // Spec 41 D5: renova no lugar, sem navegar nem perder a edição aberta; falhou, o fluxo de antes
    if (this.auth.renovando()) return;
    this.auth.renovar().subscribe({
      error: () => this.irParaRenovarNoLogin(),
    });
  }

  private irParaRenovarNoLogin(): void {
    const volta = voltaInterna(this.router.url);
    void this.router.navigate(['/login'], {
      queryParams: { motivo: MOTIVO_RENOVAR, ...(volta ? { volta } : {}) },
    });
  }

  protected fecharConta(): void {
    this.contaAberta.set(false);
  }

  private botaoConta(): HTMLElement | null {
    return this.host.nativeElement.querySelector<HTMLElement>('[data-conta-botao]');
  }

  // Esc fecha e devolve o foco ao botão
  @HostListener('document:keydown.escape')
  protected aoApertarEsc(): void {
    if (!this.contaAberta()) return;
    this.contaAberta.set(false);
    this.botaoConta()?.focus();
  }

  // Clique fora fecha; o foco só volta ao botão se ninguém o recebeu (não rouba o de outro controle)
  @HostListener('document:click', ['$event'])
  protected aoClicar(e: MouseEvent): void {
    if (!this.contaAberta()) return;
    const alvo = e.target;
    if (alvo instanceof Node && this.host.nativeElement.querySelector('.shell__conta')?.contains(alvo)) return;
    this.contaAberta.set(false);
    const ativo = document.activeElement;
    if (!ativo || ativo === document.body) this.botaoConta()?.focus();
  }

  private caminhoAtual(): string[] {
    const url = this.router.parseUrl(this.router.url);
    return (url.root.children['primary']?.segments ?? []).map((s) => s.path);
  }

  // O nome vai no aria-label e no title; o da fila leva o número junto.
  protected rotuloDoItem(item: ItemDoMenu): string {
    if (item.contadorLeads && this.leadsNovos.temNovos()) return `${item.rotulo}: ${this.leadsNovos.total()}`;
    if (item.contadorCadastros && this.cadastros.temFila()) return `${item.rotulo}: ${this.cadastros.total()}`;
    if (item.contadorEsperando && this.esperando.temFila()) return `${item.rotulo}: ${this.esperando.total()}`;
    if (item.seloAtualizacoes && this.atualizacoes.novas() > 0) return `${item.rotulo}: ${this.atualizacoes.novas()} nova(s)`;
    return item.contador && this.aguardando.temFila() ? `${item.rotulo}: ${this.aguardando.total()}` : item.rotulo;
  }

  // --- Seletor de perfil (spec 09): só com outro_painel=true no /api/status ---

  private readonly navegarParaFora = inject(NAVEGAR_PARA_FORA);
  protected readonly perfis = PERFIS;
  // O passe é só do administrador (o servidor responde 403 a um usuário): para um usuário do painel o
  // seletor nem aparece. Sem o /api/eu ainda, vale o administrador recém-logado, como no EuService
  protected readonly outroPainel = computed(
    () =>
      this.auth.autenticado() &&
      this.statusService.status()?.outro_painel === true &&
      !this.euService.usuario(),
  );
  protected readonly perfilAtual = computed<PerfilInstalacao>(
    () => this.statusService.status()?.perfil ?? 'PESSOAL',
  );
  protected readonly indoParaOutro = signal(false);
  protected readonly erroPasse = signal<string | null>(null);

  irPara(destino: PerfilInstalacao): void {
    if (destino === this.perfilAtual() || this.indoParaOutro()) return;
    this.indoParaOutro.set(true);
    this.erroPasse.set(null);
    const rotulo = ROTULO_PERFIL[destino];
    this.auth.pedirPasse().subscribe({
      next: (resposta: unknown) => {
        this.indoParaOutro.set(false);
        // O corpo pode vir null ou sem url: confere antes de ler o campo
        const url =
          resposta && typeof resposta === 'object' ? (resposta as { url?: unknown }).url : undefined;
        // Só endereço http(s): a URL vem do backend, mas nunca vira javascript: aqui
        if (typeof url !== 'string' || !/^https?:\/\//i.test(url)) {
          this.erroPasse.set(`Não foi possível abrir o painel ${rotulo}: o servidor devolveu um endereço inválido.`);
          return;
        }
        this.navegarParaFora(url);
      },
      error: (e: unknown) => {
        this.indoParaOutro.set(false);
        this.erroPasse.set(textoErroPasse(e, rotulo));
      },
    });
  }

  protected readonly descricaoEstado = computed(() => {
    const estado = this.statusService.status()?.evolution.estado;
    return estado ? (Object.hasOwn(DESCRICAO_ESTADO, estado) ? DESCRICAO_ESTADO[estado] : estado) : '';
  });

  protected readonly rotuloEstado = computed(() => {
    const estado = this.statusService.status()?.evolution.estado;
    return estado ? (Object.hasOwn(ROTULO_ESTADO, estado) ? ROTULO_ESTADO[estado] : estado) : '';
  });

  // Estado fora do contrato aparece cru, como erro (só "open" é conectado).
  protected readonly tagEstado = computed(() => {
    const estado = this.statusService.status()?.evolution.estado;
    return (estado && Object.hasOwn(TAG_ESTADO, estado) && TAG_ESTADO[estado]) || 'otz-tag--erro';
  });

  // Spec 33 (ATENDIMENTO): o status salvo de cada número ativo. Spec X, lote 4, X14 (CAX14.4): "3 conectados", "1 conectado · 1 desconectado" e, com número
  // desativado, "1 conectado · 1 desativado": nunca "1 de 1", que escondia o desativado.
  protected readonly rotuloNumeros = computed(() => {
    const n = this.statusService.status()?.numeros;
    if (!n) return '';
    const desativados = n.desativados ?? 0;
    const partes: string[] = [];
    if (n.ativos > 0) {
      partes.push(n.conectados === 1 ? '1 conectado' : `${n.conectados} conectados`);
      const fora = n.ativos - n.conectados;
      if (fora > 0) partes.push(fora === 1 ? '1 desconectado' : `${fora} desconectados`);
    } else {
      partes.push('Nenhum número ativo');
    }
    if (desativados > 0) partes.push(desativados === 1 ? '1 desativado' : `${desativados} desativados`);
    return partes.join(' · ');
  });

  protected readonly tagNumeros = computed(() => {
    const n = this.statusService.status()?.numeros;
    if (!n || n.ativos === 0) return 'otz-tag--neutra';
    return n.conectados >= n.ativos ? 'otz-tag--concluido' : 'otz-tag--erro';
  });
}
