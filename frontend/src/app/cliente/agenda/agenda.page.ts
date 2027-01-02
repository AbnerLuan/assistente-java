import { ChangeDetectionStrategy, Component, DestroyRef, ElementRef, Injector, afterNextRender, computed, effect, inject, signal, untracked, viewChild } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { EuService } from '../../core/eu.service';
import { JanelaModal } from '../../atendimento/dialogo/janela-modal';
import { NaoEncontradaPage } from '../../layout/nao-encontrada.page';
import { Confirmacao } from '../../shared/confirmacao';
import { mensagemErro } from '../../shared/erro';
import { PainelDoClienteService } from '../painel-do-cliente.service';
import { PedidoDeAcao } from './acoes-do-compromisso';
import { AgendaService } from './agenda.service';
import { BloqueioOut, CalendarioDaAgenda, CancelarOut, CompromissoOut, VISOES, VisaoDaAgenda } from './agenda.tipos';
import { CelulaTocada } from './colunas-da-grade';
import { DetalheDoCompromisso } from './detalhe-do-compromisso';
import { DialogoBloquear } from './dialogo-bloquear';
import { DialogoCancelar } from './dialogo-cancelar';
import { DialogoMarcar } from './dialogo-marcar';
import { DialogoMover } from './dialogo-mover';
import { textoDoErro } from './erros-do-calendario';
import { GradeDaSemana } from './grade-da-semana';
import { GradeDoDia } from './grade-do-dia';
import { ListaDaAgenda } from './lista-da-agenda';
import { agoraNoFuso, inicioDaSemana, rotuloDoDia, somarDias } from './posicao-na-grade';

// Abaixo disto a Lista é a visão padrão (spec AG3, CAG3.3)
export const LARGURA_DO_CELULAR = '(max-width: 639.98px)';
export const INTERVALO_DA_AGENDA_MS = 60_000;
const DATA = /^\d{4}-\d{2}-\d{2}$/;

export function desfechoDoAviso(saida: CancelarOut): string {
  switch (saida.aviso) {
    case 'enviado':
      return 'Horário cancelado. O contato foi avisado pelo WhatsApp.';
    case 'incerto':
      return 'Horário cancelado. Não deu para confirmar se o aviso chegou ao contato: confira a conversa.';
    case 'falhou':
      return 'Horário cancelado, mas o aviso ao contato não saiu. Avise por telefone.';
    default:
      return 'Horário cancelado.';
  }
}

