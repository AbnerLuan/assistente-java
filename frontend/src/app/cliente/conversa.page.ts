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
import { DatePipe } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { interval } from 'rxjs';
import {
  AtendimentoService,
  INTERVALO_ATENDIMENTO_MS,
  LIMITE_MENSAGEM_PAINEL,
} from '../atendimento/atendimento.service';
import { BolhaMensagem, ImagemDaBolha } from '../atendimento/bolha/bolha-mensagem';
import { MemoriaDoContatoSecao } from './memoria-do-contato';
import { HorariosDaConversa } from './agenda/horarios-da-conversa';
import { montarLinhaDoTempo } from '../conversas/memoria/linha-do-tempo';
import {
  ConversaAtendimento,
  DetalheAtendimento,
  EstadoAtendimento,
  Mensagem,
  MensagemAtendimento,
} from '../core/api';
import { EuService } from '../core/eu.service';
import { Avisos } from '../shared/avisos';
import { mensagemErro } from '../shared/erro';
import { contatoDoWhatsapp } from '../shared/formatos-da-equipe';
import { PainelDoClienteService } from './painel-do-cliente.service';
import {
  ROTULO_IA_DESLIGADA,
  ROTULO_IA_FORA_DO_HORARIO,
  ROTULO_IA_ACOMPANHADA,
  ROTULO_IA_PAUSADA_NO_NUMERO,
  TEXTO_IA_NAO_RESPONDE,
  eventoDoCliente,
  motivoDaTransferencia,
  seloDaConversa,
} from './rotulos-do-cliente';

// O detalhe vem sem o conteúdo cru: vira a Mensagem da linha do tempo.
function comoMensagem(m: MensagemAtendimento): Mensagem {
  return {
    id: m.id,
    jid: '',
    papel: m.papel,
    autor_jid: null,
    autor_nome: m.autor_nome,
    conteudo: m.texto,
    criado_em: m.criado_em,
    tipo: m.tipo,
    // U16: duas pessoas da equipe seguidas são sequências diferentes (a chave da sequência usa o autor)
    autor: m.papel === 'atendente' ? m.autor_nome : null,
    texto: m.texto,
  };
}

// Spec G (G3): o apelido da conversa (até 60 caracteres, o mesmo limite da lista de números ignorados) e a "Situação agora" na língua de quem lê.
export const LIMITE_DO_APELIDO = 60;
const SITUACAO_AGORA: Record<EstadoAtendimento, string> = {
  ia: 'IA',
  humano: 'Com a equipe',
  silenciada: 'Pausada',
};

// U16: quantos eventos de "O que aconteceu" aparecem antes do "Ver tudo"
export const EVENTOS_VISIVEIS = 2;
// Quanto da distância até o fim ainda conta como "está no fim" (o chat acompanha a mensagem nova só quem está no fim)
const FOLGA_FIM_PX = 24;

// Os dígitos que a dona digita para confirmar que quer apagar os dados do contato (D17.5).
export const DIGITOS_DA_CONFIRMACAO = 4;

function valorDoCampo(evento: Event): string {
  return (evento.target as HTMLInputElement).value;
}

function finalDoTelefone(jid: string): string {
  const digitos = (/^(\d+)(?::\d+)?@/.exec(jid)?.[1] ?? '').slice(-DIGITOS_DA_CONFIRMACAO);
  return digitos;
}

