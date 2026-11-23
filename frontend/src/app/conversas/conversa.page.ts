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
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable, Subscription } from 'rxjs';
import { DatePipe, NgTemplateOutlet } from '@angular/common';
import { Router, RouterLink } from '@angular/router';
import { Conversa, ConversaAlteracao } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { AgentesService } from '../agentes/agentes.service';
import { ServicosService } from '../servicos/servicos.service';
import { ConversasService, erroAoAutorizar, idDaRota, perfilDaTela } from './conversas.service';
import { DestinosPorTipo, carregarDestinos, rotuloTipoDestino } from './destinos';
import { Avisos } from '../shared/avisos';
import { PerguntaConfirmacao, Confirmacao } from '../shared/confirmacao';
import { ComAlteracoesPendentes } from '../shared/alteracoes-pendentes.guard';
import { mensagemErro } from '../shared/erro';
import { nomeDoChat } from '../shared/telefone';
import { formatarUsd, lerUsd, usdParaCampo } from '../shared/moeda';
import { AjudaImports } from '../shared/ajuda';

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

type Chave = 'autorizada' | 'responder_sempre';
type Opcao = Chave | 'ilimitado';

// Spec 24b: design system. Seções em cartões, "Mais ações" em cartão com botões visíveis e os
// interruptores como segmentado Sim/Não.
// TODO(design-system): interruptor liga/desliga (docs/pendencias.md, seção 10).
@Component({
  selector: 'app-conversa-page',
  imports: [DatePipe, NgTemplateOutlet, RouterLink, AjudaImports],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './conversa.page.css',
  host: { '(window:beforeunload)': 'avisarAoFecharAba($event)' },
  template: `
    @if (carregando() || erroCarga() || !conversa()) {
      <header class="otz-cabecalho-pagina">
        <div class="conversa__cabecalho-texto">
          <h2 class="otz-cabecalho-pagina__titulo conversa__titulo" id="titulo-conversa" tabindex="-1">
            Conversa
          </h2>
          <p class="otz-cabecalho-pagina__subtitulo">
            <a class="conversa__link" routerLink="/conversas">Voltar para Conversas</a>
          </p>
        </div>
      </header>
    }
    @if (carregando()) {
      <section class="otz-card">
        <div class="otz-estado" aria-busy="true">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
          <p class="otz-estado__titulo">Carregando conversa</p>
          <span class="otz-esqueleto otz-esqueleto--titulo"></span>
          <span class="otz-esqueleto"></span>
          <span class="otz-esqueleto otz-esqueleto--bloco"></span>
        </div>
      </section>
    } @else if (erroCarga(); as mensagem) {
      <section class="otz-card">
        <div class="otz-estado" role="alert">
          <img
            class="otz-estado__ilustracao"
            [src]="ilustracoes + '/generic-system-error.svg'"
            alt=""
          />
          <p class="otz-estado__titulo">Não conseguimos carregar a conversa</p>
          <p class="otz-estado__texto">{{ mensagem }}</p>
          <div class="otz-secao__acoes conversa__acoes-estado">
            <button class="otz-botao otz-botao--secundario" type="button" (click)="tentarDeNovo()">
              Tentar de novo
            </button>
            <a class="otz-botao otz-botao--secundario" routerLink="/conversas">Voltar à lista</a>
          </div>
        </div>
      </section>
    } @else if (conversa(); as c) {
      <header class="otz-cabecalho-pagina">
        <div class="conversa__cabecalho-texto">
          <h2
            class="otz-cabecalho-pagina__titulo conversa__titulo"
            id="titulo-conversa"
            tabindex="-1"
          >
            {{ nome(c) }}
          </h2>
          <p class="otz-cabecalho-pagina__subtitulo conversa__metadados">
            <span>número: {{ c.numero_apelido ?? '#' + c.numero_id }}</span>
            <span aria-hidden="true">·</span>
            <span>{{ c.tipo_jid === 'grupo' ? 'Grupo' : 'Individual' }}</span>
            <span aria-hidden="true">·</span>
            <span>criada em {{ c.criada_em | date: 'dd/MM/yyyy HH:mm' }}</span>
            <span aria-hidden="true">·</span>
            <span>
              última mensagem:
              {{
                c.ultima_mensagem_em ? (c.ultima_mensagem_em | date: 'dd/MM/yyyy HH:mm') : 'nenhuma'
              }}
            </span>
          </p>
          <p class="otz-cabecalho-pagina__subtitulo">
            <a class="conversa__link" routerLink="/conversas">Voltar para Conversas</a>
          </p>
          @if (noAtendimento()) {
            <!-- Spec 40, D6: ponte para a visão de quem atende -->
            <div class="otz-mensagem otz-mensagem--info" data-visao-tecnica>
              <i class="pi pi-info-circle" aria-hidden="true"></i>
              <span>
                Visão técnica: para atender, use Atendimento.
                @if (podeAbrirAtendimento()) {
                  <a class="conversa__link" data-abrir-atendimento [routerLink]="['/atendimento', c.id]">
                    Abrir no Atendimento
                  </a>
                }
              </span>
            </div>
          }
          <details class="conversa__tecnico" data-detalhes-tecnicos>
            <summary>Detalhes técnicos</summary>
            <p class="conversa__texto">Identificador do chat: <code class="conversa__token">{{ c.jid }}</code></p>
          </details>
        </div>
        <div class="otz-cabecalho-pagina__acoes">
          <a class="otz-botao otz-botao--secundario" [routerLink]="['/conversas', c.id, 'memoria']">
            <i class="pi pi-book" aria-hidden="true"></i>Memória
          </a>
          @if (!podeEditar()) {
            <!-- Spec 13: só ver, sem as ações nem os botões de salvar -->
            <app-ajuda chave="acesso.soLeitura" [comRotulo]="true" />
          }
        </div>
      </header>

      <section class="otz-card" aria-labelledby="titulo-apelido">
        <div class="otz-secao__cabecalho">
          <span class="conversa__rotulo">
            <h3 class="otz-secao__titulo" id="titulo-apelido">Apelido</h3>
            <app-ajuda chave="conversas.apelido" />
          </span>
        </div>
        <div class="conversa__linha-campo">
          <div class="otz-campo conversa__campo">
            <label class="otz-campo__rotulo otz-sr-only" for="conversa-apelido">Apelido</label>
            <input
              class="otz-campo__controle"
              id="conversa-apelido"
              maxlength="100"
              autocomplete="off"
              [readonly]="!podeEditar()"
              [value]="apelido()"
              (input)="apelido.set(valorDe($event))"
              (keyup.enter)="salvarApelido()"
            />
          </div>
          @if (podeEditar()) {
            <button
              class="otz-botao"
              id="conversa-salvar-apelido"
              type="button"
              (click)="salvarApelido()"
              [disabled]="ocupado() || apelido().trim() === (c.apelido ?? '')"
            >
              Salvar apelido
            </button>
          }
        </div>
      </section>

      <section class="otz-card" aria-labelledby="titulo-destino">
        <div class="otz-secao__cabecalho">
          <span class="conversa__rotulo">
            <h3 class="otz-secao__titulo" id="titulo-destino">Destino</h3>
            <app-ajuda chave="conversas.destino" />
          </span>
        </div>
        <p class="conversa__texto">
          Atual:
          @if (c.destino_tipo) {
            <strong>{{ c.destino_nome ?? '#' + c.destino_id }} ({{ rotuloTipo(c.destino_tipo) }})</strong>
          } @else {
            <em>nenhum</em>
          }
        </p>
        @if (!podeTrocarDestino()) {
          <!-- Com só ver, ou no ATENDIMENTO (spec 29), fica o destino atual, acima -->
        } @else if (erroDestinos(); as mensagem) {
          <div class="otz-mensagem otz-mensagem--erro conversa__mensagem" role="alert">
            <i class="pi pi-times-circle" aria-hidden="true"></i>
            <div class="conversa__mensagem-corpo">
              <span>{{ mensagem }}</span>
              <button
                class="otz-botao otz-botao--secundario"
                type="button"
                (click)="carregarDestinos()"
              >
                Tentar de novo
              </button>
            </div>
          </div>
        } @else if (!destinosProntos()) {
          <p class="conversa__carregando" aria-busy="true">
            <i class="pi pi-spin pi-spinner" aria-hidden="true"></i>Carregando destinos…
          </p>
        } @else {
          <div class="conversa__campos">
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="conversa-tipo">Quem responde</label>
              <select class="otz-campo__controle" id="conversa-tipo" (change)="escolherTipo(valorDe($event))">
                @for (t of tipos(); track t) {
                  <option [value]="t" [selected]="tipoDestino() === t">{{ rotuloTipo(t) }}</option>
                }
              </select>
            </div>
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="conversa-destino">Qual</label>
              <select
                class="otz-campo__controle"
                id="conversa-destino"
                (change)="escolherDestino(valorDe($event))"
              >
                <option value="" disabled [selected]="idDestino() === null">
                  {{ candidatos().length ? 'Escolha…' : 'Nada cadastrado deste tipo' }}
                </option>
                @for (d of candidatos(); track d.id) {
                  <option [value]="'' + d.id" [disabled]="!d.ativo" [selected]="idDestino() === d.id">
                    {{ d.nome }}{{ d.ativo ? '' : ' (inativo)' }}
                  </option>
                }
              </select>
            </div>
          </div>
          <div class="otz-secao__acoes conversa__acoes">
            <button
              class="otz-botao"
              id="conversa-trocar-destino"
              type="button"
              (click)="trocarDestino()"
              [disabled]="ocupado() || !destinoMudou()"
            >
              Trocar destino
            </button>
          </div>
        }
      </section>

      <section class="otz-card" aria-labelledby="titulo-acesso">
        <div class="otz-secao__cabecalho">
          <h3 class="otz-secao__titulo" id="titulo-acesso">Acesso</h3>
          @if (podeEditar()) {
            <span class="conversa__texto" data-salvo-na-hora>Salvo na hora</span>
          }
        </div>
        <div class="conversa__opcao">
          <span class="conversa__rotulo">
            <span class="conversa__nome-opcao" id="conversa-rotulo-autorizada">Autorizada</span>
            <app-ajuda chave="conversas.autorizada" />
          </span>
          <ng-container
            [ngTemplateOutlet]="simNao"
            [ngTemplateOutletContext]="{
              id: 'conversa-autorizada',
              rotulo: 'conversa-rotulo-autorizada',
              valor: marcadas().autorizada,
              campo: 'autorizada',
            }"
          />
        </div>
        <p class="conversa__texto conversa__estado">
          @if (c.autorizada) {
            <span class="otz-tag otz-tag--concluido otz-tag--pequena" data-autorizada="true">
              <i class="pi pi-check-circle" aria-hidden="true"></i>Autorizada
            </span>
            <span>O assistente responde a esta conversa.</span>
          } @else {
            <span class="otz-tag otz-tag--externo otz-tag--pequena" data-autorizada="false">
              <i class="pi pi-clock" aria-hidden="true"></i>Pendente
            </span>
            <span>Pendente: as mensagens são ignoradas até autorizar.</span>
          }
        </p>
        <div class="conversa__opcao">
          <span class="conversa__rotulo">
            <span class="conversa__nome-opcao" id="conversa-rotulo-responder">Responder sempre</span>
            <app-ajuda chave="conversas.responderSempre" />
          </span>
          <ng-container
            [ngTemplateOutlet]="simNao"
            [ngTemplateOutletContext]="{
              id: 'conversa-responder',
              rotulo: 'conversa-rotulo-responder',
              valor: marcadas().responder_sempre,
              campo: 'responder_sempre',
            }"
          />
        </div>
        <p class="conversa__texto conversa__apoio">Em grupo, responde mesmo sem ser mencionado.</p>
      </section>

      <section class="otz-card" aria-labelledby="titulo-uso">
        <div class="otz-secao__cabecalho">
          <h3 class="otz-secao__titulo" id="titulo-uso">Uso e limite</h3>
        </div>
        <app-como-funciona chave="conversas.usoLimite" />
        <dl class="otz-kpi-faixa conversa__gastos">
          <div class="otz-kpi otz-kpi--compacto">
            <dt class="otz-kpi__rotulo">Gasto hoje</dt>
            <dd class="otz-kpi__valor conversa__valor">{{ usd(c.custo_hoje) }}</dd>
          </div>
          <div class="otz-kpi otz-kpi--compacto">
            <dt class="otz-kpi__rotulo">Gasto este mês</dt>
            <dd class="otz-kpi__valor conversa__valor">{{ usd(c.custo_mes) }}</dd>
          </div>
        </dl>
        <div class="conversa__opcao">
          <span class="conversa__nome-opcao" id="conversa-rotulo-ilimitado">Limite de gasto</span>
          <ng-container
            [ngTemplateOutlet]="simNao"
            [ngTemplateOutletContext]="{
              id: 'conversa-ilimitado',
              rotulo: 'conversa-rotulo-ilimitado',
              valor: ilimitado(),
              campo: 'ilimitado',
              sim: 'Sem limite',
              nao: 'Limite diário',
            }"
          />
        </div>
        <p class="conversa__texto conversa__apoio">
          {{
            ilimitado()
              ? 'Sem limite diário de gasto.'
              : 'Ao chegar no limite, o assistente avisa uma vez e só volta a responder no dia seguinte. Comandos e lembretes continuam.'
          }}
        </p>
        @if (!ilimitado()) {
          <div class="conversa__linha-campo">
            <div class="otz-campo conversa__campo-limite" [class.otz-campo--invalido]="!!erroLimite()">
              <label class="otz-campo__rotulo" for="conversa-limite">Limite diário (US$)</label>
              <input
                class="otz-campo__controle"
                id="conversa-limite"
                inputmode="decimal"
                autocomplete="off"
                placeholder="Ex.: 0,50"
                [readonly]="!podeEditar()"
                [value]="limiteTexto()"
                [attr.aria-invalid]="erroLimite() ? true : null"
                [attr.aria-describedby]="erroLimite() ? 'erro-limite apoio-limite' : 'apoio-limite'"
                (input)="limiteTexto.set(valorDe($event))"
                (blur)="limiteTocado.set(true)"
                (keyup.enter)="salvarLimite()"
              />
            </div>
            @if (podeEditar()) {
              <button
                class="otz-botao"
                id="conversa-salvar-limite"
                type="button"
                (click)="salvarLimite()"
                [disabled]="ocupado() || !limiteMudou()"
              >
                Salvar limite
              </button>
            }
          </div>
          @if (erroLimite(); as e) {
            <p class="otz-campo__erro conversa__erro" id="erro-limite">
              <i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>{{ e }}</span>
            </p>
          }
          <app-apoio id="apoio-limite" chave="conversas.limite" />
        }
      </section>

      @if (podeEditar()) {
        <section class="otz-card" aria-labelledby="titulo-mais-acoes">
          <details data-acoes-tecnicas>
          <summary class="otz-secao__titulo" id="titulo-mais-acoes">Ações técnicas</summary>
          <div class="conversa__rotulo">
            <app-ajuda chave="conversas.limparApagar" />
          </div>
          <div class="otz-secao__acoes">
            <button
              class="otz-botao otz-botao--secundario"
              id="conversa-limpar"
              type="button"
              [disabled]="ocupado()"
              (click)="limparContexto()"
            >
              <i class="pi pi-refresh" aria-hidden="true"></i>Recomeçar conversa
            </button>
            <button
              class="otz-botao otz-botao--secundario"
              id="conversa-apagar"
              type="button"
              [disabled]="ocupado()"
              (click)="excluir()"
            >
              <i class="pi pi-trash" aria-hidden="true"></i>Apagar
            </button>
          </div>
          </details>
        </section>
      }
    }

    <ng-template #simNao let-id="id" let-rotulo="rotulo" let-valor="valor" let-campo="campo" let-sim="sim" let-nao="nao">
      <div
        class="otz-segmentado conversa__segmentado"
        role="group"
        [attr.aria-labelledby]="rotulo"
        [attr.data-valor]="valor"
      >
        <button
          class="otz-segmentado__opcao"
          type="button"
          [id]="id + '-sim'"
          [attr.aria-pressed]="valor"
          [disabled]="ocupado() || !podeEditar()"
          (click)="escolher(campo, true)"
        >
          {{ sim ?? 'Sim' }}
        </button>
        <button
          class="otz-segmentado__opcao"
          type="button"
          [id]="id + '-nao'"
          [attr.aria-pressed]="!valor"
          [disabled]="ocupado() || !podeEditar()"
          (click)="escolher(campo, false)"
        >
          {{ nao ?? 'Não' }}
        </button>
      </div>
    </ng-template>
  `,
})
export class ConversaPage implements ComAlteracoesPendentes {
  private readonly servico = inject(ConversasService);
  private readonly agentes = inject(AgentesService);
  private readonly servicos = inject(ServicosService);
  private readonly status = inject(StatusService);
  private readonly router = inject(Router);
  private readonly euService = inject(EuService);
  protected readonly podeEditar = computed(() => this.euService.podeEditar('conversas'));
  // Spec 29: no ATENDIMENTO o destino é sempre o módulo, e o servidor só aceita a troca do dono. Sem
  // perfil conhecido, nem aparece nem carrega os destinos.
  protected readonly podeTrocarDestino = computed(
    () =>
      this.podeEditar() && perfilDaTela(this.euService.eu(), this.status.status()) === 'PESSOAL',
  );
  private readonly confirmacao = inject(Confirmacao);
  protected readonly nome = (c: Conversa): string => nomeDoChat(c.jid, c.apelido);
  // Spec 40, D6: a ponte para o Atendimento só existe na instalação ATENDIMENTO e para quem pode ver
  protected readonly noAtendimento = computed(
    () => perfilDaTela(this.euService.eu(), this.status.status()) === 'ATENDIMENTO',
  );
  protected readonly podeAbrirAtendimento = computed(() => this.euService.pode('atendimento_conversas'));
  private readonly avisos = inject(Avisos);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  protected readonly ilustracoes = ILUSTRACOES;