// O calendário da agenda (spec AG3): Dia (uma coluna por profissional), Semana (um por vez) e Lista (padrão no celular e alternativa acessível). A visão, o
// filtro e a data ficam na URL. Relê o período ao voltar o foco e a cada 60 s com a aba visível, sem fechar o diálogo aberto.
@Component({
  selector: 'app-agenda',
  imports: [NaoEncontradaPage, GradeDoDia, GradeDaSemana, ListaDaAgenda, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    '(document:visibilitychange)': 'aoVoltar()',
    '(window:focus)': 'aoVoltar()',
    '(document:click)': 'fecharMaisSeFora($event.target)',
    '(document:keydown.escape)': 'fecharMaisComFoco()',
  },
  styleUrls: ['../cliente.css', './agenda.css', './cal-pagina.css'],
  template: `
    @if (naoEncontrada()) {
      <app-nao-encontrada-page />
    } @else {
      <div class="agenda-topo">
        <h1 class="otz-cabecalho-pagina__titulo">Agenda</h1>
        @if (calendario(); as c) {
          <div class="cliente-acoes" data-acoes-do-topo>
            @if (podeEditar()) {
              <button type="button" class="otz-botao cliente-alvo" data-marcar (click)="marcar()"><i class="pi pi-plus" aria-hidden="true"></i>Marcar</button>
            }
            <!-- Spec AGM: abaixo de 640 px as ações secundárias ficam atrás de "Mais"; daí para cima o CSS some com o botão e elas voltam à linha -->
            <div class="cal-mais" #caixaDoMais (focusout)="fecharMaisSeFora($event.relatedTarget)">
              <button
                #botaoMais
                type="button"
                class="otz-botao otz-botao--secundario cliente-alvo cal-mais__botao"
                data-mais
                aria-controls="cal-mais-itens"
                [attr.aria-expanded]="maisAberto()"
                (click)="alternarMais()"
              >
                <i class="pi pi-ellipsis-h" aria-hidden="true"></i>Mais
              </button>
              <div class="cal-mais__itens" id="cal-mais-itens" #itensDoMais [class.cal-mais__itens--aberto]="maisAberto()" (click)="maisAberto.set(false)">
                @if (podeEditar()) {
                  <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-bloquear (click)="fecharMaisComFoco(); bloquear()">
                    <i class="pi pi-lock" aria-hidden="true"></i>Bloquear
                  </button>
                }
                <a class="otz-botao otz-botao--secundario cliente-alvo" routerLink="/cliente/agenda/espera" data-espera>Lista de espera</a>
                <a class="otz-botao otz-botao--secundario cliente-alvo" routerLink="/cliente/agenda/faltas" data-faltas-link>Faltas</a>
                @if (c.pode_configurar) {
                  <a class="otz-botao otz-botao--secundario cliente-alvo" routerLink="/cliente/agenda/configurar" data-configurar>Configurar</a>
                }
              </div>
            </div>
          </div>
        }
      </div>

      @if (erroDeCarga(); as mensagem) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="carga">
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ mensagem }}</span>
          <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-tentar-de-novo (click)="carregar()">Tentar de novo</button>
        </div>
      } @else if (calendario(); as c) {
        @if (!c.agenda.ativa) {
          <p class="otz-mensagem otz-mensagem--alerta" data-agenda-desligada>
            <i class="pi pi-info-circle" aria-hidden="true"></i
            ><span>A agenda não está ligada: a IA não marca horários. O que você marcar aqui continua valendo.</span>
          </p>
        } @else if (c.agenda.modo_ia === 'desligada') {
          <!-- Spec AG9: ligada, mas a IA em "Não usar a agenda" -->
          <p class="otz-mensagem otz-mensagem--alerta" data-agenda-sem-ia>
            <i class="pi pi-info-circle" aria-hidden="true"></i
            ><span
              >A agenda está ligada, mas a IA não usa: ela não oferece nem marca horários e passa os pedidos para a equipe.
              @if (c.pode_configurar) {
                Para mudar, vá em <a routerLink="/cliente/agenda/configurar" [queryParams]="{ etapa: 'ia' }">Configurar › IA e avisos</a>.
              }
            </span>
          </p>
        }
        @if (visao() !== 'lista') {
          <a class="otz-pular" href="#" data-ver-em-lista (click)="$event.preventDefault(); mudarVisao('lista')">Ver em lista</a>
        }
        @if (aviso(); as a) {
          <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-aviso-da-acao>
            <i class="pi pi-check-circle" aria-hidden="true"></i><span>{{ a }}</span>
          </div>
        }
        @if (erroDeAcao(); as e) {
          <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="acao">
            <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
          </div>
        }

        <div class="cal-navegacao" role="group" aria-label="Navegação do calendário">
          <div class="cal-navegacao__passos">
            <button type="button" class="otz-botao otz-botao--secundario otz-botao--icone cliente-alvo" data-anterior [attr.aria-label]="passoAnterior()" (click)="andar(-1)">
              <i class="pi pi-chevron-left" aria-hidden="true"></i>
            </button>
            <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-hoje (click)="irPara(c.hoje)">Hoje</button>
            <button type="button" class="otz-botao otz-botao--secundario otz-botao--icone cliente-alvo" data-proximo [attr.aria-label]="passoProximo()" (click)="andar(1)">
              <i class="pi pi-chevron-right" aria-hidden="true"></i>
            </button>
          </div>
          <div class="otz-campo cal-navegacao__data">
            <label class="otz-sr-only" for="cal-data">Ir para o dia</label>
            <input class="otz-campo__controle" id="cal-data" type="date" data-data [value]="data()" (input)="irPara(valor($event))" />
          </div>
        </div>

        <div class="cal-filtros" (keydown.escape)="fecharFiltrosComFoco()">
          <div class="cal-visoes" role="group" aria-label="Visão do calendário" data-visoes>
            @for (v of visoes; track v.id) {
              <button
                type="button"
                class="otz-botao cliente-alvo"
                [class.otz-botao--secundario]="visao() !== v.id"
                [attr.data-visao]="v.id"
                [attr.aria-pressed]="visao() === v.id"
                (click)="mudarVisao(v.id)"
              >
                {{ v.rotulo }}
              </button>
            }
          </div>
          <button
            #botaoFiltros
            type="button"
            class="otz-botao otz-botao--secundario cliente-alvo cal-filtros__botao"
            data-filtros
            aria-controls="cal-filtros-painel"
            [class.cal-filtros__botao--ativo]="filtrosAtivos() > 0"
            [attr.aria-expanded]="filtrosAbertos()"
            (click)="filtrosAbertos.set(!filtrosAbertos())"
          >
            <i class="pi pi-filter" aria-hidden="true"></i>Filtros
            @if (filtrosAtivos(); as n) {
              <span class="cal-filtros__contagem" data-filtros-ativos aria-hidden="true">{{ n }}</span>
              <span class="otz-sr-only">, {{ n }} {{ n === 1 ? 'ativo' : 'ativos' }}</span>
            }
          </button>
          <div class="cal-filtros__painel" id="cal-filtros-painel" [class.cal-filtros__painel--aberto]="filtrosAbertos()">
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="cal-quem">Quem atende</label>
              <select class="otz-campo__controle" id="cal-quem" data-filtro-quem (change)="filtrarPor(valor($event))">
                @if (visao() !== 'semana') {
                  <option value="" [selected]="recursoEfetivo() === null">Todos</option>
                }
                @for (r of c.recursos; track r.id) {
                  <option [value]="r.id" [selected]="recursoEfetivo() === r.id">{{ r.nome }}</option>
                }
              </select>
            </div>
            @if (visao() === 'lista') {
              <div class="otz-campo">
                <label class="otz-campo__rotulo" for="cal-periodo">Período</label>
                <select class="otz-campo__controle" id="cal-periodo" data-periodo (change)="mudarPeriodo(valor($event))">
                  <option value="dia" [selected]="periodo() === 'dia'">Dia</option>
                  <option value="semana" [selected]="periodo() === 'semana'">Semana</option>
                </select>
              </div>
              <label class="agenda-opcao">
                <input type="checkbox" data-cancelados [checked]="cancelados()" (change)="mudarCancelados($event)" />
                <span>Mostrar cancelados</span>
              </label>
            }
          </div>
          @if (visao() === 'dia' && temEspacos()) {
            <div class="cal-visoes" role="group" aria-label="Colunas do dia" data-grupo>
              <button type="button" class="otz-botao cliente-alvo" [class.otz-botao--secundario]="grupo() !== 'profissionais'" [attr.aria-pressed]="grupo() === 'profissionais'" data-grupo-opcao="profissionais" (click)="grupo.set('profissionais')">Profissionais</button>
              <button type="button" class="otz-botao cliente-alvo" [class.otz-botao--secundario]="grupo() !== 'espacos'" [attr.aria-pressed]="grupo() === 'espacos'" data-grupo-opcao="espacos" (click)="grupo.set('espacos')">Salas e aparelhos</button>
            </div>
          }
        </div>

        <!-- Na Lista de um dia o título do dia já está na lista: o período fica só para quem usa leitor de tela -->
        <p class="cal-periodo" [class.otz-sr-only]="visao() === 'lista' && periodo() === 'dia'" aria-live="polite" data-periodo-atual>{{ tituloDoPeriodo() }}</p>
        <!-- Spec AGM: no celular o seletor fica recolhido, e a Semana mostra só uma pessoa: diz de quem é -->
        @if (visao() === 'semana' && nomeDeQuem(); as nome) {
          <p class="cal-de-quem" data-de-quem>Agenda de {{ nome }}</p>
        }
        @if (erroDoPeriodo(); as e) {
          <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="periodo">
            <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
            <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-tentar-de-novo (click)="recarregar()">Tentar de novo</button>
          </div>
        }

        @switch (visao()) {
          @case ('dia') {
            <app-grade-do-dia
              [calendario]="c"
              [data]="data()"
              [compromissos]="compromissos()"
              [bloqueios]="bloqueios()"
              [grupo]="grupo()"
              [filtro]="recursoEfetivo()"
              [agora]="agora()"
              [podeMarcar]="podeEditar()"
              (abrirCompromisso)="abrirDetalhe($event.compromisso)"
              (abrirBloqueio)="abrirBloqueio($event.bloqueio)"
              (tocarNaCelula)="marcar($event)"
            />
          }
          @case ('semana') {
            @if (recursoEfetivo(); as r) {
              @if (estreita) {
                <!-- Em tela estreita (menos de 640 px) sete colunas não cabem: a Semana vira a lista agrupada por dia, só de quem está escolhido -->
                <app-lista-da-agenda
                  [datas]="datasDaLista()"
                  [hoje]="c.hoje"
                  [compromissos]="doRecurso(r)"
                  [bloqueios]="bloqueiosDoRecurso(r)"
                  [recursos]="c.recursos"
                  [podeAbrirConversa]="c.pode_abrir_conversa"
                  [podeEditar]="podeEditar()"
                  (abrirCompromisso)="abrirDetalhe($event.compromisso)"
                  (abrirBloqueio)="abrirBloqueio($event.bloqueio)"
                  (acao)="fazer($event)"
                />
              } @else {
              <app-grade-da-semana
                [calendario]="c"
                [inicio]="inicioDaSemana(data())"
                [recursoId]="r"
                [compromissos]="compromissos()"
                [bloqueios]="bloqueios()"
                [agora]="agora()"
                [podeMarcar]="podeEditar()"
                (abrirCompromisso)="abrirDetalhe($event.compromisso)"
                (abrirBloqueio)="abrirBloqueio($event.bloqueio)"
                (tocarNaCelula)="marcar($event)"
              />
              }
            } @else {
              <p class="otz-kpi__referencia" data-sem-recurso>Cadastre quem atende para ver a semana.</p>
            }
          }
          @default {
            <app-lista-da-agenda
              [datas]="datasDaLista()"
              [hoje]="c.hoje"
              [compromissos]="compromissos()"
              [bloqueios]="bloqueios()"
              [recursos]="c.recursos"
              [podeAbrirConversa]="c.pode_abrir_conversa"
              [podeEditar]="podeEditar()"
              (abrirCompromisso)="abrirDetalhe($event.compromisso)"
              (abrirBloqueio)="abrirBloqueio($event.bloqueio)"
              (acao)="fazer($event)"
            />
          }
        }
      } @else {
        <div class="otz-estado" aria-busy="true"><p class="otz-estado__texto">Carregando…</p></div>
      }
    }
  `,
})
export class AgendaPage {
  private readonly servico = inject(AgendaService);
  private readonly eu = inject(EuService);
  private readonly painel = inject(PainelDoClienteService);
  private readonly janela = inject(JanelaModal);
  private readonly confirmacao = inject(Confirmacao);
  private readonly router = inject(Router);
  private readonly rota = inject(ActivatedRoute);
  private readonly destruida = inject(DestroyRef);
  private readonly parametros = toSignal(this.rota.queryParamMap, { initialValue: this.rota.snapshot.queryParamMap });
  private geracao = 0;

