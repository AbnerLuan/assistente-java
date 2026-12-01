import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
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
import { nomeDoChat } from '../shared/telefone';
import { PainelDoClienteService } from './painel-do-cliente.service';
import {
  ROTULO_IA_DESLIGADA,
  ROTULO_IA_FORA_DO_HORARIO,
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
    autor: null,
    texto: m.texto,
  };
}

// Spec G (G3): o apelido da conversa (até 60 caracteres, o mesmo limite da lista de números ignorados) e a "Situação agora" na língua de quem lê.
export const LIMITE_DO_APELIDO = 60;
const SITUACAO_AGORA: Record<EstadoAtendimento, string> = {
  ia: 'IA',
  humano: 'Pessoa da equipe',
  silenciada: 'Pausada',
};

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
  imports: [RouterLink, DatePipe, BolhaMensagem, MemoriaDoContatoSecao],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    '(document:click)': 'fecharMaisOpcoesFora($event)',
    '(keydown.escape)': 'maisOpcoes.set(false)',
  },
  styleUrls: ['./cliente.css', './conversa.page.css'],
  template: `
    <a
      class="otz-botao otz-botao--secundario cliente-alvo"
      routerLink="/cliente/conversas"
      data-voltar
      ><i class="pi pi-arrow-left" aria-hidden="true"></i>Voltar</a
    >
    @if (erro(); as e) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="conversa">
        <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
      </div>
    }
    @if (detalhe(); as d) {
      <header class="cliente-cabecalho">
        <h1 class="otz-cabecalho-pagina__titulo" data-contato>{{ nome() }}</h1>
        <span class="otz-tag" [class]="tag()" data-situacao>{{ rotulo() }}</span>
        @if (d.ia_desligada) {
          <span class="otz-tag otz-tag--neutra" data-ia-desligada>{{ rotuloIaDesligada }}</span>
        }
      </header>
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

      @if (podeMudarEstado() || temMaisOpcoes()) {
        <div class="cliente-acoes" data-acoes>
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
          @if (temMaisOpcoes()) {
            <div class="cliente-mais-opcoes" data-mais-opcoes-caixa>
              <button
                type="button"
                class="otz-botao otz-botao--secundario cliente-alvo"
                aria-haspopup="menu"
                aria-controls="conversa-mais-opcoes"
                [attr.aria-expanded]="maisOpcoes()"
                data-mais-opcoes
                (click)="maisOpcoes.set(!maisOpcoes())"
              >
                <i class="pi pi-ellipsis-h" aria-hidden="true"></i>Mais opções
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

      @if (podeApagar()) {
        @if (confirmandoApagar()) {
          <form
            class="otz-card cliente-caixa"
            (submit)="$event.preventDefault(); apagar(d)"
            data-confirmar-apagar
          >
            <p>
              Isto apaga de vez as mensagens e o histórico deste contato. Para confirmar, digite os
              {{ digitos }} últimos números do telefone dele.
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
      }

      @if (d.mensagens_anteriores && !anteriores().length) {
        <button
          type="button"
          class="otz-botao otz-botao--secundario cliente-alvo"
          data-anteriores
          (click)="verAnteriores(d)"
        >
          Ver mensagens anteriores
        </button>
      }
      <ul class="cliente-mensagens" aria-label="Mensagens da conversa" data-mensagens>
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
              [imagem]="imagemDe(item.mensagem.id)"
              [peloPainel]="false"
              (verImagem)="verImagem(d, item.mensagem.id)"
            />
          </li>
        }
      </ul>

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
              @for (ev of eventos(); track ev.id) {
                <li class="cliente-evento">
                  <time class="otz-kpi__referencia" [attr.datetime]="ev.criado_em">{{
                    ev.criado_em | date: 'dd/MM HH:mm'
                  }}</time>
                  {{ ev.texto }}
                </li>
              }
            </ul>
          }
        </section>
      }

      @if (podeEnviar()) {
        <form class="cliente-caixa" (submit)="$event.preventDefault(); enviar(d)" data-envio>
          <label class="otz-campo__rotulo" for="cliente-resposta">Responder por aqui</label>
          <textarea
            id="cliente-resposta"
            class="otz-campo__controle"
            rows="3"
            [maxLength]="limite"
            [value]="texto()"
            (input)="texto.set(valorDe($event))"
            [attr.disabled]="enviando() ? '' : null"
          ></textarea>
          @if (d.estado === 'ia') {
            <p class="otz-kpi__referencia">Ao responder, a IA para de responder esta conversa.</p>
          }
          @if (erroDoEnvio(); as e) {
            <p class="otz-campo__erro" role="alert" data-erro="envio">
              <i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>{{ e }}</span>
            </p>
          }
          <button
            type="submit"
            class="otz-botao cliente-alvo"
            [class.otz-botao--secundario]="d.estado !== 'humano'"
            [disabled]="enviando() || !texto().trim()"
            data-enviar
          >
            {{ enviando() ? 'Enviando…' : 'Enviar' }}
          </button>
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
    return d ? nomeDoChat(d.jid, d.nome) : '';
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
    return r === ROTULO_IA_FORA_DO_HORARIO ? 'Responde fora do horário' : SITUACAO_AGORA[d2.estado];
  });
  protected readonly apelidoMudou = computed(
    () => this.apelido().trim() !== (this.detalhe()?.nome ?? '').trim(),
  );
  protected readonly itens = computed(() => {
    const d = this.detalhe();
    return d ? montarLinhaDoTempo([...this.anteriores(), ...d.mensagens].map(comoMensagem)) : [];
  });
  protected readonly eventos = computed(() =>
    (this.detalhe()?.eventos ?? []).flatMap((ev) => {
      const texto = eventoDoCliente(ev);
      return texto ? [{ id: ev.id, criado_em: ev.criado_em, texto }] : [];
    }),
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
        this.detalhe.set(d);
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
    const primeira = d.mensagens[0];
    if (!primeira) return;
    this.servico.mensagensAnteriores(d.conversa_id, primeira.id).subscribe({
      next: (pagina) => this.anteriores.set(pagina.mensagens),
      error: (e: unknown) =>
        this.avisos.erro(e, 'Não foi possível carregar as mensagens anteriores.'),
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