// Uma conversa do painel do cliente (spec P, D4 e D17): as mensagens e as passagens para a equipe na língua do dono do negócio, e as ações dela
// (Eu respondo, Devolver à IA, Pausar a IA, responder, bloquear, apagar os dados). Em tela cheia no celular, com "Voltar". Nada da conversa vai
// para o armazenamento do navegador nem para o título da aba; a imagem fica só em blob na memória e é revogada ao sair.
@Component({
  selector: 'app-conversa-do-cliente',
  imports: [RouterLink, DatePipe, BolhaMensagem, MemoriaDoContatoSecao, HorariosDaConversa],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    // U16: a classe liga o layout de chat do casco (shell-do-cliente.css): o conteúdo não rola, quem rola são as mensagens
    class: 'conversa-chat',
    '(document:click)': 'fecharMaisOpcoesFora($event)',
    '(keydown.escape)': 'maisOpcoes.set(false)',
  },
  styleUrls: ['./cliente.css', './conversa.page.css'],
  template: `
    <div class="conversa-chat__topo">
      <a
        class="otz-botao otz-botao--secundario cliente-alvo conversa-chat__voltar-link"
        routerLink="/cliente/conversas"
        data-voltar
        aria-label="Voltar para as conversas"
        ><i class="pi pi-arrow-left" aria-hidden="true"></i><span class="conversa-chat__voltar">Voltar</span></a
      >
      @if (detalhe(); as d) {
        <h1 class="otz-cabecalho-pagina__titulo conversa-chat__nome" data-contato>{{ nome() }}</h1>
        <span class="otz-tag" [class]="tag()" data-situacao>{{ rotulo() }}</span>
        @if (d.ia_desligada) {
          <span class="otz-tag otz-tag--neutra" data-ia-desligada>{{ rotuloIaDesligada }}</span>
        }
        <span class="conversa-chat__quebra" aria-hidden="true"></span>
        <div class="cliente-acoes conversa-chat__acoes" data-acoes>
          @if (podeMudarEstado()) {
            @if (d.estado !== 'humano') {
              <button
                type="button"
                class="otz-botao cliente-alvo"
                data-acao="assumir"
                [disabled]="ocupado()"
                (click)="mudar('humano')"
              >
                <i class="pi pi-user" aria-hidden="true"></i>Eu respondo
              </button>
            }
            @if (d.estado !== 'ia') {
              <button
                type="button"
                class="otz-botao otz-botao--secundario cliente-alvo"
                data-acao="devolver"
                [disabled]="ocupado()"
                (click)="mudar('ia')"
              >
                <i class="pi pi-sparkles" aria-hidden="true"></i>Devolver à IA
              </button>
            }
          }
          <button
            type="button"
            class="otz-botao otz-botao--secundario cliente-alvo"
            aria-label="Opções da conversa"
            aria-controls="conversa-opcoes"
            [attr.aria-expanded]="opcoesAbertas()"
            data-opcoes
            (click)="opcoesAbertas.set(!opcoesAbertas())"
          >
            <i class="pi pi-sliders-h" aria-hidden="true"></i><span>Opções<span class="conversa-chat__rotulo-longo"> da conversa</span></span>
          </button>
          @if (temMaisOpcoes()) {
            <div class="cliente-mais-opcoes" data-mais-opcoes-caixa>
              <button
                type="button"
                class="otz-botao otz-botao--secundario cliente-alvo"
                aria-haspopup="menu"
                aria-controls="conversa-mais-opcoes"
                [attr.aria-expanded]="maisOpcoes()"
                aria-label="Mais opções"
                data-mais-opcoes
                (click)="maisOpcoes.set(!maisOpcoes())"
              >
                <i class="pi pi-ellipsis-h" aria-hidden="true"></i><span class="conversa-chat__rotulo-mais">Mais opções</span>
              </button>
              @if (maisOpcoes()) {
                <div
                  class="cliente-mais-opcoes__menu"
                  id="conversa-mais-opcoes"
                  role="menu"
                  data-mais-opcoes-menu
                >
                  @if (podeMudarEstado() && d.estado !== 'silenciada') {
                    <button
                      type="button"
                      role="menuitem"
                      class="cliente-menu-item"
                      data-acao="pausar"
                      [disabled]="ocupado()"
                      (click)="maisOpcoes.set(false); mudar('silenciada')"
                    >
                      <i class="pi pi-volume-off" aria-hidden="true"></i>Pausar a IA nesta conversa
                    </button>
                  }
                  @if (podeBloquear()) {
                    <button
                      type="button"
                      role="menuitem"
                      class="cliente-menu-item"
                      data-acao="bloquear"
                      [disabled]="ocupado()"
                      (click)="maisOpcoes.set(false); alternarBloqueio(d)"
                    >
                      <i class="pi pi-ban" aria-hidden="true"></i
                      >{{ d.bloqueado ? 'Desbloquear contato' : 'Bloquear contato' }}
                    </button>
                  }
                  @if (podeApagar()) {
                    @if (podeMudarEstado() || podeBloquear()) {
                      <hr class="cliente-menu-separador" role="separator" data-separador />
                    }
                    <button
                      type="button"
                      role="menuitem"
                      class="cliente-menu-item cliente-menu-item--perigo"
                      data-acao="apagar"
                      (click)="maisOpcoes.set(false); confirmandoApagar.set(!confirmandoApagar())"
                    >
                      <i class="pi pi-trash" aria-hidden="true"></i>Apagar os dados do contato
                    </button>
                  }
                </div>
              }
            </div>
          }
        </div>
      }
    </div>
    @if (erro(); as e) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="conversa">
        <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
      </div>
    }
    @if (detalhe(); as d) {
      @if (d.estado === 'humano' && d.aguardando_humano_desde) {
        <div class="otz-mensagem otz-mensagem--alerta" role="status" data-espera>
          <i class="pi pi-clock" aria-hidden="true"></i>
          <span>
            Esperando você desde
            <time [attr.datetime]="d.aguardando_humano_desde">{{
              d.aguardando_humano_desde | date: 'dd/MM HH:mm'
            }}</time
            >. A IA passou para a equipe: {{ motivo() }}
          </span>
        </div>
      }

      @if (podeApagar() && confirmandoApagar()) {
        <form
          class="otz-card cliente-caixa"
          (submit)="$event.preventDefault(); apagar(d)"
          data-confirmar-apagar
        >
          <p>
            Isto apaga de vez as mensagens e o histórico de <strong data-nome-a-apagar>{{ nome() }}</strong
            >. Para confirmar, digite os {{ digitos }} últimos números do telefone dele.
          </p>
          <input
            class="otz-campo__controle"
            inputmode="numeric"
            autocomplete="off"
            [maxLength]="digitos"
            aria-label="Últimos números do telefone"
            [value]="confirmacao()"
            (input)="confirmacao.set(valorDe($event))"
          />
          <button
            type="submit"
            class="otz-botao otz-botao--perigo cliente-alvo"
            [disabled]="ocupado() || !confirmacaoConfere()"
          >
            Apagar
          </button>
        </form>
      }

      @if (opcoesAbertas()) {
        <div class="conversa-chat__opcoes" id="conversa-opcoes" data-opcoes-painel>
          <section class="otz-card cliente-caixa" aria-labelledby="config-da-conversa" data-config>
            <h2 class="otz-secao__titulo" id="config-da-conversa">Configurar esta conversa</h2>
            <form class="cliente-caixa" (submit)="$event.preventDefault(); salvarApelido()" data-config-apelido>
              <label class="otz-campo__rotulo" for="conversa-apelido">Apelido</label>
              <input
                id="conversa-apelido"
                class="otz-campo__controle"
                autocomplete="off"
                [maxLength]="limiteApelido"
                [value]="apelido()"
                [attr.disabled]="podeMudarEstado() ? null : ''"
                (input)="digitarApelido($event)"
              />
              <p class="otz-kpi__referencia">O apelido aparece na lista de conversas.</p>
              @if (erroDoApelido(); as e) {
                <p class="otz-campo__erro" role="alert" data-erro="apelido">
                  <i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>{{ e }}</span>
                </p>
              }
              @if (podeMudarEstado()) {
                <button
                  type="submit"
                  class="otz-botao otz-botao--secundario cliente-alvo"
                  data-salvar-apelido
                  [disabled]="ocupado() || !apelidoMudou()"
                >
                  Salvar apelido
                </button>
              }
            </form>

            <div class="cliente-caixa" role="radiogroup" aria-labelledby="ia-responde-rotulo" data-ia-responde>
              <span class="otz-campo__rotulo" id="ia-responde-rotulo">IA responde esta conversa</span>
              <div class="cliente-acoes">
                <button
                  type="button"
                  role="radio"
                  class="otz-botao otz-botao--secundario cliente-alvo cliente-opcao"
                  [attr.aria-checked]="iaResponde()"
                  data-ia-sim
                  [disabled]="ocupado() || !podeMudarIa()"
                  (click)="definirIa(true)"
                >
                  @if (iaResponde()) {
                    <i class="pi pi-check" aria-hidden="true"></i>
                  }
                  Sim
                </button>
                <button
                  type="button"
                  role="radio"
                  class="otz-botao otz-botao--secundario cliente-alvo cliente-opcao"
                  [attr.aria-checked]="!iaResponde()"
                  data-ia-nao
                  [disabled]="ocupado() || !podeMudarIa()"
                  (click)="definirIa(false)"
                >
                  @if (!iaResponde()) {
                    <i class="pi pi-check" aria-hidden="true"></i>
                  }
                  Não
                </button>
              </div>
              @if (!iaResponde()) {
                <p class="otz-kpi__referencia" data-ia-nao-texto>{{ textoNao }}</p>
              } @else if (fraseDoNumero(); as frase) {
                <p class="otz-kpi__referencia" data-ia-numero-nao>{{ frase }}</p>
              }
            </div>

            <app-memoria-do-contato [conversaId]="d.conversa_id" />

            <!-- Spec AG3, DAG3.14: os próximos horários desta conversa (só com o item agenda no menu) -->
            <app-horarios-da-conversa [conversaId]="d.conversa_id" [nome]="nome()" />

            <div class="cliente-caixa" data-situacao-agora>
              <span class="otz-campo__rotulo">Situação agora</span>
              <span class="otz-tag" [class]="tag()" data-situacao-agora-valor>{{ situacaoAgora() }}</span>
              @if (d.estado !== 'ia' && podeMudarEstado()) {
                <button
                  type="button"
                  class="otz-botao otz-botao--secundario cliente-alvo"
                  data-config-devolver
                  [disabled]="ocupado()"
                  (click)="mudar('ia')"
                >
                  <i class="pi pi-sparkles" aria-hidden="true"></i>Devolver para a IA
                </button>
              }
            </div>
          </section>

          @if (eventos().length) {
            <section class="otz-card" aria-labelledby="historico-da-conversa" data-eventos>
              <h2 class="otz-secao__titulo" id="historico-da-conversa">
                <button
                  type="button"
                  class="cliente-recolher"
                  aria-controls="historico-lista"
                  [attr.aria-expanded]="historicoAberto()"
                  data-historico
                  (click)="historicoAberto.set(!historicoAberto())"
                >
                  O que aconteceu
                  <i class="pi" [class]="historicoAberto() ? 'pi-angle-up' : 'pi-angle-down'" aria-hidden="true"></i>
                </button>
              </h2>
              @if (historicoAberto()) {
                <ul class="cliente-lista" id="historico-lista" data-historico-lista>
                  @for (ev of eventosVisiveis(); track ev.id) {
                    <li class="cliente-evento">
                      <time class="otz-kpi__referencia" [attr.datetime]="ev.criado_em">{{
                        ev.criado_em | date: 'dd/MM HH:mm'
                      }}</time>
                      {{ ev.texto }}
                    </li>
                  }
                </ul>
                @if (eventos().length > eventosVisiveisMax && !todosOsEventos()) {
                  <button
                    type="button"
                    class="otz-botao otz-botao--secundario cliente-alvo"
                    data-ver-tudo
                    (click)="todosOsEventos.set(true)"
                  >
                    Ver tudo ({{ eventos().length }})
                  </button>
                }
              }
            </section>
          }
        </div>
      }

      <div
        #historico
        class="conversa-chat__rolagem"
        role="region"
        aria-label="Mensagens da conversa"
        tabindex="0"
        data-rolagem
      >
        @if (temAnteriores()) {
          <button
            type="button"
            class="otz-botao otz-botao--secundario cliente-alvo conversa-chat__anteriores"
            data-anteriores
            [disabled]="carregandoAnteriores()"
            (click)="verAnteriores(d)"
          >
            {{ carregandoAnteriores() ? 'Carregando…' : 'Ver mensagens anteriores' }}
          </button>
        }
        <ul class="cliente-mensagens" data-mensagens>
          @for (item of itens(); track item.mensagem.id) {
            <li [attr.data-lado]="item.lado">
              @if (item.separador) {
                <p class="cliente-evento">
                  <span class="otz-tag otz-tag--neutra otz-tag--pequena">{{ item.separador }}</span>
                </p>
              }
              <app-bolha-mensagem
                [item]="item"
                [autorNome]="item.mensagem.autor_nome"
                [rotulos]="{ atendente: 'Equipe' }"
                [agruparAutor]="true"
                [imagem]="imagemDe(item.mensagem.id)"
                [peloPainel]="false"
                (verImagem)="verImagem(d, item.mensagem.id)"
              />
            </li>
          }
        </ul>
      </div>

      @if (podeEnviar()) {
        <form class="conversa-chat__envio" (submit)="$event.preventDefault(); enviar(d)" data-envio>
          <label class="otz-sr-only" for="cliente-resposta">Responder por aqui</label>
          <div class="conversa-chat__campo">
            <textarea
              id="cliente-resposta"
              class="otz-campo__controle"
              rows="2"
              placeholder="Responder por aqui"
              [maxLength]="limite"
              [value]="texto()"
              (input)="texto.set(valorDe($event))"
              [attr.disabled]="enviando() ? '' : null"
            ></textarea>
            <button
              type="submit"
              class="otz-botao cliente-alvo"
              [class.otz-botao--secundario]="d.estado !== 'humano'"
              [disabled]="enviando() || !texto().trim()"
              data-enviar
            >
              {{ enviando() ? 'Enviando…' : 'Enviar' }}
            </button>
          </div>
          @if (d.estado === 'ia') {
            <p class="otz-kpi__referencia" data-aviso-ia>Ao responder, a IA para de responder esta conversa.</p>
          }
          @if (erroDoEnvio(); as e) {
            <p class="otz-campo__erro" role="alert" data-erro="envio">
              <i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>{{ e }}</span>
            </p>
          }
        </form>
      }
    } @else if (!erro()) {
      <div class="otz-estado" aria-busy="true"><p class="otz-estado__texto">Carregando…</p></div>
    }
  `,
})
export class ConversaPage {
  // O :id da rota (withComponentInputBinding)
  readonly id = input.required<string>();