  // Parâmetro :id da rota (conversa.id).
  readonly id = input.required<number, unknown>({ transform: idDaRota });

  protected readonly conversa = signal<Conversa | null>(null);
  protected readonly carregando = signal(false);
  protected readonly erroCarga = signal<string | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly apelido = signal('');
  // Espelho dos segmentados: um sinal próprio para poder devolvê-los ao estado real se o backend
  // recusar.
  protected readonly marcadas = signal<Record<Chave, boolean>>({
    autorizada: false,
    responder_sempre: false,
  });

  protected readonly tipos = signal<string[]>([]);
  protected readonly destinos = signal<DestinosPorTipo>({});
  protected readonly destinosProntos = signal(false);
  protected readonly erroDestinos = signal<string | null>(null);
  protected readonly tipoDestino = signal<string | null>(null);
  protected readonly idDestino = signal<number | null>(null);

  // hasOwn: o tipo vem do servidor e não pode casar com constructor, toString etc. do protótipo.
  protected readonly candidatos = computed(() => {
    const d = this.destinos();
    const tipo = this.tipoDestino() ?? '';
    return Object.hasOwn(d, tipo) ? d[tipo] : [];
  });
  protected readonly destinoMudou = computed(() => {
    const c = this.conversa();
    const tipo = this.tipoDestino();
    const id = this.idDestino();
    return !!c && !!tipo && id !== null && (tipo !== c.destino_tipo || id !== c.destino_id);
  });

