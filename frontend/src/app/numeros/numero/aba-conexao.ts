import { DatePipe, NgTemplateOutlet } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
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
import { Router, RouterLink } from '@angular/router';
import { forkJoin } from 'rxjs';
import { ContaService } from '../../conta/conta.service';
import { AuthService } from '../../core/auth.service';
import { TermoVigente } from '../../core/api';
import { PainelDoClienteService } from '../../cliente/painel-do-cliente.service';
import {
  CONSULTA_DA_BASE,
  ROTA_CONFIGURAR_A_IA,
  TEXTO_IA_POR_CONFIGURAR,
  iaPorConfigurar,
} from '../../cliente/depois-de-conectar';
import { QrTelaCheia } from '../../cliente/qr-tela-cheia';
import { TEXTO_MINIMO } from '../../cliente/texto-minimo';
import { Confirmacao } from '../../shared/confirmacao';
import { Avisos } from '../../shared/avisos';
import { mensagemErro } from '../../shared/erro';
import { AjudaImports } from '../../shared/ajuda';
import { GLOSSARIO } from '../../shared/ajuda/textos';
import { Bloco, separarCabecalho } from '../../termos/markdown-de-termos';
import { TextoDoTermo } from '../../termos/texto-do-termo';
import { AcoesNumero, motivoSemExclusao } from '../acoes-numero';
import { proximoComPrefixo } from '../novo-numero.dialog';
import { NumerosService, conexaoDoNumero, dicaDoMotivo, mensagemDaDesistencia, mensagemNumeros, rotuloDaConexao } from '../numeros.service';
import { whatsappLegivel } from '../../shared/formatos-da-equipe';
import { NumeroContexto, RAIZ_DO_NUMERO } from './numero-contexto';

// O termo de conexão do WhatsApp (C1, W4): precisa estar em dia antes de conectar
export const TERMO_DE_RISCO = 'termo-de-risco-da-conexao';
export const AVISO_DO_TERMO_ATUALIZADO = 'Atualizamos este termo. Leia e aceite de novo para continuar.';

// A mesma regra do servidor (RegistroDeAceites.emDia): em dia = aceitou a versão vigente, ou aceitou uma anterior e a vigente não exige novo aceite
export function termoEmDia(termo: TermoVigente, aceites: { documento: string; versao: string }[]): boolean {
  const doTermo = aceites.filter((a) => a.documento === termo.documento);
  return doTermo.some((a) => a.versao === termo.versao) || (!termo.exige_novo_aceite && doTermo.length > 0);
}
const APELIDO_PADRAO = 'Seu WhatsApp';
const INTERVALO_DA_LISTA_MS = 15_000;