  private readonly servico = inject(AtendimentoService);
  private readonly euService = inject(EuService);
  private readonly painel = inject(PainelDoClienteService);
  private readonly avisos = inject(Avisos);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  // U16: as mensagens têm rolagem própria; abre na última e guarda a posição ao carregar as anteriores
  private readonly historico = viewChild<ElementRef<HTMLElement>>('historico');
  private forcarFim = true;

  protected readonly limite = LIMITE_MENSAGEM_PAINEL;
  protected readonly digitos = DIGITOS_DA_CONFIRMACAO;
  protected readonly detalhe = signal<DetalheAtendimento | null>(null);
  protected readonly erro = signal<string | null>(null);
  protected readonly anteriores = signal<MensagemAtendimento[]>([]);
  protected readonly ocupado = signal(false);
  protected readonly texto = signal('');
  protected readonly enviando = signal(false);
  protected readonly erroDoEnvio = signal<string | null>(null);
  protected readonly confirmandoApagar = signal(false);
  // W3: pausar, bloquear e apagar ficam no menu "Mais opções"; "O que aconteceu" vem recolhido
  protected readonly maisOpcoes = signal(false);
  protected readonly historicoAberto = signal(false);
  // U16: o cartão "Configurar esta conversa" e "O que aconteceu" ficam recolhidos e abrem por "Opções da conversa"
  protected readonly opcoesAbertas = signal(false);
  protected readonly todosOsEventos = signal(false);
  protected readonly eventosVisiveisMax = EVENTOS_VISIVEIS;
  protected readonly carregandoAnteriores = signal(false);
  private readonly inicioAlcancado = signal(false);
  protected readonly confirmacao = signal('');
  // Spec G (G3): o apelido em edição (só substitui o do servidor enquanto a pessoa não mexeu) e o erro dele
  protected readonly limiteApelido = LIMITE_DO_APELIDO;
  protected readonly textoNao = TEXTO_IA_NAO_RESPONDE;
  protected readonly rotuloIaDesligada = ROTULO_IA_DESLIGADA;
  protected readonly apelido = signal('');
  protected readonly erroDoApelido = signal<string | null>(null);
  private apelidoSujo = false;
  private readonly imagens = signal(new Map<number, ImagemDaBolha>());
  private chave = crypto.randomUUID();