  protected readonly visoes: { id: VisaoDaAgenda; rotulo: string }[] = [
    { id: 'dia', rotulo: 'Dia' },
    { id: 'semana', rotulo: 'Semana' },
    { id: 'lista', rotulo: 'Lista' },
  ];

  protected readonly calendario = signal<CalendarioDaAgenda | null>(null);
  protected readonly naoEncontrada = signal(false);
  protected readonly erroDeCarga = signal<string | null>(null);
  protected readonly compromissos = signal<CompromissoOut[]>([]);
  protected readonly bloqueios = signal<BloqueioOut[]>([]);
  protected readonly erroDoPeriodo = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly erroDeAcao = signal<string | null>(null);
  protected readonly agora = signal<{ data: string; minutos: number } | null>(null);
  protected readonly grupo = signal<'profissionais' | 'espacos'>('profissionais');
  protected readonly inicioDaSemana = inicioDaSemana;
  // Spec AGM: os dois painéis do celular
  protected readonly maisAberto = signal(false);
  protected readonly filtrosAbertos = signal(false);
  private readonly caixaDoMais = viewChild<ElementRef<HTMLElement>>('caixaDoMais');
  private readonly itensDoMais = viewChild<ElementRef<HTMLElement>>('itensDoMais');
  private readonly botaoMais = viewChild<ElementRef<HTMLElement>>('botaoMais');
  private readonly botaoFiltros = viewChild<ElementRef<HTMLElement>>('botaoFiltros');
  private readonly injetor = inject(Injector);