  protected readonly rotuloTipo = rotuloTipoDestino;
  protected readonly usd = formatarUsd;

  // Limite diário: Ilimitado "Sim" é null. "Não" só abre o campo, salvo pelo botão; voltar ao "Sim"
  // salva na hora, como os segmentados de Acesso.
  protected readonly ilimitado = signal(true);
  protected readonly limiteTexto = signal('');
  protected readonly limiteTocado = signal(false);
  private readonly limiteGravado = computed(() => this.conversa()?.limite_diario_usd ?? null);
  protected readonly limiteMudou = computed(() => {
    if (!this.conversa()) return false;
    const gravado = this.limiteGravado();
    if (this.ilimitado()) return gravado !== null;
    return gravado === null || lerUsd(this.limiteTexto()) !== gravado;
  });
  protected readonly erroLimite = computed(() =>
    this.limiteTocado() && !this.ilimitado() && lerUsd(this.limiteTexto()) === null
      ? 'Escreva um valor em dólar, como 0,50 ou 2 (com 0 o assistente não responde nesta conversa).'
      : null,
  );

  // O componente é reaproveitado entre /conversas/A e /conversas/B: a carga de A que ainda não
  // voltou é cancelada ao trocar, para não aparecer na tela de B.
  private carga?: Subscription;
  private cargaDestinos?: Subscription;
  private destinosPedidos = false;
  // O diálogo aberto da conversa anterior sai junto ao trocar de conversa.
  private dialogo?: Subscription;
  // Cada troca de conversa (e a destruição do componente) abre uma nova visita. A resposta de uma
  // ação só mexe na tela da visita que a disparou: comparar o id não basta, porque o usuário pode
  // voltar para a mesma conversa, ou sair do detalhe (Memória, Agentes), antes de ela chegar.
  private visita = 0;