  protected readonly nome = computed(() => {
    const d = this.detalhe();
    // U16: o apelido; sem ele, o número como a pessoa lê, "(85) 98466-2609"
    return d ? ((typeof d.nome === 'string' ? d.nome.trim() : '') || contatoDoWhatsapp(d.jid)) : '';
  });
  // U4: o selo cruza a conversa com a resposta da IA no número dela
  private readonly selo = computed(() => {
    const d = this.detalhe();
    return d ? seloDaConversa(d, this.painel.iaDoNumero(d.numero_id)) : null;
  });
  protected readonly rotulo = computed(() => this.selo()?.rotulo ?? '');
  protected readonly tag = computed(() => this.selo()?.tag ?? '');
  // A frase do número, quando ele não deixa a IA responder (a mesma de Meu WhatsApp e de WhatsApp e IA)
  protected readonly fraseDoNumero = computed(() => {
    const ia = this.painel.iaDoNumero(this.detalhe()?.numero_id);
    return ia && !ia.responde ? ia.frase : null;
  });
  protected readonly motivo = computed(() =>
    this.detalhe() ? motivoDaTransferencia(this.detalhe()!) : '',
  );
  protected readonly iaResponde = computed(() => !this.detalhe()?.ia_desligada);
  protected readonly situacaoAgora = computed(() => {
    const d = this.detalhe();
    const d2 = d;
    if (!d2) return '';
    // "Situação agora" e o selo do topo contam a mesma história (U4)
    const r = this.selo()?.rotulo;
    if (r === ROTULO_IA_PAUSADA_NO_NUMERO) return 'Pausada neste número';
    if (r === ROTULO_IA_ACOMPANHADA) return ROTULO_IA_ACOMPANHADA;
    return r === ROTULO_IA_FORA_DO_HORARIO ? 'Responde fora do horário' : SITUACAO_AGORA[d2.estado];
  });
  protected readonly apelidoMudou = computed(
    () => this.apelido().trim() !== (this.detalhe()?.nome ?? '').trim(),
  );
  protected readonly itens = computed(() => {
    const d = this.detalhe();
    return d ? montarLinhaDoTempo([...this.anteriores(), ...d.mensagens].map(comoMensagem)) : [];
  });
  protected readonly temAnteriores = computed(() => {
    const d = this.detalhe();
    return !!d?.mensagens_anteriores && !this.inicioAlcancado();
  });
  protected readonly eventos = computed(() =>
    (this.detalhe()?.eventos ?? []).flatMap((ev) => {
      const texto = eventoDoCliente(ev);
      return texto ? [{ id: ev.id, criado_em: ev.criado_em, texto }] : [];
    }),
  );
  // Os dois últimos primeiro; "Ver tudo" mostra todos, em ordem cronológica
  protected readonly eventosVisiveis = computed(() =>
    this.todosOsEventos() ? this.eventos() : this.eventos().slice(-EVENTOS_VISIVEIS),
  );
  protected readonly podeMudarEstado = computed(() =>
    this.euService.podeEditar('atendimento_conversas'),
  );
  // "IA responde" grava na lista "Não é cliente": o servidor pede a função das listas além da das conversas (spec O, O3)
  protected readonly podeMudarIa = computed(
    () => this.euService.podeEditar('atendimento_conversas') && this.euService.podeEditar('atendimento_bloqueios'),
  );
  protected readonly podeEnviar = computed(() => this.euService.podeEditar('atendimento_envio'));
  protected readonly podeBloquear = computed(() =>
    this.euService.podeEditar('atendimento_bloqueios'),
  );
  // D17.5: excluir os dados do contato é só do responsável
  protected readonly podeApagar = computed(
    () =>
      this.euService.podeEditar('atendimento_exclusao') &&
      this.painel.painel()?.responsavel === true,
  );
  protected readonly temMaisOpcoes = computed(
    () =>
      (this.podeMudarEstado() && this.detalhe()?.estado !== 'silenciada') ||
      this.podeBloquear() ||
      this.podeApagar(),
  );
  protected readonly confirmacaoConfere = computed(() => {
    const d = this.detalhe();
    const esperado = d ? finalDoTelefone(d.jid) : '';
    return esperado.length === DIGITOS_DA_CONFIRMACAO && this.confirmacao().trim() === esperado;
  });