// Spec O, O3 (D3): a aba Conexão é UM componente nos dois lados da página do número.
//  - Cliente (Meu WhatsApp, sem NumeroContexto): o estado do número, o QR em tela cheia, reconectar, o termo de conexão e o próximo passo da G1/I4. Desligar, desconectar e apagar
//    o número não têm botão: são da equipe. Exceção (spec P1): o responsável pode "Desistir deste número" que nunca conectou e não tem conversa (o servidor confere).
//  - Equipe (ficha › WhatsApp e IA, com NumeroContexto): o mesmo estado e o mesmo reconectar, mais o glossário e as ações que mexem no número (ativar/desativar, desconectar,
//    excluir), cada uma com confirmação; o servidor recusa essas rotas a quem não é da equipe (403) e audita as da equipe.
@Component({
  selector: 'app-aba-conexao',
  imports: [DatePipe, NgTemplateOutlet, AjudaImports, QrTelaCheia, RouterLink, TextoDoTermo],
  providers: [AcoesNumero],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../../cliente/cliente.css', './aba.css'],
  styles: `
    ${TEXTO_MINIMO}
    [data-sem-numero] { display: flex; flex-direction: column; gap: var(--otz-space-sm, 1rem); }
    .wa-passos { display: flex; flex-direction: column; gap: var(--otz-space-xs); margin: 0; padding: 0; list-style: none; }
    .wa-passos li { display: flex; align-items: center; gap: var(--otz-space-xs); }
    .wa-passos .pi { font-size: 1.25rem; }
    .wa-entendi { display: flex; align-items: flex-start; gap: var(--otz-space-xs); min-height: var(--otz-control-height-lg); cursor: pointer; }
    .wa-mostrar { margin-top: var(--otz-space-sm, 1rem); align-self: flex-start; }
    /* Q3, M1: o texto corre na página, sem caixa com rolagem. No celular "Li e aceito" fica fixo no pé, logo acima da barra de baixo (o lugar dele no cartão guarda a vaga, para o fim do texto não ficar escondido); no computador vem depois do texto */
    .wa-aceite { display: flex; flex-direction: column; gap: var(--otz-space-xs); margin-top: var(--otz-space-md); }
    @media (max-width: 44.999rem) {
      .wa-aceite-vaga { min-height: calc(var(--otz-control-height-lg) * 2 + var(--otz-space-md) * 3); }
      .wa-aceite { position: fixed; right: 0; bottom: calc(var(--otz-control-height-lg) + var(--otz-space-xs)); left: 0; z-index: 1; margin: 0; padding: var(--otz-space-sm) var(--otz-space-md); background-color: var(--otz-color-bg-surface); border-top: var(--otz-border-width-thin) solid var(--otz-color-border-divider); }
    }
  `,
  template: `
    @if (completa()) {
      <section class="otz-card" aria-labelledby="conexao-titulo-glossario">
        <div class="otz-secao__cabecalho">
          <h3 class="otz-secao__titulo" id="conexao-titulo-glossario">Como ler esta tela</h3>
        </div>
        <dl class="aba__glossario" data-glossario>
          @for (g of glossario; track g[0]) {
            <div>
              <dt>{{ g[0] }}</dt>
              <dd>{{ g[1] }}</dd>
            </div>
          }
        </dl>
      </section>
    }

    @if (erro()) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="whatsapp">
        <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span>
      </div>
    }

    @if (termoPendente(); as termo) {
      <section class="otz-card" aria-labelledby="wa-termo" data-termo>
        <h2 class="otz-secao__titulo" id="wa-termo">{{ termo.titulo }}</h2>
        @if (termoAtualizado()) {
          <p class="otz-mensagem" role="note" data-termo-atualizado>
            <i class="pi pi-info-circle" aria-hidden="true"></i><span>{{ avisoDoTermo }}</span>
          </p>
        }
        <p>Leia e aceite antes de conectar o seu WhatsApp.</p>
        <app-texto-do-termo [blocos]="blocosDoTermo()" data-termo-texto />
        <div class="wa-aceite-vaga">
        <div class="wa-aceite" data-aceite>
          @if (podeAceitar()) {
            <label class="wa-entendi" data-entendi-rotulo>
              <input
                type="checkbox"
                data-entendi
                [checked]="entendi()"
                (change)="entendi.set(marcada($event))"
              />
              <span>Li e entendi que o WhatsApp pode bloquear o número</span>
            </label>
            <button
              type="button"
              class="otz-botao cliente-alvo"
              [class.otz-botao--secundario]="principal() !== 'aceitar'"
              data-aceitar
              [disabled]="aceitando() || !entendi()"
              (click)="aceitar(termo)"
            >
              {{ aceitando() ? 'Registrando…' : 'Aceitar e continuar' }}
            </button>
          } @else {
            <p class="otz-kpi__referencia" data-so-responsavel>Peça ao responsável da conta para aceitar este termo.</p>
          }
        </div>
        </div>
      </section>
    }

    @if (proximoPasso()) {
      <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-proximo-passo>
        <i class="pi pi-check-circle" aria-hidden="true"></i>
        <span>WhatsApp conectado! {{ textoPorConfigurar }}</span>
        @if (painel?.temNoMenu('configurar')) {
          <a class="otz-botao cliente-alvo" [class.otz-botao--secundario]="principal() !== 'configurar'" [routerLink]="rotaConfigurar" [queryParams]="consultaDaBase" data-configurar-ia>Configurar a IA</a>
        }
      </div>
    }

    <ng-template #reconectarBotao let-n>
      <button
        type="button"
        class="otz-botao"
        [class.otz-botao--secundario]="principal() !== 'reconectar:' + n.id"
        [class.cliente-alvo]="!completa()"
        id="conexao-reconectar"
        data-reconectar
        data-acao="reconectar"
        [disabled]="trabalhando()"
        (click)="reconectar(n)"
      >
        <i class="pi pi-refresh" aria-hidden="true"></i>Reconectar
      </button>
    </ng-template>

    @if (carregando()) {
      <div class="otz-estado" aria-busy="true"><p class="otz-estado__texto">Carregando…</p></div>
    } @else {
      @for (n of numerosDaTela(); track n.id) {
        <section
          class="otz-card"
          [attr.data-numero]="n.id"
          [attr.aria-label]="completa() ? null : 'Seu número'"
          [attr.aria-labelledby]="completa() ? 'conexao-titulo' : null"
          tabindex="-1"
        >
          <div class="otz-secao__cabecalho">
            @if (completa()) {
              <h3 class="otz-secao__titulo" id="conexao-titulo">Conexão</h3>
            } @else {
              <h2 class="otz-secao__titulo">{{ n.apelido }}</h2>
            }
            <div class="otz-secao__contadores">
              <span
                class="otz-tag"
                [class.otz-tag--concluido]="conexaoDe(n) === 'conectado'"
                [class.otz-tag--andamento]="conexaoDe(n) === 'conectando'"
                [class.otz-tag--erro]="conexaoDe(n) === 'desconectado'"
                [class.otz-tag--neutra]="conexaoDe(n) === 'desconhecido'"
                data-estado
                data-conexao
                >{{ rotuloStatus(n) }}</span
              >
              @if (completa()) {
                @if (n.ativo) {
                  <span class="otz-tag otz-tag--concluido otz-tag--pequena" data-ativo>Ativo</span>
                } @else {
                  <span class="otz-tag otz-tag--pequena" data-inativo><i class="pi pi-pause" aria-hidden="true"></i>Desativado</span>
                }
              }
            </div>
          </div>
          @if (completa()) {
            <div class="aba__secao">
              <p class="aba__nota">
                @if (mostraInstancia()) {
                  {{ n.instancia }} ·
                }
                @if (n.telefone) {
                  {{ legivel(n.telefone) }}
                } @else {
                  Não pareado
                }
                @if (n.status_em) {
                  · desde {{ n.status_em | date: 'dd/MM/yyyy HH:mm' }}
                }
              </p>
              @if (dica(n); as d) {
                <p class="aba__nota" data-dica-motivo data-dica>{{ d }}</p>
              }
              @if (n.aviso; as aviso) {
                <div class="otz-mensagem otz-mensagem--alerta" role="status" data-aviso-duplicado>
                  <i class="pi pi-exclamation-triangle" aria-hidden="true"></i><span>{{ aviso }}</span>
                </div>
              }

              @if (ctx?.podeEditarNumeros()) {
                @if (acoes()?.ocupado() === n.id) {
                  <p class="aba__nota" aria-busy="true">Aguarde: ação em andamento…</p>
                } @else {
                  <div class="aba__linha">
                    @if (conexaoDe(n) !== 'conectado') {
                      <ng-container *ngTemplateOutlet="reconectarBotao; context: { $implicit: n }" />
                    }
                    @if (conexaoDe(n) === 'conectado' || conexaoDe(n) === 'conectando') {
                      <button class="otz-botao otz-botao--secundario" type="button" data-acao="desconectar" (click)="acoes()?.desconectar(n)">
                        <i class="pi pi-sign-out" aria-hidden="true"></i>Desconectar
                      </button>
                    }
                    <button class="otz-botao otz-botao--secundario" type="button" data-acao="ativo" (click)="acoes()?.alternarAtivo(n)">
                      <i class="pi" [class]="n.ativo ? 'pi-pause' : 'pi-play'" aria-hidden="true"></i
                      >{{ n.ativo ? 'Desativar' : 'Ativar' }}
                    </button>
                    @if (motivoExcluir(n); as m) {
                      <button class="otz-botao otz-botao--secundario" type="button" disabled [title]="m" data-acao="excluir">
                        <i class="pi pi-trash" aria-hidden="true"></i>Excluir
                      </button>
                    } @else {
                      <button class="otz-botao otz-botao--perigo" type="button" data-acao="excluir" (click)="excluir(n)">
                        <i class="pi pi-trash" aria-hidden="true"></i>Excluir
                      </button>
                    }
                  </div>
                  @if (motivoExcluir(n); as m) {
                    <p class="aba__nota" data-motivo>{{ m }}</p>
                  }
                }
              } @else {
                <app-ajuda chave="acesso.soLeitura" [comRotulo]="true" />
              }

              <ul class="aba__lista aba__nota" data-explicacao>
                <li><strong>Reconectar</strong>: pede um QR novo; só aparece quando o número não está conectado.</li>
                <li>
                  <strong>Desconectar</strong>: tira o número dos aparelhos conectados do WhatsApp; o sistema deixa de
                  receber as mensagens até ler o QR de novo.
                </li>
                <li>
                  <strong>Desativar</strong>: o sistema ignora tudo o que chegar por este número, mesmo conectado. A
                  conexão não muda.
                </li>
                <li><strong>Excluir</strong>: remove o número desta instalação; só sem conversas e fora o principal.</li>
              </ul>
            </div>
          } @else {
            @if (n.telefone) {
              <p class="otz-num" data-telefone>{{ legivel(n.telefone) }}</p>
            }
            @if (painel?.iaDoNumero(n.id); as ia) {
              <!-- U4: a mesma frase de WhatsApp e IA, uma vez por número -->
              <p class="otz-kpi__referencia" data-ia-frase>A IA responde neste número? {{ ia.frase }}</p>
            }
            @if (abasDoNumero(n.id); as destino) {
              <!-- U20a: o atalho da equipe ("ver como") é um link no cartão de cada número, não um botão -->
              <a [routerLink]="destino" data-abrir-abas [attr.data-numero-abas]="n.id">Abrir todas as abas deste número</a>
            }
            @if (n.status_em) {
              <p class="otz-kpi__referencia" data-desde>
                {{ conexaoDe(n) === 'conectado' ? 'Conectado' : 'Neste estado' }} desde {{ n.status_em | date: 'dd/MM/yyyy HH:mm' }}
              </p>
            }
            @if (dica(n); as d) {
              <p class="otz-kpi__referencia" data-dica>{{ d }}</p>
            }
            @if (conexaoDe(n) !== 'conectado' && !termoPendente()) {
              <ng-container *ngTemplateOutlet="reconectarBotao; context: { $implicit: n }" />
            }
            @if (podeDesistir(n)) {
              <button
                type="button"
                class="otz-botao otz-botao--secundario cliente-alvo"
                data-desistir
                [disabled]="trabalhando()"
                (click)="desistir(n)"
              >
                <i class="pi pi-times" aria-hidden="true"></i>Desistir deste número
              </button>
            }
          }
        </section>
      } @empty {
        @if (completa()) {
          <section class="otz-card" aria-label="Conexão">
            <div class="otz-estado">
              <p class="otz-estado__titulo">Sem dados da conexão</p>
              <p class="otz-estado__texto">A lista de números ainda não carregou, ou você não tem acesso a ela.</p>
            </div>
          </section>
        } @else {
          <section class="otz-card" aria-labelledby="wa-novo" data-sem-numero tabindex="-1">
            <h2 class="otz-secao__titulo" id="wa-novo">Conectar o seu WhatsApp</h2>
            @if (painel?.antesDeConectar()) {
              <!-- Spec X, lote 2 (DXL2.5): só no painel do cliente (na equipe a lista da ativação não existe) -->
              <p class="otz-kpi__referencia" data-na-conversa-de-ativacao>A gente faz isso junto com você na conversa de ativação</p>
            }
            @if (termoPendente()) {
              <p class="otz-kpi__referencia" data-depois-do-termo>
                Depois de aceitar o termo, você conecta o WhatsApp aqui, em 2 minutos.
              </p>
            } @else {
              <ol class="wa-passos" data-passos-de-conexao>
                <li>
                  <i class="pi pi-mobile" aria-hidden="true"></i>
                  <span><strong>1.</strong> Pegue o celular com o WhatsApp que vai ser conectado</span>
                </li>
                <li>
                  <i class="pi pi-cog" aria-hidden="true"></i>
                  <!-- N23 pendente: o rótulo exato do aplicativo e onde fica no Android e no iPhone vêm do dono (docs/pendencias.md, "Spec Q4") -->
                  <span><strong>2.</strong> No WhatsApp, abra Aparelhos conectados › Conectar um aparelho</span>
                </li>
                <li>
                  <i class="pi pi-qrcode" aria-hidden="true"></i>
                  <span><strong>3.</strong> Aponte a câmera para o código que vai aparecer aqui</span>
                </li>
              </ol>
              <p class="otz-kpi__referencia" data-tranquilizador>
                Você continua usando o WhatsApp no celular normalmente. Dá para desconectar quando quiser.
              </p>
              <button
                type="button"
                class="otz-botao cliente-alvo wa-mostrar"
                [class.otz-botao--secundario]="principal() !== 'conectar'"
                data-conectar
                [disabled]="trabalhando()"
                (click)="conectar()"
              >
                {{ trabalhando() ? 'Preparando…' : 'Mostrar o código' }}
              </button>
            }
          </section>
        }
      }
    }

    @if (!carregando() && !completa() && numerosDaTela().length > 0 && !termoPendente()) {
      @if (podeConectarOutro()) {
        <section class="otz-card" aria-labelledby="wa-outro" data-conectar-outro>
          <h2 class="otz-secao__titulo" id="wa-outro">Conectar outro número</h2>
          <p class="otz-kpi__referencia">Cada número novo é conectado com o QR, como o primeiro.</p>
          <label class="otz-campo">
            <span class="otz-campo__rotulo">Apelido do número</span>
            <input
              class="otz-entrada cliente-alvo"
              type="text"
              maxlength="60"
              placeholder="Recepção, Dra. Ana"
              data-apelido-novo
              [value]="apelidoNovo()"
              (input)="apelidoNovo.set(marcadaTexto($event))"
            />
          </label>
          <button
            type="button"
            class="otz-botao cliente-alvo wa-mostrar"
            [class.otz-botao--secundario]="principal() !== 'outro'"
            data-conectar-outro-botao
            [disabled]="trabalhando()"
            (click)="conectar(apelidoNovo().trim() || proximoApelido())"
          >
            {{ trabalhando() ? 'Preparando…' : 'Conectar outro número' }}
          </button>
        </section>
      } @else if (limiteAtingido()) {
        <p class="otz-kpi__referencia" data-limite-atingido>
          Fale com a gente para liberar mais números
          @if (painel?.painel()?.suporte; as suporte) {
            · <a [href]="suporte.link" target="_blank" rel="noopener" data-falar-com-a-gente>Falar agora</a>
          }
        </p>
      }
    }

    @if (qr(); as q) {
      <app-qr-tela-cheia [numeroId]="q.id" [qrInicial]="q.codigo" (fechar)="fecharQr($event)" />
    }
  `,
})
export class AbaConexao {
  protected readonly numeros = inject(NumerosService);
  // Só a página do número (equipe) fornece o contexto; sem ele, é o Meu WhatsApp do cliente
  protected readonly ctx = inject(NumeroContexto, { optional: true });
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly confirmacao = inject(Confirmacao);
  private readonly avisos = inject(Avisos);
  private readonly raiz = inject(RAIZ_DO_NUMERO);
  protected readonly completa = computed(() => this.ctx !== null);
  // U15: o nome da conexão (atend-cN-M) só aparece na operação dos números da equipe; no "ver como" do cliente fica só no Técnico
  protected readonly mostraInstancia = computed(() => this.raiz === '/numeros');