  protected readonly estreita = typeof window.matchMedia === 'function' && window.matchMedia(LARGURA_DO_CELULAR).matches;

  protected doRecurso(recursoId: number): CompromissoOut[] {
    return this.compromissos().filter((c) => c.recursos.some((r) => r.id === recursoId));
  }

  protected bloqueiosDoRecurso(recursoId: number): BloqueioOut[] {
    return this.bloqueios().filter((b) => b.recurso_id === null || b.recurso_id === recursoId);
  }

  protected readonly podeEditar = computed(() => this.eu.podeEditar('agenda') && this.painel.painel()?.ver_como?.modo !== 'ver');

  // O estado na URL: ?visao=dia|semana|lista&data=AAAA-MM-DD&recurso=<id> (e, na Lista, periodo e cancelados)
  protected readonly visao = computed<VisaoDaAgenda>(() => {
    const v = this.parametros().get('visao');
    return (VISOES as readonly string[]).includes(v ?? '') ? (v as VisaoDaAgenda) : this.estreita ? 'lista' : 'dia';
  });
  protected readonly data = computed(() => {
    const d = this.parametros().get('data');
    return d && DATA.test(d) ? d : (this.calendario()?.hoje ?? '');
  });
  protected readonly periodo = computed<'dia' | 'semana'>(() => (this.parametros().get('periodo') === 'semana' ? 'semana' : 'dia'));
  protected readonly cancelados = computed(() => this.parametros().get('cancelados') === '1');
  protected readonly temEspacos = computed(() => this.calendario()?.recursos.some((r) => r.tipo !== 'profissional') ?? false);