  constructor() {
    // U4: a resposta da IA no número muda fora da tela (conexão, modo, limite): relê ao abrir a conversa
    this.painel.carregar(true).subscribe();
    effect(() => {
      this.id();
      untracked(() => {
        this.liberarImagens();
        this.detalhe.set(null);
        this.anteriores.set([]);
        this.inicioAlcancado.set(false);
        this.carregandoAnteriores.set(false);
        this.forcarFim = true;
        this.opcoesAbertas.set(false);
        this.todosOsEventos.set(false);
        this.historicoAberto.set(false);
        this.apelidoSujo = false;
        this.apelido.set('');
        this.erroDoApelido.set(null);
        this.carregar();
      });
    });
    interval(INTERVALO_ATENDIMENTO_MS)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => this.carregar(true));
    // Ao sair da conversa, as imagens abertas (blob na memória) são revogadas
    this.destroyRef.onDestroy(() => this.liberarImagens());
  }

  protected fecharMaisOpcoesFora(evento: Event): void {
    if (!this.maisOpcoes()) return;
    const alvo = evento.target as Element | null;
    if (!alvo?.closest?.('[data-mais-opcoes-caixa]')) this.maisOpcoes.set(false);
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  private idNumerico(): number {
    return Number(this.id());
  }

  private carregar(silencioso = false): void {
    const id = this.idNumerico();
    if (!Number.isSafeInteger(id)) {
      this.erro.set('Conversa inválida: abra pela lista de conversas.');
      return;
    }
    this.servico.detalhe(id).subscribe({
      next: (d) => {
        if (id !== this.idNumerico()) return;
        // Rola ao fim na primeira carga, depois de enviar, ou se a pessoa já estava no fim (quem lê o começo não é puxado)
        const el = this.historico()?.nativeElement;
        const noFim = !el || el.scrollHeight - el.scrollTop - el.clientHeight <= FOLGA_FIM_PX;
        const rolar = noFim || this.forcarFim;
        this.forcarFim = false;
        this.guardarQueSaiuDaJanela(d);
        this.detalhe.set(d);
        if (rolar) this.rolarParaOFim();
        if (!this.apelidoSujo) this.apelido.set(d.nome ?? '');
        this.erro.set(null);
      },
      error: (e: unknown) => {
        if (id !== this.idNumerico()) return;
        if (!silencioso || !this.detalhe())
          this.erro.set(mensagemErro(e, 'Não foi possível abrir a conversa.'));
      },
    });
  }

  // A janela das últimas mensagens do detalhe anda com o polling: o que saiu dela por cima passa para as anteriores (quando já foram carregadas),
  // para não abrir buraco entre as páginas carregadas e o detalhe.
  private guardarQueSaiuDaJanela(novo: DetalheAtendimento): void {
    const antigas = this.detalhe()?.mensagens ?? [];
    if (!this.anteriores().length || !antigas.length || !novo.mensagens.length) return;
    const menor = Math.min(...novo.mensagens.map((m) => m.id));
    const saiu = antigas.filter((m) => m.id < menor);
    if (!saiu.length) return;
    this.anteriores.update((a) => {
      const ids = new Set(a.map((m) => m.id));
      return [...a, ...saiu.filter((m) => !ids.has(m.id))].sort((x, y) => x.id - y.id);
    });
  }

  private rolarParaOFim(): void {
    afterNextRender(
      {
        write: () => {
          const e = this.historico()?.nativeElement;
          if (e) e.scrollTop = e.scrollHeight;
        },
      },
      { injector: this.injector },
    );
  }

  protected mudar(estado: EstadoAtendimento): void {
    const d = this.detalhe();
    if (!d || this.ocupado()) return;
    this.ocupado.set(true);
    this.servico.mudarEstado(d.conversa_id, estado).subscribe({
      next: () => {
        this.ocupado.set(false);
        this.carregar(true);
      },
      error: (e: unknown) => {
        this.ocupado.set(false);
        this.avisos.erro(e, 'Não foi possível mudar a conversa. Tente de novo.');
      },
    });
  }

  protected digitarApelido(evento: Event): void {
    this.apelidoSujo = true;
    this.erroDoApelido.set(null);
    this.apelido.set(valorDoCampo(evento));
  }

  // O que a configuração devolve (a conversa sem as mensagens) entra no detalhe aberto
  private aplicar(r: ConversaAtendimento): void {
    this.detalhe.update((d) => (d ? { ...d, ...r } : d));
  }

  protected salvarApelido(): void {
    const d = this.detalhe();
    if (!d || this.ocupado() || !this.apelidoMudou()) return;
    this.ocupado.set(true);
    this.servico.configurarConversa(d.conversa_id, { apelido: this.apelido().trim() || null }).subscribe({
      next: (r) => {
        this.ocupado.set(false);
        this.apelidoSujo = false;
        this.aplicar(r);
        this.apelido.set(r.nome ?? '');
        this.avisos.sucesso('Apelido salvo.');
        this.carregar(true);
      },
      error: (e: unknown) => {
        this.ocupado.set(false);
        this.erroDoApelido.set(mensagemErro(e, 'Não foi possível salvar o apelido. Tente de novo.'));
      },
    });
  }

  // "IA responde esta conversa": grava na hora (Sim tira o contato da lista de números ignorados, Não o põe)
  protected definirIa(responde: boolean): void {
    const d = this.detalhe();
    if (!d || this.ocupado() || responde === this.iaResponde()) return;
    this.ocupado.set(true);
    this.servico.configurarConversa(d.conversa_id, { ia_responde: responde }).subscribe({
      next: (r) => {
        this.ocupado.set(false);
        this.aplicar(r);
        this.carregar(true);
      },
      error: (e: unknown) => {
        this.ocupado.set(false);
        this.avisos.erro(e, 'Não foi possível mudar isto. Tente de novo.');
      },
    });
  }

  protected enviar(d: DetalheAtendimento): void {
    const texto = this.texto().trim();
    if (!texto || this.enviando()) return;
    this.enviando.set(true);
    this.erroDoEnvio.set(null);
    this.servico.enviarMensagem(d.conversa_id, this.chave, texto).subscribe({
      next: (r) => {
        this.enviando.set(false);
        this.texto.set('');
        this.forcarFim = true;
        this.chave = crypto.randomUUID();
        if (r.status === 202) {
          this.erroDoEnvio.set(
            'Não foi possível confirmar o envio. Confira no celular antes de mandar de novo.',
          );
        }
        this.carregar(true);
      },
      error: (e: unknown) => {
        this.enviando.set(false);
        this.erroDoEnvio.set(mensagemErro(e, 'A mensagem não foi enviada. Tente de novo.'));
      },
    });
  }

  protected alternarBloqueio(d: DetalheAtendimento): void {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    const pedido = d.bloqueado
      ? this.servico.desbloquear(d.numero_id, d.jid)
      : this.servico.bloquear(d.numero_id, d.jid, null);
    pedido.subscribe({
      next: () => {
        this.ocupado.set(false);
        this.carregar(true);
      },
      error: (e: unknown) => {
        this.ocupado.set(false);
        this.avisos.erro(e, 'Não foi possível mudar o bloqueio. Tente de novo.');
      },
    });
  }

  protected apagar(d: DetalheAtendimento): void {
    if (!this.confirmacaoConfere() || this.ocupado()) return;
    this.ocupado.set(true);
    this.servico.apagarContato(d.numero_id, d.jid).subscribe({
      next: () => {
        this.ocupado.set(false);
        this.avisos.sucesso('Os dados do contato foram apagados.');
        void this.router.navigateByUrl('/cliente/conversas');
      },
      error: (e: unknown) => {
        this.ocupado.set(false);
        this.avisos.erro(e, 'Não foi possível apagar os dados do contato.');
      },
    });
  }

  protected verAnteriores(d: DetalheAtendimento): void {
    const primeira = this.anteriores()[0] ?? d.mensagens[0];
    if (!primeira || this.carregandoAnteriores()) return;
    const id = this.idNumerico();
    this.carregandoAnteriores.set(true);
    this.servico.mensagensAnteriores(d.conversa_id, primeira.id).subscribe({
      next: (pagina) => {
        if (id !== this.idNumerico()) return;
        // As anteriores entram em cima: guarda a distância até o fim para a posição de leitura não pular
        const el = this.historico()?.nativeElement;
        const ateOFim = el ? el.scrollHeight - el.scrollTop : 0;
        this.anteriores.update((a) => [...pagina.mensagens, ...a]);
        if (pagina.proximo === null) this.inicioAlcancado.set(true);
        this.carregandoAnteriores.set(false);
        afterNextRender(
          {
            write: () => {
              const e = this.historico()?.nativeElement;
              if (e) e.scrollTop = e.scrollHeight - ateOFim;
            },
          },
          { injector: this.injector },
        );
      },
      error: (e: unknown) => {
        this.carregandoAnteriores.set(false);
        this.avisos.erro(e, 'Não foi possível carregar as mensagens anteriores.');
      },
    });
  }

  protected imagemDe(mensagemId: number): ImagemDaBolha | null {
    const mensagem =
      this.detalhe()?.mensagens.find((m) => m.id === mensagemId) ??
      this.anteriores().find((m) => m.id === mensagemId);
    if (!mensagem || mensagem.tipo !== 'imagem') return null;
    return (
      this.imagens().get(mensagemId) ?? {
        disponivel: !!mensagem.imagem,
        estado: 'nenhuma',
        url: null,
      }
    );
  }

  protected verImagem(d: DetalheAtendimento, mensagemId: number): void {
    if (this.imagens().get(mensagemId)?.estado === 'carregando') return;
    this.guardarImagem(mensagemId, { disponivel: true, estado: 'carregando', url: null });
    this.servico.imagem(d.conversa_id, mensagemId).subscribe({
      next: (blob) =>
        this.guardarImagem(mensagemId, {
          disponivel: true,
          estado: 'pronta',
          url: URL.createObjectURL(blob),
        }),
      error: () => this.guardarImagem(mensagemId, { disponivel: true, estado: 'erro', url: null }),
    });
  }

  private guardarImagem(id: number, imagem: ImagemDaBolha): void {
    this.imagens.update((m) => new Map(m).set(id, imagem));
  }

  private liberarImagens(): void {
    for (const img of this.imagens().values()) if (img.url) URL.revokeObjectURL(img.url);
    this.imagens.set(new Map());
  }
}