  // O lado do cliente: o termo, o painel (próximo passo) e a conta (prefixo da conexão) só existem para ele; a equipe não faz nenhum desses pedidos
  private readonly conta = this.ctx === null ? inject(ContaService) : null;
  protected readonly painel = this.ctx === null ? inject(PainelDoClienteService) : null;

  protected readonly glossario = GLOSSARIO;
  protected readonly avisoDoTermo = AVISO_DO_TERMO_ATUALIZADO;
  // G1: com o número conectado e a IA ainda sem instruções, o próximo passo fica aqui (também depois de fechar o QR)
  protected readonly textoPorConfigurar = TEXTO_IA_POR_CONFIGURAR;
  protected readonly rotaConfigurar = ROTA_CONFIGURAR_A_IA;
  protected readonly consultaDaBase = CONSULTA_DA_BASE;

  // O número da página (equipe) ou os do cliente
  protected readonly numerosDaTela = computed(() => {
    if (this.ctx) {
      const n = this.ctx.numero();
      return n ? [n] : [];
    }
    return this.numeros.lista();
  });
  protected readonly proximoPasso = computed(
    () =>
      this.painel !== null &&
      this.numeros.lista().some((n) => n.status === 'conectado') &&
      iaPorConfigurar(this.painel.painel()),
  );
  protected readonly carregando = computed(
    () => !this.completa() && this.numeros.carregando() && this.numeros.lista().length === 0,
  );
  // Spec O, O7 (CAO7.1): o limite de números do cliente vem do painel; com a lista no limite o botão some e a frase manda falar com a gente
  protected readonly limite = computed(() => this.painel?.painel()?.numeros_limite ?? null);
  protected readonly limiteAtingido = computed(() => {
    const limite = this.limite();
    return limite !== null && this.numeros.lista().filter((n) => n.ativo).length >= limite;
  });
  protected readonly podeConectarOutro = computed(() => {
    const limite = this.limite();
    return limite !== null && this.numeros.lista().filter((n) => n.ativo).length < limite && this.painel?.painel()?.ver_como?.modo !== 'ver';
  });
  // U20a: a página completa de cada número, só para a equipe no "ver como" (o servidor também barra o usuário do cliente nas rotas dela); a equipe operando um número já está nela
  private readonly auth = this.ctx === null ? inject(AuthService) : null;
  protected abasDoNumero(id: number): (string | number)[] | null {
    return this.auth?.emModoAcesso() ? ['/cliente/whatsapp/numero', id] : null;
  }