  // O filtro de quem atende; a Semana sempre mostra um: o escolhido ou o primeiro profissional
  protected readonly recursoEfetivo = computed<number | null>(() => {
    const c = this.calendario();
    if (!c) return null;
    const p = Number(this.parametros().get('recurso'));
    const pedido = Number.isInteger(p) && c.recursos.some((r) => r.id === p) ? p : null;
    if (pedido !== null || this.visao() !== 'semana') return pedido;
    return [...c.recursos].filter((r) => r.tipo === 'profissional').sort((a, b) => a.ordem - b.ordem || a.id - b.id)[0]?.id ?? c.recursos[0]?.id ?? null;
  });

  // De e até do período lido (datas no fuso da agenda, inclusivas)
  private readonly intervalo = computed(() => {
    const d = this.data();
    const v = this.visao();
    if (!d) return null;
    if (v === 'semana' || (v === 'lista' && this.periodo() === 'semana')) {
      const ini = inicioDaSemana(d);
      return { de: ini, ate: somarDias(ini, 6) };
    }
    return { de: d, ate: d };
  });
  protected readonly datasDaLista = computed(() => {
    const i = this.intervalo();
    if (!i) return [];
    const n = i.de === i.ate ? 1 : 7;
    return Array.from({ length: n }, (_, k) => somarDias(i.de, k));
  });
  protected readonly tituloDoPeriodo = computed(() => {
    const i = this.intervalo();
    const hoje = this.calendario()?.hoje ?? '';
    if (!i) return '';
    return i.de === i.ate ? rotuloDoDia(i.de, hoje) : `${rotuloDoDia(i.de, hoje)} a ${rotuloDoDia(i.ate, hoje)}`;
  });
  protected readonly nomeDeQuem = computed(() => this.calendario()?.recursos.find((r) => r.id === this.recursoEfetivo())?.nome ?? null);
  // Filtro ativo: o que difere do padrão e vale na visão atual
  protected readonly filtrosAtivos = computed(() => {
    const p = Number(this.parametros().get('recurso'));
    const quem = this.calendario()?.recursos.some((r) => r.id === p) ? 1 : 0;
    if (this.visao() !== 'lista') return quem;
    return quem + (this.periodo() === 'semana' ? 1 : 0) + (this.cancelados() ? 1 : 0);
  });
  protected readonly passoAnterior = computed(() => (this.intervalo()?.de === this.intervalo()?.ate ? 'Dia anterior' : 'Semana anterior'));
  protected readonly passoProximo = computed(() => (this.intervalo()?.de === this.intervalo()?.ate ? 'Próximo dia' : 'Próxima semana'));

