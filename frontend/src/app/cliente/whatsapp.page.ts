import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, Injector, afterNextRender, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { forkJoin } from 'rxjs';
import { ContaService } from '../conta/conta.service';
import { TermoVigente } from '../core/api';
import { NumerosService, ROTULO_STATUS, dicaDoMotivo, mensagemNumeros } from '../numeros/numeros.service';
import { proximoComPrefixo } from '../numeros/novo-numero.dialog';
import { TEXTO_MINIMO } from './texto-minimo';
import { mensagemErro } from '../shared/erro';
import { PainelDoClienteService } from './painel-do-cliente.service';
import { CONSULTA_DA_BASE, ROTA_CONFIGURAR_A_IA, TEXTO_IA_POR_CONFIGURAR, iaPorConfigurar } from './depois-de-conectar';
import { QrTelaCheia } from './qr-tela-cheia';
import { Bloco, separarCabecalho } from '../termos/markdown-de-termos';
import { TextoDoTermo } from '../termos/texto-do-termo';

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

// Meu WhatsApp (spec P, P2, D8): o número do negócio, conectado ou não, e o caminho para conectar ou reconectar com o QR em tela cheia. O termo de conexão vem antes de conectar.
// Apagar, desligar e desconectar o número são da equipe: não há botão para isso. O identificador da conexão é preenchido sozinho e nunca aparece.
@Component({
  selector: 'app-whatsapp-do-cliente',
  imports: [DatePipe, QrTelaCheia, RouterLink, TextoDoTermo],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '[class.wa-com-aceite]': 'termoPendente() !== null' },
  styleUrl: './cliente.css',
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
    <h1 class="otz-cabecalho-pagina__titulo">Meu WhatsApp</h1>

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
        @if (painel.temNoMenu('configurar')) {
          <a class="otz-botao cliente-alvo" [routerLink]="rotaConfigurar" [queryParams]="consultaDaBase" data-configurar-ia>Configurar a IA</a>
        }
      </div>
    }

    @if (carregando()) {
      <div class="otz-estado" aria-busy="true"><p class="otz-estado__texto">Carregando…</p></div>
    } @else {
      @for (n of numeros.lista(); track n.id) {
        <section class="otz-card" [attr.data-numero]="n.id" aria-label="Seu número" tabindex="-1">
          <div class="otz-secao__cabecalho">
            <h2 class="otz-secao__titulo">{{ n.apelido }}</h2>
            <span
              class="otz-tag"
              [class.otz-tag--concluido]="n.status === 'conectado'"
              [class.otz-tag--erro]="n.status === 'desconectado'"
              [class.otz-tag--neutra]="n.status !== 'conectado' && n.status !== 'desconectado'"
              data-estado
              >{{ rotulos[n.status] }}</span
            >
          </div>
          @if (n.telefone) {
            <p class="otz-num" data-telefone>{{ n.telefone }}</p>
          }
          @if (n.status_em) {
            <p class="otz-kpi__referencia" data-desde>
              {{ n.status === 'conectado' ? 'Conectado' : 'Neste estado' }} desde {{ n.status_em | date: 'dd/MM/yyyy HH:mm' }}
            </p>
          }
          @if (dica(n); as d) {
            <p class="otz-kpi__referencia" data-dica>{{ d }}</p>
          }
          @if (n.status !== 'conectado' && !termoPendente()) {
            <button
              type="button"
              class="otz-botao cliente-alvo"
              data-reconectar
              [disabled]="trabalhando()"
              (click)="reconectar(n.id)"
            >
              <i class="pi pi-refresh" aria-hidden="true"></i>Reconectar
            </button>
          }
        </section>
      } @empty {
        <section class="otz-card" aria-labelledby="wa-novo" data-sem-numero tabindex="-1">
          <h2 class="otz-secao__titulo" id="wa-novo">Conectar o seu WhatsApp</h2>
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

    @if (qr(); as q) {
      <app-qr-tela-cheia [numeroId]="q.id" [qrInicial]="q.codigo" (fechar)="fecharQr($event)" />
    }
  `,
})
export class WhatsappPage {
  protected readonly numeros = inject(NumerosService);
  private readonly conta = inject(ContaService);
  protected readonly painel = inject(PainelDoClienteService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  protected readonly avisoDoTermo = AVISO_DO_TERMO_ATUALIZADO;

  protected readonly rotulos = ROTULO_STATUS;
  // G1: com o número conectado e a IA ainda sem instruções, o próximo passo fica aqui (também depois de fechar o QR)
  protected readonly textoPorConfigurar = TEXTO_IA_POR_CONFIGURAR;
  protected readonly rotaConfigurar = ROTA_CONFIGURAR_A_IA;
  protected readonly consultaDaBase = CONSULTA_DA_BASE;
  protected readonly proximoPasso = computed(
    () => this.numeros.lista().some((n) => n.status === 'conectado') && iaPorConfigurar(this.painel.painel()),
  );
  protected readonly carregando = computed(() => this.numeros.carregando() && this.numeros.lista().length === 0);
  protected readonly erro = signal<string | null>(null);
  protected readonly trabalhando = signal(false);
  protected readonly aceitando = signal(false);
  // Q4, N6: o aceite consciente. A caixa só existe no aceite feito aqui; quem aceitou na ativação nunca vê este cartão
  protected readonly entendi = signal(false);
  protected readonly apelido = signal(APELIDO_PADRAO);
  protected readonly qr = signal<{ id: number; codigo: string | null } | null>(null);

  private readonly prefixo = signal<string | null>(null);
  protected readonly termoPendente = signal<TermoVigente | null>(null);
  // Aceitou uma versão anterior e a vigente exige novo aceite: só então o aviso de que o termo mudou
  protected readonly termoAtualizado = signal(false);
  protected readonly blocosDoTermo = signal<Bloco[]>([]);
  // Só o responsável aceita (o servidor confere de novo: 403 "responsavel")
  protected readonly podeAceitar = computed(() => this.painel.painel()?.responsavel === true);

  constructor() {
    this.numeros.carregar();
    // O estado do número se atualiza sozinho, como no resto do painel
    const relogio = setInterval(() => this.numeros.carregar(true), INTERVALO_DA_LISTA_MS);
    this.destroyRef.onDestroy(() => clearInterval(relogio));
    this.conta
      .conta()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({ next: (c) => this.prefixo.set(c.prefixo_conexao || null), error: () => undefined });
    this.conferirOTermo();
  }

  protected dica(n: Parameters<typeof dicaDoMotivo>[0]): string | null {
    return dicaDoMotivo(n);
  }

  protected marcada(evento: Event): boolean {
    return (evento.target as HTMLInputElement).checked;
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  private conferirOTermo(): void {
    forkJoin([this.conta.termos(), this.conta.aceites()])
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
          this.conta
            .texto(termo.documento, termo.versao)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({ next: (t) => this.blocosDoTermo.set(separarCabecalho(t).blocos), error: () => this.blocosDoTermo.set([]) });
        },
        error: () => this.termoPendente.set(null),
      });
  }

  protected aceitar(termo: TermoVigente): void {
    if (this.aceitando() || !this.entendi()) return;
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
        this.painel.carregar(true).subscribe();
      },
      error: (e: unknown) => {
        this.aceitando.set(false);
        this.erro.set(mensagemErro(e, 'Não foi possível registrar o aceite. Tente de novo.'));
      },
    });
  }

  protected conectar(): void {
    const prefixo = this.prefixo();
    if (this.trabalhando() || !prefixo) {
      if (!prefixo) this.erro.set('Não foi possível preparar a conexão. Recarregue a página e tente de novo.');
      return;
    }
    this.trabalhando.set(true);
    this.erro.set(null);
    const instancia = `${prefixo}${proximoComPrefixo(prefixo, this.numeros.lista().map((n) => n.instancia))}`;
    this.numeros.conectarNovo({ instancia, apelido: this.apelido().trim() }).subscribe({
      next: (criado) => {
        this.trabalhando.set(false);
        this.numeros.carregar(true);
        this.qr.set({ id: criado.numero.id, codigo: criado.qr?.base64 ?? null });
      },
      error: (e: unknown) => {
        this.trabalhando.set(false);
        this.erro.set(this.erroDaConexao(e));
      },
    });
  }

  protected reconectar(id: number): void {
    if (this.trabalhando()) return;
    this.trabalhando.set(true);
    this.erro.set(null);
    this.numeros.reconectar(id).subscribe({
      next: (r) => {
        this.trabalhando.set(false);
        this.qr.set({ id, codigo: r.qr?.base64 ?? null });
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
    if (resultado === 'conectado') this.painel.carregar(true).subscribe();
  }

  private erroDaConexao(e: unknown): string {
    const detalhe = e instanceof HttpErrorResponse ? (e.error as { detail?: unknown } | null)?.detail : null;
    if (e instanceof HttpErrorResponse && e.status === 409) {
      if (detalhe === 'aceite_pendente') return 'Antes de conectar, o responsável precisa aceitar o termo de conexão do WhatsApp.';
      if (detalhe === 'limite_de_numeros') return 'O seu plano já está com o número de WhatsApp em uso. Fale com a gente.';
      return 'Já existe uma conexão sendo criada. Aguarde um instante e tente de novo.';
    }
    return mensagemNumeros(e, 'Não foi possível conectar agora. Tente de novo.');
  }
}