  // U20a: um só botão principal (laranja) por tela, o passo que a pessoa precisa dar agora; os demais ficam com contorno
  protected readonly principal = computed<string | null>(() => {
    if (this.termoPendente()) return this.podeAceitar() ? 'aceitar' : null;
    // No cliente só os números ativos pedem ação (o desativado não tem reconexão a destacar); na equipe, o número aberto é o que vale
    if (this.numerosDaTela().length === 0) return this.completa() ? null : 'conectar';
    const lista = this.completa() ? this.numerosDaTela() : this.numerosDaTela().filter((n) => n.ativo);
    const fora = lista.find((n) => this.conexaoDe(n) !== 'conectado');
    if (fora) return `reconectar:${fora.id}`;
    if (this.proximoPasso() && this.painel?.temNoMenu('configurar')) return 'configurar';
    return !this.completa() && this.podeConectarOutro() ? 'outro' : null;
  });
  protected readonly apelidoNovo = signal('');
  protected readonly erro = signal<string | null>(null);
  protected readonly trabalhando = signal(false);
  protected readonly aceitando = signal(false);
  // Q4, N6: o aceite consciente. A caixa só existe no aceite feito aqui; quem aceitou na ativação nunca vê este cartão
  protected readonly entendi = signal(false);
  protected readonly apelido = signal(APELIDO_PADRAO);
  protected readonly qr = signal<{ id: number; codigo: string | null } | null>(null);