  constructor() {
    // Relê o período quando algo que o define muda
    effect(() => {
      const i = this.intervalo();
      this.recursoEfetivo();
      this.cancelados();
      this.visao();
      if (i && this.calendario()) untracked(() => this.recarregar());
    });
    this.carregar();
    // A cada 60 s: a linha do "agora" anda e, com a aba visível, o período é relido
    const relogio = setInterval(() => {
      this.atualizarAgora();
      if (document.visibilityState === 'visible') this.recarregar();
    }, INTERVALO_DA_AGENDA_MS);
    this.destruida.onDestroy(() => clearInterval(relogio));
  }

  protected valor(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }

  protected carregar(): void {
    this.erroDeCarga.set(null);
    this.servico.calendario().subscribe({
      next: (c) => {
        this.calendario.set(c);
        this.atualizarAgora();
      },
      error: (e: unknown) => {
        // Chave geral ou função desligada: o servidor responde 404 e a tela diz que a página não existe
        if (e instanceof HttpErrorResponse && e.status === 404) this.naoEncontrada.set(true);
        else this.erroDeCarga.set(mensagemErro(e, 'Não foi possível abrir a agenda. Tente de novo.'));
      },
    });
  }

  private atualizarAgora(): void {
    const c = this.calendario();
    this.agora.set(c ? agoraNoFuso(c.agenda.fuso, new Date()) : null);
  }

  // Só a resposta da leitura mais recente vale
  protected recarregar(): void {
    const i = this.intervalo();
    if (!i || !this.calendario()) return;
    const geracao = ++this.geracao;
    const recurso = this.recursoEfetivo();
    const cancelados = this.visao() === 'lista' && this.cancelados();
    this.servico.compromissos(i.de, i.ate, recurso, cancelados).subscribe({
      next: (lista) => {
        if (geracao !== this.geracao) return;
        this.compromissos.set(lista);
        this.erroDoPeriodo.set(null);
      },
      error: (e: unknown) => {
        if (geracao === this.geracao) this.erroDoPeriodo.set(mensagemErro(e, 'Não foi possível ler os horários.'));
      },
    });
    this.servico.bloqueios(i.de, i.ate).subscribe({
      next: (lista) => {
        if (geracao === this.geracao) this.bloqueios.set(lista);
      },
      error: () => undefined,
    });
  }

  protected aoVoltar(): void {
    if (document.visibilityState === 'visible') {
      this.atualizarAgora();
      this.recarregar();
    }
  }

  // ---- navegação (a URL é o estado) ----
  private mudarUrl(parte: Record<string, string | null>): void {
    void this.router.navigate([], { relativeTo: this.rota, queryParams: parte, queryParamsHandling: 'merge', replaceUrl: true });
  }

  protected irPara(data: string): void {
    if (DATA.test(data)) this.mudarUrl({ data });
  }

  protected andar(sentido: 1 | -1): void {
    const i = this.intervalo();
    if (!i) return;
    this.irPara(somarDias(this.data(), sentido * (i.de === i.ate ? 1 : 7)));
  }

  protected mudarVisao(v: VisaoDaAgenda): void {
    this.mudarUrl({ visao: v });
  }

  protected filtrarPor(id: string): void {
    this.mudarUrl({ recurso: id || null });
  }

  protected mudarPeriodo(p: string): void {
    this.mudarUrl({ periodo: p === 'semana' ? 'semana' : null });
  }

  protected mudarCancelados(e: Event): void {
    this.mudarUrl({ cancelados: (e.target as HTMLInputElement).checked ? '1' : null });
  }

  // ---- painéis do celular ----
  protected alternarMais(): void {
    this.maisAberto.set(!this.maisAberto());
    if (this.maisAberto()) afterNextRender(() => this.itensDoMais()?.nativeElement.querySelector<HTMLElement>('button, a')?.focus(), { injector: this.injetor });
  }

  protected fecharMaisSeFora(alvo: EventTarget | null): void {
    // Sem alvo (o foco só se perdeu) o painel fica: tocar fora chega pelo clique no documento
    if (alvo instanceof Node && !this.caixaDoMais()?.nativeElement.contains(alvo)) this.maisAberto.set(false);
  }

  // O foco volta ao "Mais" antes de o item sumir; em tela larga o painel nunca abre e o foco não se mexe
  protected fecharMaisComFoco(): void {
    if (!this.maisAberto()) return;
    this.maisAberto.set(false);
    this.botaoMais()?.nativeElement.focus();
  }