  constructor() {
    effect(() => {
      this.id();
      untracked(() => {
        this.visita++;
        this.dialogo?.unsubscribe();
        this.carregar();
      });
    });
    this.destroyRef.onDestroy(() => {
      this.visita++;
      this.carga?.unsubscribe();
    });
    // Os destinos vêm de Agentes e Serviços: só quem pode trocar o destino precisa deles. O perfil
    // pode chegar depois da tela (spec 29): carrega uma vez, quando passar a poder.
    effect(() => {
      if (!this.podeTrocarDestino() || this.destinosPedidos) return;
      this.destinosPedidos = true;
      untracked(() => this.carregarDestinos());
    });
  }

  alteracoesPendentes(): boolean {
    const c = this.conversa();
    if (!c) return false;
    return this.apelido().trim() !== (c.apelido ?? '') || this.destinoMudou() || this.limiteMudou();
  }

  // Spec 24b: o guard de saída pergunta com o diálogo do design system.
  perguntarDescarte(pergunta: PerguntaConfirmacao): Observable<boolean> {
    return this.confirmacao.perguntar(pergunta);
  }

  protected avisarAoFecharAba(evento: BeforeUnloadEvent): void {
    if (this.alteracoesPendentes()) evento.preventDefault();
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement | HTMLSelectElement).value;
  }

  carregar(): void {
    const id = this.id();
    this.carga?.unsubscribe();
    this.carregando.set(true);
    this.erroCarga.set(null);
    this.conversa.set(null);
    // Ação de outra conversa ainda em andamento não trava esta (a resposta dela é ignorada aqui).
    this.ocupado.set(false);
    this.carga = this.servico
      .obter(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (c) => {
          this.aplicar(c);
          this.carregando.set(false);
        },
        error: (e: unknown) => {
          this.carregando.set(false);
          this.erroCarga.set(mensagemErro(e, 'Não foi possível carregar a conversa.'));
        },
      });
  }

  protected tentarDeNovo(): void {
    // O botão some durante a carga: o foco fica no título, que existe em todos os estados.
    this.carregar();
    this.focar('#titulo-conversa');
  }

  // A resposta de uma ação chega depois que o usuário já pode ter saído desta visita: aí ela
  // não mexe na tela (a lista já foi atualizada pelo serviço), só avisa dizendo de qual conversa era.
  private atual(visita: number): boolean {
    return visita === this.visita;
  }

  // O prefixo do aviso segue a conversa na tela, não a visita: quem saiu de A e voltou para A
  // antes da resposta está lendo A, e o aviso sai sem prefixo.
  private deOutra(c: Conversa, mensagem: string): string {
    const outra = this.outra(c);
    return outra ? `${outra}: ${mensagem}` : mensagem;
  }

  private outra(c: Conversa): string | undefined {
    const mostrando = !this.destroyRef.destroyed && Object.is(c.id, this.id());
    return mostrando ? undefined : this.servico.nomear(c, nomeDoChat(c.jid, c.apelido));
  }

  protected escolherTipo(tipo: string): void {
    this.tipoDestino.set(tipo);
    this.idDestino.set(null);
  }

  protected escolherDestino(valor: string): void {
    this.idDestino.set(valor ? +valor : null);
  }

  // Segmentado Sim/Não: só age quando a opção muda.
  protected escolher(opcao: Opcao, sim: boolean): void {
    if (this.ocupado() || !this.podeEditar()) return;
    if (opcao === 'ilimitado') {
      if (this.ilimitado() !== sim) this.alternarIlimitado(sim);
      return;
    }
    if (this.marcadas()[opcao] === sim) return;
    // Spec 37, D4: revogar a autorização corta a resposta da conversa e pede confirmação; autorizar não.
    if (opcao === 'autorizada' && !sim) {
      const c = this.conversa();
      const visita = this.visita;
      this.dialogo?.unsubscribe();
      this.dialogo = this.confirmacao
        .perguntar({
          titulo: 'Revogar autorização',
          mensagem:
            `${c ? nomeDoChat(c.jid, c.apelido) : 'Esta conversa'} deixa de ser respondida pelo assistente até ser autorizada de novo. ` +
            'As mensagens continuam registradas.',
          confirmar: 'Revogar',
          perigo: true,
        })
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe((ok) => {
          if (ok && this.atual(visita) && !this.ocupado()) this.alternar(opcao, sim);
        });
      return;
    }
    this.alternar(opcao, sim);
  }

  protected salvarApelido(): void {
    if (!this.podeEditar()) return;
    const c = this.conversa();
    const apelido = this.apelido().trim();
    if (!c || this.ocupado() || apelido === (c.apelido ?? '')) return;
    this.alterar({ apelido: apelido || null }, 'Apelido salvo.');
  }

  private alternar(campo: Chave, marcado: boolean): void {
    const ok =
      campo === 'autorizada'
        ? marcado
          ? 'Conversa autorizada.'
          : 'Autorização revogada.'
        : 'Preferência salva.';
    this.marcadas.update((m) => ({ ...m, [campo]: marcado }));
    // Se o backend recusar (ex.: 409 ao autorizar sem destino), o segmentado volta ao estado real.
    this.alterar({ [campo]: marcado }, ok, () =>
      this.marcadas.update((m) => ({ ...m, [campo]: !marcado })),
    );
  }

  private alternarIlimitado(marcado: boolean): void {
    this.ilimitado.set(marcado);
    this.limiteTocado.set(false);
    if (!marcado || this.limiteGravado() === null) return;
    this.alterar({ limite_diario_usd: null }, 'Limite removido: a conversa ficou ilimitada.', () =>
      this.ilimitado.set(false),
    );
  }

  protected salvarLimite(): void {
    if (!this.podeEditar()) return;
    this.limiteTocado.set(true);
    const valor = lerUsd(this.limiteTexto());
    if (this.ocupado() || this.ilimitado() || valor === null || !this.limiteMudou()) return;
    this.alterar({ limite_diario_usd: valor }, 'Limite diário salvo.');
  }

  protected trocarDestino(): void {
    const c = this.conversa();
    const tipo = this.tipoDestino();
    const id = this.idDestino();
    if (!c || !tipo || id === null || this.ocupado() || !this.podeTrocarDestino()) return;
    const visita = this.visita;
    const origem = this.origemDoFoco();
    this.ocupado.set(true);
    this.servico.trocarDestino(c.id, tipo, id).subscribe({
      next: (nova) => {
        this.avisos.sucesso(this.deOutra(c, 'Destino trocado.'));
        if (!this.atual(visita)) return;
        this.ocupado.set(false);
        this.aplicar(nova, { manterApelido: true, manterLimite: true });
        this.recuperarFoco(origem, '#titulo-conversa');
      },
      error: (e: unknown) => {
        this.avisos.erro(e, 'Não foi possível trocar o destino.', this.outra(c));
        if (!this.atual(visita)) return;
        this.ocupado.set(false);
        this.recuperarFoco(origem, '#titulo-conversa');
      },
    });
  }

  protected limparContexto(): void {
    const c = this.conversa();
    if (!c || this.ocupado()) return;
    const visita = this.visita;
    this.dialogo?.unsubscribe();
    this.dialogo = this.confirmacao
      .perguntar({
        titulo: 'Recomeçar conversa',
        mensagem:
          'O assistente recomeça o contexto desta conversa do zero: as próximas respostas não levam em conta o que foi dito antes.\n\n' +
          'Nenhuma mensagem é apagada: elas continuam visíveis na Memória.',
        confirmar: 'Recomeçar conversa',
      })
      // Ao sair da tela com o diálogo aberto, ele sai junto.
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((ok) => {
        if (!ok || !this.atual(visita)) return;
        this.ocupado.set(true);
        this.servico.limparHistorico(c.id).subscribe({
          next: (nova) => {
            this.avisos.sucesso(
              this.deOutra(c, 'Contexto limpo: a próxima resposta começa do zero.'),
            );
            if (!this.atual(visita)) return;
            this.ocupado.set(false);
            this.aplicar(nova, { manterApelido: true, manterDestino: true, manterLimite: true });
            this.recuperarFoco('#conversa-limpar', '#titulo-conversa');
          },
          error: (e: unknown) => {
            this.avisos.erro(e, 'Não foi possível limpar o contexto.', this.outra(c));
            if (!this.atual(visita)) return;
            this.ocupado.set(false);
            this.recuperarFoco('#conversa-limpar', '#titulo-conversa');
          },
        });
      });
  }

  protected excluir(): void {
    const c = this.conversa();
    if (!c || this.ocupado()) return;
    const visita = this.visita;
    const nome = nomeDoChat(c.jid, c.apelido);
    this.dialogo?.unsubscribe();
    this.dialogo = this.confirmacao
      .perguntar({
        titulo: 'Apagar conversa',
        mensagem: `Apagar a conversa ${nome}? As mensagens, os fatos e o perfil dela também são apagados. Esta ação não pode ser desfeita.`,
        confirmar: 'Apagar',
        perigo: true,
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((ok) => {
        if (!ok || !this.atual(visita)) return;
        this.ocupado.set(true);
        this.servico.excluir(c.id).subscribe({
          next: () => {
            this.status.atualizar();
            this.avisos.sucesso(this.deOutra(c, 'Conversa apagada.'));
            if (!this.atual(visita)) return;
            this.ocupado.set(false);
            // A conversa não existe mais: o que estava sem salvar não tem para onde ir.
            this.conversa.set(null);
            void this.router.navigate(['/conversas']).then((navegou) => {
              // A lista fica montada: o foco vai para o título dela.
              if (navegou) document.getElementById('conversas-titulo-lista')?.focus();
            });
          },
          error: (e: unknown) => {
            this.avisos.erro(e, 'Não foi possível apagar a conversa.', this.outra(c));
            if (!this.atual(visita)) return;
            this.ocupado.set(false);
            this.recuperarFoco('#conversa-apagar', '#titulo-conversa');
          },
        });
      });
  }

  private alterar(dados: ConversaAlteracao, ok: string, desfazer?: () => void): void {
    const c = this.conversa();
    if (!c) return;
    const visita = this.visita;
    const origem = this.origemDoFoco();
    this.ocupado.set(true);
    this.servico.alterar(c.id, dados).subscribe({
      next: (nova) => {
        if (dados.autorizada !== undefined) this.status.atualizar();
        this.avisos.sucesso(this.deOutra(c, ok));
        if (!this.atual(visita)) return;
        this.ocupado.set(false);
        // Salvar um campo não descarta o que está sendo editado no outro.
        this.aplicar(nova, {
          manterApelido: dados.apelido === undefined,
          manterDestino: true,
          manterLimite: dados.limite_diario_usd === undefined,
        });
        this.recuperarFoco(origem, '#titulo-conversa');
      },
      error: (e: unknown) => {
        // Spec 24b: o 409 de autorizar sem destino tem texto da tela, não o detail técnico.
        const erro = dados.autorizada === true ? erroAoAutorizar(e) : e;
        this.avisos.erro(erro, 'Não foi possível salvar.', this.outra(c));
        if (!this.atual(visita)) return;
        this.ocupado.set(false);
        desfazer?.();
        this.recuperarFoco(origem, '#titulo-conversa');
      },
    });
  }

  private aplicar(
    c: Conversa,
    manter: { manterApelido?: boolean; manterDestino?: boolean; manterLimite?: boolean } = {},
  ): void {
    const anterior = this.conversa();
    const apelidoSujo = !!anterior && this.apelido().trim() !== (anterior.apelido ?? '');
    const destinoSujo = this.destinoMudou();
    const limiteSujo = this.limiteMudou();
    this.conversa.set(c);
    this.marcadas.set({ autorizada: c.autorizada, responder_sempre: c.responder_sempre });
    if (!(manter.manterApelido && apelidoSujo)) this.apelido.set(c.apelido ?? '');
    if (!(manter.manterDestino && destinoSujo)) {
      this.tipoDestino.set(c.destino_tipo ?? this.tipos()[0] ?? null);
      this.idDestino.set(c.destino_id);
    }
    if (!(manter.manterLimite && limiteSujo)) {
      const limite = c.limite_diario_usd ?? null;
      this.ilimitado.set(limite === null);
      this.limiteTexto.set(usdParaCampo(limite));
      this.limiteTocado.set(false);
    }
  }

  carregarDestinos(): void {
    this.erroDestinos.set(null);
    this.destinosProntos.set(false);
    this.cargaDestinos?.unsubscribe();
    this.cargaDestinos = this.agentes
      .opcoes()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (o) => {
          this.tipos.set(o.tipos_destino);
          if (!this.tipoDestino()) this.tipoDestino.set(o.tipos_destino[0] ?? null);
          this.cargaDestinos = carregarDestinos(this.agentes, this.servicos)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
              next: (d) => {
                this.destinos.set(d);
                this.destinosProntos.set(true);
              },
              error: (e: unknown) => this.falhaDestinos(e),
            });
        },
        error: (e: unknown) => this.falhaDestinos(e),
      });
  }

  private falhaDestinos(e: unknown): void {
    this.erroDestinos.set(
      mensagemErro(e, 'Não foi possível carregar os agentes e serviços para escolher o destino.'),
    );
  }

  // O botão (ou a opção do segmentado) que disparou a ação fica desabilitado durante o pedido e perde
  // o foco; guarda-se o id dele para devolver o foco depois.
  private origemDoFoco(): string | null {
    const ativo = document.activeElement;
    return ativo instanceof HTMLElement && ativo.id && this.host.nativeElement.contains(ativo)
      ? `#${ativo.id}`
      : null;
  }

  // Foco depois da próxima renderização, quando o destino já existe. Fora da tela (resposta que chegou
  // depois de sair), nada: sem view, o afterNextRender lançaria NG0911.
  private focar(seletor: string): void {
    if (this.destroyRef.destroyed) return;
    afterNextRender(
      { write: () => this.host.nativeElement.querySelector<HTMLElement>(seletor)?.focus() },
      { injector: this.injector },
    );
  }

  // Se o foco estava num botão que sumiu ou ficou desabilitado (ou caiu no body), vai para o primeiro
  // destino que existir e aceitar foco.
  private recuperarFoco(...seletores: (string | null)[]): void {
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
          if (!perdido) return;
          for (const seletor of seletores) {
            if (!seletor) continue;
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