  private readonly prefixo = signal<string | null>(null);
  readonly termoPendente = signal<TermoVigente | null>(null);
  // Aceitou uma versão anterior e a vigente exige novo aceite: só então o aviso de que o termo mudou
  protected readonly termoAtualizado = signal(false);
  protected readonly blocosDoTermo = signal<Bloco[]>([]);
  // Só o responsável aceita (o servidor confere de novo: 403 "responsavel")
  protected readonly podeAceitar = computed(() => this.painel?.painel()?.responsavel === true);

  protected readonly motivoExcluir = motivoSemExclusao;
  protected dica = dicaDoMotivo;

  // As ações da equipe (confirmação, QR em janela, auditoria no servidor): só criadas para ela
  protected readonly acoes = computed(() => (this.completa() ? this.injector.get(AcoesNumero) : null));

  constructor() {
    if (this.conta === null) return;
    this.numeros.carregar();
    // O estado do número se atualiza sozinho, como no resto do painel
    const relogio = setInterval(() => this.numeros.carregar(true), INTERVALO_DA_LISTA_MS);
    this.destroyRef.onDestroy(() => clearInterval(relogio));
    this.conta
      .conta()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({ next: (c) => this.prefixo.set(c.prefixo_conexao || null), error: () => undefined });
    this.conferirOTermo(this.conta);
  }