  protected fecharFiltrosComFoco(): void {
    if (!this.filtrosAbertos()) return;
    this.filtrosAbertos.set(false);
    this.botaoFiltros()?.nativeElement.focus();
  }

  // ---- ações ----
  private origemDe(id: number): () => HTMLElement | null {
    return () => document.querySelector<HTMLElement>(`[data-compromisso="${id}"]`);
  }

  private depoisDeAgir(aviso: string | null): void {
    this.aviso.set(aviso);
    this.erroDeAcao.set(null);
    this.recarregar();
  }

  protected marcar(celula?: CelulaTocada): void {
    const calendario = this.calendario();
    if (!calendario || !this.podeEditar()) return;
    this.janela
      .abrir<CompromissoOut>(DialogoMarcar, {
        contexto: { calendario, data: this.data(), celula },
        idTitulo: 'cal-marcar-titulo',
      })
      .subscribe((c) => c && this.depoisDeAgir('Horário marcado.'));
  }

  protected bloquear(): void {
    const calendario = this.calendario();
    if (!calendario) return;
    this.janela
      .abrir<BloqueioOut>(DialogoBloquear, { contexto: { calendario, data: this.data(), recursoId: this.recursoEfetivo() }, idTitulo: 'cal-bloquear-titulo' })
      .subscribe((b) => b && this.depoisDeAgir('Horário bloqueado.'));
  }

  protected abrirDetalhe(c: CompromissoOut): void {
    const calendario = this.calendario();
    if (!calendario) return;
    this.janela
      .abrir<PedidoDeAcao>(DetalheDoCompromisso, {
        contexto: { calendario, compromisso: c, podeEditar: this.podeEditar() },
        idTitulo: 'cal-detalhe-titulo',
        origem: this.origemDe(c.id),
      })
      .subscribe((pedido) => pedido && this.fazer(pedido));
  }

  // aprovar, confirmar, atendido e falta chamam a rota; mover e cancelar abrem o diálogo
  protected fazer(pedido: PedidoDeAcao): void {
    const calendario = this.calendario();
    const c = this.compromissos().find((x) => x.id === pedido.compromissoId);
    if (!calendario || !c || !this.podeEditar()) return;
    const origem = this.origemDe(c.id);
    if (pedido.acao === 'mover') {
      this.janela
        .abrir<CompromissoOut>(DialogoMover, { contexto: { calendario, compromisso: c }, idTitulo: 'cal-mover-titulo', origem })
        .subscribe((novo) => novo && this.depoisDeAgir('Horário movido.'));
      return;
    }
    if (pedido.acao === 'cancelar') {
      this.janela
        .abrir<CancelarOut>(DialogoCancelar, { contexto: { calendario, compromisso: c }, idTitulo: 'cal-cancelar-titulo', idDescricao: 'cal-cancelar-descricao', origem })
        .subscribe((saida) => saida && this.depoisDeAgir(desfechoDoAviso(saida)));
      return;
    }
    const texto = { aprovar: 'Horário aprovado.', confirmar: 'Presença confirmada.', atendido: 'Marcado como atendido.', falta: 'Marcado como falta.' }[pedido.acao];
    this.servico.acao(c.id, pedido.acao).subscribe({
      next: () => this.depoisDeAgir(texto),
      error: (e: unknown) => {
        this.erroDeAcao.set(textoDoErro(e, 'Não foi possível fazer isso. Tente de novo.'));
        this.recarregar();
      },
    });
  }

  protected async abrirBloqueio(b: BloqueioOut): Promise<void> {
    // Sem editar a agenda o bloqueio só se vê: remover daria 403 depois da pergunta
    if (!this.podeEditar()) return;
    const ok = await firstValueFrom(
      this.confirmacao.perguntar({
        titulo: 'Remover bloqueio?',
        mensagem: `${b.motivo ? `${b.motivo}\n` : ''}Os horários bloqueados voltam a ficar livres.`,
        confirmar: 'Remover bloqueio',
        cancelar: 'Voltar',
      }),
    );
    if (!ok) return;
    this.servico.removerBloqueio(b.id).subscribe({
      next: () => this.depoisDeAgir('Bloqueio removido.'),
      error: (e: unknown) => {
        this.erroDeAcao.set(textoDoErro(e, 'Não foi possível remover o bloqueio. Tente de novo.'));
        this.recarregar();
      },
    });
  }
}
