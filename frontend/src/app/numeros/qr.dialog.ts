import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { EMPTY, Subscription, catchError, exhaustMap, interval } from 'rxjs';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Numero, QrCode, RespostaQr } from '../core/api';
import { Avisos } from '../shared/avisos';
import { EuService } from '../core/eu.service';
import { StatusService, perfilDoStatus } from '../core/status.service';
import { whatsappLegivel } from '../shared/formatos-da-equipe';
import { NumerosService, mensagemNumeros } from './numeros.service';
import { CONTEXTO_JANELA, JanelaRef } from '../atendimento/dialogo/janela-modal';

export interface ContextoQr {
  numero: Numero;
  qr: QrCode | null;
  // Número recém-criado ou com o modo Desligado: o aviso "começa desligado" só vale para eles.
  desligado?: boolean;
}

export type ResultadoQr = 'conectado' | undefined;

export const INTERVALO_QR_MS = 3000;

type Fase = 'aguardando' | 'esgotado' | 'conectado';

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

// TODO(design-system): QR code. A moldura da imagem é local até o design system ter a dele
// (docs/pendencias.md, seção 10).

// Aberto pela JanelaModal com o número e o primeiro QR. Consulta /qr a cada 3 s, troca a imagem
// quando o QR muda e fecha sozinho ao conectar. O QR só existe neste componente.
@Component({
  selector: 'app-qr-dialog',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './qr.dialog.css',
  template: `
    <div class="qr-dialog">
      <div class="qr-dialog__cabecalho">
        <h2 class="qr-dialog__titulo" id="qr-titulo">Conectar {{ numero.apelido }}</h2>
        <p class="qr-dialog__instrucao" id="qr-instrucao">Use o celular de {{ numero.apelido }}:</p>
        <ol class="qr-dialog__passos" data-passos>
          <li>Abra o WhatsApp.</li>
          <li>Toque em Aparelhos conectados.</li>
          <li>Toque em Conectar um aparelho.</li>
          <li>Aponte a câmera para este QR.</li>
        </ol>
      </div>

      <div class="qr-dialog__area" aria-live="polite">
        @switch (fase()) {
          @case ('aguardando') {
            @if (qr(); as imagem) {
              <div class="qr-dialog__moldura">
                <img
                  class="qr-dialog__imagem"
                  [src]="imagem"
                  [alt]="'QR code para conectar ' + numero.apelido"
                  data-qr
                />
              </div>
              <p class="qr-dialog__instrucao" data-renova>O código se renova sozinho.</p>
            } @else {
              <div class="otz-estado qr-dialog__gerando" aria-busy="true">
                <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
                <p class="otz-estado__titulo">Gerando o QR</p>
                <span class="otz-esqueleto otz-esqueleto--bloco"></span>
              </div>
            }
          }
          @case ('esgotado') {
            <div class="otz-mensagem otz-mensagem--alerta" role="status" data-esgotado>
              <i class="pi pi-clock" aria-hidden="true"></i>
              <span>
                @if (porTempo()) {
                  Tempo esgotado, tente Reconectar.
                } @else {
                  O número está desconectado. Tente Reconectar.
                }
              </span>
            </div>
            <button
              class="otz-botao"
              type="button"
              [disabled]="reconectando()"
              [attr.aria-busy]="reconectando() ? 'true' : null"
              (click)="reconectar()"
            >
              <i class="pi pi-refresh" aria-hidden="true"></i>Reconectar
            </button>
          }
          @case ('conectado') {
            <span class="otz-tag otz-tag--concluido">
              <i class="pi pi-check-circle" aria-hidden="true"></i>Conectado
            </span>
            @if (proximoPasso()) {
              <!-- Spec 37, D6: o número nasce Desligado; leva à configuração -->
              <p class="qr-dialog__instrucao" data-proximo-passo>
                @if (desligado) {
                  Conectado. O número começa desligado: a IA não responde até você escolher o modo.
                } @else {
                  Conectado.
                }
              </p>
              @if (podeConfigurar()) {
                <button class="otz-botao" type="button" data-configurar-atendimento (click)="configurar()">
                  <i class="pi pi-cog" aria-hidden="true"></i>Configurar o atendimento
                </button>
              }
            }
          }
        }
      </div>

      @if (erro()) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert">
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span>
        </div>
      }

      <div class="qr-dialog__acoes">
        <button class="otz-botao otz-botao--secundario" type="button" (click)="fechar()">Fechar</button>
      </div>
    </div>
  `,
})
export class QrDialog {
  protected readonly ref = inject<JanelaRef<ResultadoQr>>(JanelaRef);
  private readonly contexto = inject(CONTEXTO_JANELA) as ContextoQr;
  private readonly servico = inject(NumerosService);
  private readonly avisos = inject(Avisos);
  private readonly destroyRef = inject(DestroyRef);
  private readonly router = inject(Router);
  private readonly euService = inject(EuService);
  private readonly status = inject(StatusService);
  // Spec 37, D6: só no ATENDIMENTO a janela fica aberta ao conectar, com o próximo passo.
  protected readonly proximoPasso = computed(() => perfilDoStatus(this.status.status()) === 'ATENDIMENTO');
  protected readonly podeConfigurar = computed(
    () =>
      this.euService.pode('atendimento_conversas') &&
      (this.euService.pode('atendimento_config') || this.euService.pode('atendimento_bloqueios')),
  );