  // O estado que a pessoa vê é o `conexao` do servidor (U5 lote 2); o `status` gravado não aparece em tela
  protected conexaoDe(n: Parameters<typeof conexaoDoNumero>[0]) {
    return conexaoDoNumero(n);
  }

  protected rotuloStatus(n: Parameters<typeof conexaoDoNumero>[0]): string {
    return rotuloDaConexao(n);
  }

  // Um formatador só para o número: "(85) 98466-2609"
  protected readonly legivel = whatsappLegivel;

  protected marcada(evento: Event): boolean {
    return (evento.target as HTMLInputElement).checked;
  }

  private conferirOTermo(conta: ContaService): void {
    forkJoin([conta.termos(), conta.aceites()])
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: ([termos, aceites]) => {
          const termo = termos.find((t) => t.documento === TERMO_DE_RISCO);
          // Sem o termo publicado não há o que mostrar: o servidor decide ao conectar
          if (!termo || termoEmDia(termo, aceites)) {
            this.termoPendente.set(null);
            return;
          }
          this.termoAtualizado.set(aceites.some((a) => a.documento === termo.documento));
          this.termoPendente.set(termo);
          conta
            .texto(termo.documento, termo.versao)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({ next: (t) => this.blocosDoTermo.set(separarCabecalho(t).blocos), error: () => this.blocosDoTermo.set([]) });
        },
        error: () => this.termoPendente.set(null),
      });
  }

  protected aceitar(termo: TermoVigente): void {
    if (this.aceitando() || !this.entendi() || this.conta === null) return;
    this.aceitando.set(true);
    this.erro.set(null);
    this.conta.aceitar([{ documento: termo.documento, versao: termo.versao }]).subscribe({
      next: () => {
        this.aceitando.set(false);
        this.termoPendente.set(null);
        this.termoAtualizado.set(false);
        this.entendi.set(false);
        // O cartão de conectar aparece no lugar do termo e recebe o foco (W4)
        afterNextRender(() => document.querySelector<HTMLElement>('[data-sem-numero], [data-numero]')?.focus(), { injector: this.injector });
        // O primeiro passo "aceitar o termo" muda no servidor
        this.painel?.carregar(true).subscribe();
      },
      error: (e: unknown) => {
        this.aceitando.set(false);
        this.erro.set(mensagemErro(e, 'Não foi possível registrar o aceite. Tente de novo.'));
      },
    });
  }

  // Spec P1: o responsável desfaz o número que começou a conectar e nunca terminou (nunca conectou, sem telefone nem conversa, não é o principal). É conforto da tela: o servidor decide de novo
  protected podeDesistir(n: { principal: boolean; conversas: number; status: string; telefone: string | null }): boolean {
    const p = this.painel?.painel();
    return (
      !this.completa() &&
      p?.responsavel === true &&
      p.ver_como?.modo !== 'ver' &&
      !n.principal &&
      n.conversas === 0 &&
      n.status !== 'conectado' &&
      !n.telefone
    );
  }

  protected desistir(n: { id: number; apelido: string }): void {
    if (this.trabalhando()) return;
    this.confirmacao
      .perguntar({
        titulo: 'Desistir deste número',
        mensagem: `${n.apelido} ainda não foi conectado. Ele sai da sua lista e a vaga volta para conectar outro número.

Não dá para desfazer.`,
        confirmar: 'Desistir',
        perigo: true,
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((sim) => {
        if (!sim) return;
        this.trabalhando.set(true);
        this.erro.set(null);
        this.numeros.desistir(n.id).subscribe({
          next: () => {
            this.trabalhando.set(false);
            this.avisos.sucesso(`${n.apelido} saiu da sua lista.`);
            this.numeros.carregar(true);
          },
          error: (e: unknown) => {
            this.trabalhando.set(false);
            this.erro.set(mensagemDaDesistencia(e));
            this.numeros.carregar(true);
          },
        });
      });
  }

  protected marcadaTexto(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  protected proximoApelido(): string {
    return `Número ${this.numeros.lista().length + 1}`;
  }

  protected conectar(apelido: string = this.apelido()): void {
    const prefixo = this.prefixo();
    if (this.trabalhando() || !prefixo) {
      if (!prefixo) this.erro.set('Não foi possível preparar a conexão. Recarregue a página e tente de novo.');
      return;
    }
    this.trabalhando.set(true);
    this.erro.set(null);
    const instancia = `${prefixo}${proximoComPrefixo(prefixo, this.numeros.lista().map((n) => n.instancia))}`;
    this.numeros.conectarNovo({ instancia, apelido: apelido.trim() }).subscribe({
      next: (criado) => {
        this.trabalhando.set(false);
        this.numeros.carregar(true);
        this.apelidoNovo.set('');
        this.qr.set({ id: criado.numero.id, codigo: criado.qr?.base64 ?? null });
      },
      error: (e: unknown) => {
        this.trabalhando.set(false);
        this.erro.set(this.erroDaConexao(e));
      },
    });
  }

  // Reconectar: a equipe usa a janela do QR (com o aviso de "começa desligado"); o cliente, o QR em tela cheia
  protected reconectar(n: Parameters<AcoesNumero['reconectar']>[0]): void {
    if (this.completa()) {
      const desligado = this.ctx?.config()?.modo === 'desligado';
      this.acoes()?.reconectar(n, desligado, () => this.host.nativeElement.querySelector<HTMLElement>('#conexao-reconectar'));
      return;
    }
    if (this.trabalhando()) return;
    this.trabalhando.set(true);
    this.erro.set(null);
    this.numeros.reconectar(n.id).subscribe({
      next: (r) => {
        this.trabalhando.set(false);
        this.qr.set({ id: n.id, codigo: r.qr?.base64 ?? null });
      },
      error: (e: unknown) => {
        this.trabalhando.set(false);
        this.erro.set(mensagemNumeros(e, 'Não foi possível reconectar agora. Tente de novo.'));
      },
    });
  }

  protected fecharQr(resultado: 'conectado' | 'cancelado'): void {
    this.qr.set(null);
    this.numeros.carregar(true);
    if (resultado === 'conectado') this.painel?.carregar(true).subscribe();
  }

  protected excluir(n: Parameters<AcoesNumero['excluir']>[0]): void {
    // O número deixa de existir: a página dele não tem mais o que mostrar
    this.acoes()?.excluir(n, () => void this.router.navigate([this.raiz === '/numeros' ? '/numeros' : '/cliente/whatsapp']));
  }

  private erroDaConexao(e: unknown): string {
    const detalhe = e instanceof HttpErrorResponse ? (e.error as { detail?: unknown } | null)?.detail : null;
    if (e instanceof HttpErrorResponse && e.status === 403 && detalhe === 'limite_de_numeros') {
      return 'Fale com a gente para liberar mais números.';
    }
    if (e instanceof HttpErrorResponse && e.status === 409) {
      if (detalhe === 'aceite_pendente') return 'Antes de conectar, o responsável precisa aceitar o termo de conexão do WhatsApp.';
      if (detalhe === 'limite_de_numeros') return 'O seu plano já está com o número de WhatsApp em uso. Fale com a gente.';
      return 'Já existe uma conexão sendo criada. Aguarde um instante e tente de novo.';
    }
    return mensagemNumeros(e, 'Não foi possível conectar agora. Tente de novo.');
  }
}
