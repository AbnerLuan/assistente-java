import { ChangeDetectionStrategy, Component, DestroyRef, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { EMPTY, Subscription, catchError, exhaustMap, interval } from 'rxjs';
import { RespostaQr } from '../core/api';
import { NumerosService, mensagemNumeros } from '../numeros/numeros.service';

export const INTERVALO_DO_QR_MS = 3000;

type Fase = 'aguardando' | 'esgotado' | 'conectado';

// O QR em tela cheia (spec P, P2): consulta o código a cada 3 s, troca a imagem quando muda e avisa ao conectar. O código só existe aqui, na memória da tela.
@Component({
  selector: 'app-qr-tela-cheia',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './cliente.css',
  template: `
    <div class="cliente-qr" role="dialog" aria-modal="true" aria-labelledby="qr-cliente-titulo" data-qr-tela>
      <h2 class="otz-secao__titulo" id="qr-cliente-titulo">Conectar o WhatsApp da clínica</h2>
      <ol class="cliente-qr__passos" data-passos>
        <li>No celular da clínica, abra o WhatsApp.</li>
        <li>Toque em Aparelhos conectados.</li>
        <li>Toque em Conectar um aparelho.</li>
        <li>Aponte a câmera para este código.</li>
      </ol>

      @switch (fase()) {
        @case ('aguardando') {
          @if (codigo(); as imagem) {
            <div class="cliente-qr__moldura">
              <img class="cliente-qr__imagem" [src]="imagem" alt="Código para conectar o WhatsApp da clínica" data-qr />
            </div>
            <p class="otz-kpi__referencia" data-renova>O código se renova sozinho.</p>
          } @else {
            <div class="otz-estado" aria-busy="true"><p class="otz-estado__texto">Gerando o código…</p></div>
          }
        }
        @case ('esgotado') {
          <div class="otz-mensagem otz-mensagem--alerta" role="status" data-esgotado>
            <i class="pi pi-clock" aria-hidden="true"></i><span>O tempo acabou. Peça um código novo.</span>
          </div>
          <button type="button" class="otz-botao cliente-alvo" data-reconectar [disabled]="reconectando()" (click)="reconectar()">
            <i class="pi pi-refresh" aria-hidden="true"></i>Gerar código novo
          </button>
        }
        @case ('conectado') {
          <span class="otz-tag otz-tag--concluido" data-conectado>
            <i class="pi pi-check-circle" aria-hidden="true"></i>WhatsApp conectado
          </span>
          <button type="button" class="otz-botao cliente-alvo" data-concluir (click)="fechar.emit('conectado')">Continuar</button>
        }
      }

      @if (erro()) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="qr">
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span>
        </div>
      }

      @if (fase() !== 'conectado') {
        <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-cancelar (click)="fechar.emit('cancelado')">
          Fechar
        </button>
      }
    </div>
  `,
})
export class QrTelaCheia {
  private readonly servico = inject(NumerosService);
  private readonly destroyRef = inject(DestroyRef);

  readonly numeroId = input.required<number>();
  readonly qrInicial = input<string | null>(null);
  readonly fechar = output<'conectado' | 'cancelado'>();

  protected readonly codigo = signal<string | null>(null);
  protected readonly fase = signal<Fase>('aguardando');
  protected readonly erro = signal<string | null>(null);
  protected readonly reconectando = signal(false);

  private polling: Subscription | null = null;
  private iniciado = false;

  constructor() {
    queueMicrotask(() => this.comecar());
    this.destroyRef.onDestroy(() => this.parar());
  }

  private comecar(): void {
    if (this.iniciado) return;
    this.iniciado = true;
    this.codigo.set(this.qrInicial());
    this.consultar();
  }

  protected reconectar(): void {
    if (this.reconectando()) return;
    this.reconectando.set(true);
    this.erro.set(null);
    this.servico
      .reconectar(this.numeroId())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (r) => {
          this.reconectando.set(false);
          this.fase.set('aguardando');
          this.codigo.set(null);
          this.aplicar(r);
          if (this.fase() === 'aguardando') this.consultar();
        },
        error: (e: unknown) => {
          this.reconectando.set(false);
          this.erro.set(mensagemNumeros(e, 'Não foi possível pedir um código novo.'));
        },
      });
  }

  // exhaustMap: com a resposta lenta, não empilha consultas; um erro não para as próximas
  private consultar(): void {
    this.parar();
    this.polling = interval(INTERVALO_DO_QR_MS)
      .pipe(
        exhaustMap(() =>
          this.servico.qr(this.numeroId()).pipe(
            catchError((e: unknown) => {
              this.erro.set(mensagemNumeros(e, 'Não foi possível consultar o código.'));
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
      this.codigo.set(null);
      this.fase.set('conectado');
      return;
    }
    if (r.status === 'desconectado') {
      this.parar();
      this.codigo.set(null);
      this.fase.set('esgotado');
      return;
    }
    // Sem código na resposta (ainda gerando): fica o último até chegar o próximo
    if (r.qr?.base64) this.codigo.set(r.qr.base64);
  }
}