  protected readonly ilustracoes = ILUSTRACOES;
  protected readonly numero = this.contexto.numero;
  protected readonly desligado = this.contexto.desligado === true;
  protected readonly qr = signal<string | null>(this.contexto.qr?.base64 ?? null);
  protected readonly fase = signal<Fase>('aguardando');
  protected readonly erro = signal<string | null>(null);
  protected readonly reconectando = signal(false);
  // Spec 38, D12: "Tempo esgotado" só quando o último QR chegou ao fim da validade.
  protected readonly porTempo = signal(false);
  private expiraEm: number | null = this.contexto.qr?.expira_em ? Date.parse(this.contexto.qr.expira_em) : null;

  private polling: Subscription | null = null;
  private destruido = false;

  constructor() {
    this.destroyRef.onDestroy(() => {
      this.destruido = true;
      this.parar();
      // Spec 38, D12: sair no meio do pareamento (Fechar, Esc ou voltar) deixa o número em Conectando
      if (this.fase() === 'aguardando') {
        this.avisos.erro(new Error('O número fica em Conectando: use Reconectar para tentar de novo.'));
      }
    });
    this.iniciar();
  }

  protected reconectar(): void {
    if (this.reconectando()) return;
    this.reconectando.set(true);
    this.erro.set(null);
    this.servico
      .reconectar(this.numero.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (r) => {
          this.reconectando.set(false);
          this.fase.set('aguardando');
          this.qr.set(null);
          // O QR antigo não vale mais: sem QR novo na resposta, a queda não é "tempo esgotado"
          this.expiraEm = null;
          this.aplicar(r);
          if (this.fase() === 'aguardando') this.iniciar();
        },
        error: (e: unknown) => {
          this.reconectando.set(false);
          this.erro.set(mensagemNumeros(e, 'Não foi possível pedir um QR novo.'));
        },
      });
  }

  protected fechar(): void {
    this.ref.fechar(this.fase() === 'conectado' ? 'conectado' : undefined);
  }

  protected configurar(): void {
    void this.router.navigate(['/numeros', this.numero.id]);
    this.ref.fechar('conectado');
  }

  private iniciar(): void {
    this.parar();
    // Resposta que chega depois de o modal fechar não recria um interval que ninguém cancela.
    if (this.destruido) return;
    // exhaustMap: com a Evolution lenta, não empilha consultas; erro numa não para as próximas.
    this.polling = interval(INTERVALO_QR_MS)
      .pipe(
        exhaustMap(() =>
          this.servico.qr(this.numero.id).pipe(
            catchError((e: unknown) => {
              this.erro.set(mensagemNumeros(e, 'Não foi possível consultar o QR.'));
              return EMPTY;
            }),
          ),
        ),
      )
      .subscribe((r) => this.aplicar(r));
  }

  private parar(): void {
    this.polling?.unsubscribe();
    this.polling = null;
  }

  private aplicar(r: RespostaQr): void {
    this.erro.set(null);
    if (r.status === 'conectado') {
      this.parar();
      this.concluir();
      return;
    }
    if (r.status === 'desconectado') {
      this.parar();
      this.porTempo.set(this.expiraEm !== null && !Number.isNaN(this.expiraEm) && Date.now() >= this.expiraEm);
      this.qr.set(null);
      this.fase.set('esgotado');
      return;
    }
    // Sem QR na resposta (a Evolution ainda gerando): fica o último até chegar o próximo.
    if (r.qr?.base64) {
      this.qr.set(r.qr.base64);
      this.expiraEm = r.qr.expira_em ? Date.parse(r.qr.expira_em) : null;
    }
  }

  private concluir(): void {
    this.qr.set(null);
    this.fase.set('conectado');
    const fechar = (telefone: string | null) => {
      this.avisos.sucesso(
        telefone ? `${this.numero.apelido} conectado: ${whatsappLegivel(telefone)}.` : `${this.numero.apelido} conectado.`,
      );
      if (this.proximoPasso()) return;
      this.ref.fechar('conectado');
    };
    this.servico
      .situacao(this.numero.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (s) => fechar(s.telefone),
        // Já conectou: sem o telefone, fecha do mesmo jeito (a lista mostra quando chegar).
        error: () => fechar(null),
      });
  }
}
