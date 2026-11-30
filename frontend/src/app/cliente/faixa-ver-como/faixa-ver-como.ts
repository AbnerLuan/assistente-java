import {
  ChangeDetectionStrategy,
  ChangeDetectorRef,
  Component,
  DOCUMENT,
  ElementRef,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { AcessoAtual } from '../../core/api';
import { AuthService } from '../../core/auth.service';
import { mensagemErro } from '../../shared/erro';
import { PainelDoClienteService } from '../painel-do-cliente.service';
import { AcessoAtualService } from './acesso-atual.service';

const MOTIVO_MINIMO = 3;
const MOTIVO_MAXIMO = 500;

// A faixa fixa do "ver como" (spec Suporte, S3, D8 e D9): mostra de quem é o painel, o modo e a hora em que o acesso acaba, tudo lido do servidor
// (GET /api/equipe/acesso-atual), não do que a aba de origem mandou. "Encerrar" fecha o acesso e a aba; "Passar a editar" abre uma janela sobreposta (spec U5 lote 3, U8) que pede o motivo,
// encerra o acesso `ver` e abre um `editar` novo (a F4 não troca o modo de um acesso aberto). Acabando o acesso (o tempo ou o 401), vira "Acesso encerrado" e o painel não pede mais nada;
// a tela inteira de encerrado, com o botão "Voltar à ficha do cliente", é do casco (shell-do-cliente).
@Component({
  selector: 'app-faixa-ver-como',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './faixa-ver-como.css',
  template: `
    @if (auth.acessoEncerrado()) {
      <div
        class="faixa faixa--encerrado"
        role="status"
        data-faixa="ver-como"
        data-estado="encerrado"
      >
        <i class="pi pi-lock" aria-hidden="true"></i>
        <p class="faixa__texto"><strong>Acesso encerrado.</strong></p>
      </div>
    } @else {
      <div
        class="faixa"
        [class.faixa--editar]="modo() === 'editar'"
        role="status"
        data-faixa="ver-como"
        [attr.data-modo]="modo()"
      >
        <i
          class="pi"
          [class.pi-eye]="modo() === 'ver'"
          [class.pi-pencil]="modo() === 'editar'"
          aria-hidden="true"
        ></i>
        <p class="faixa__texto" data-texto>
          @if (modo() === 'editar') {
            Você está editando <strong>{{ nome() }}</strong> · modo edição{{ encerraAs() }}
          } @else {
            Você está vendo como <strong>{{ nome() }}</strong> · só leitura{{ encerraAs() }}
          }
        </p>
        <div class="faixa__acoes">
          @if (modo() === 'ver') {
            <button
              type="button"
              class="otz-botao otz-botao--secundario"
              data-acao="editar"
              [disabled]="confirmando()"
              (click)="abrirConfirmacao()"
            >
              Passar a editar
            </button>
          }
          <button
            type="button"
            class="otz-botao otz-botao--secundario"
            data-acao="encerrar"
            [disabled]="enviando()"
            (click)="encerrar()"
          >
            Encerrar
          </button>
        </div>
        @if (!confirmando() && erro(); as e) {
          <p class="faixa__erro" role="alert" data-erro>{{ e }}</p>
        }
        <dialog
          #dialogo
          class="faixa__dialogo"
          aria-labelledby="faixa-editar-titulo"
          data-dialogo="editar"
          (cancel)="$event.preventDefault(); cancelar()"
        >
          @if (confirmando()) {
            <h2 class="otz-secao__titulo" id="faixa-editar-titulo">Passar a editar {{ nome() }}</h2>
            <p>
              Você vai poder alterar os dados deste cliente. O acesso de leitura é encerrado, um de
              edição é aberto, vale até a hora de encerrar e a troca fica registrada na auditoria do
              cliente, com o motivo.
            </p>
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="faixa-motivo"
                >Motivo (de {{ minimo }} a {{ maximo }} caracteres)</label
              >
              <textarea
                #campoMotivo
                id="faixa-motivo"
                class="otz-campo__controle faixa__motivo"
                data-motivo
                rows="4"
                [maxLength]="maximo"
                [value]="motivo()"
                (input)="motivo.set($any($event.target).value)"
              ></textarea>
            </div>
            @if (erro(); as e) {
              <p class="faixa__erro" role="alert" data-erro>{{ e }}</p>
            }
            <div class="faixa__acoes faixa__acoes--dialogo">
              <button
                type="button"
                class="otz-botao otz-botao--secundario"
                data-acao="cancelar-edicao"
                (click)="cancelar()"
              >
                Cancelar
              </button>
              <button
                type="button"
                class="otz-botao"
                data-acao="confirmar-edicao"
                [disabled]="!motivoValido() || enviando()"
                (click)="confirmar()"
              >
                Passar a editar
              </button>
            </div>
          }
        </dialog>
      </div>
    }
  `,
})
export class FaixaVerComo {
  protected readonly auth = inject(AuthService);
  private readonly acessoAtual = inject(AcessoAtualService);
  private readonly painel = inject(PainelDoClienteService);
  private readonly documento = inject(DOCUMENT);
  private readonly detector = inject(ChangeDetectorRef);
  private readonly dialogo = viewChild<ElementRef<HTMLDialogElement>>('dialogo');
  private readonly campoMotivo = viewChild<ElementRef<HTMLTextAreaElement>>('campoMotivo');

  protected readonly minimo = MOTIVO_MINIMO;
  protected readonly maximo = MOTIVO_MAXIMO;
  protected readonly atual = signal<AcessoAtual | null>(null);
  protected readonly confirmando = signal(false);
  protected readonly motivo = signal('');
  protected readonly enviando = signal(false);
  protected readonly erro = signal<string | null>(null);

  protected readonly modo = computed(
    () => this.atual()?.modo ?? this.painel.painel()?.ver_como?.modo ?? 'ver',
  );
  protected readonly nome = computed(() => {
    const doServidor = this.atual()?.cliente_nome;
    if (doServidor) return doServidor;
    const c = this.painel.painel()?.cliente;
    return c?.nome_exibicao?.trim() || c?.nome || '';
  });
  // " · encerra às HH:MM" (hora local); sem a hora do servidor, nada
  protected readonly encerraAs = computed(() => {
    const expira = this.atual()?.expira_em;
    const data = expira ? new Date(expira) : null;
    if (!data || Number.isNaN(data.getTime())) return '';
    return ` · encerra às ${data.toLocaleTimeString('pt-BR', { hour: '2-digit', minute: '2-digit' })}`;
  });
  protected readonly motivoValido = computed(() => {
    const tamanho = [...this.motivo().trim()].length;
    return tamanho >= MOTIVO_MINIMO && tamanho <= MOTIVO_MAXIMO;
  });

  constructor() {
    this.carregar();
  }

  private carregar(): void {
    this.acessoAtual.atual().subscribe({
      next: (a) => {
        this.atual.set(a);
        // O F5 e a tela de encerrado precisam saber de quem é o acesso e até quando vale
        this.auth.registrarAcessoLido(a.cliente_id, a.modo, a.expira_em);
      },
      // 401: o interceptor já marcou o acesso como encerrado. Outro erro (rota fora do ar): a faixa usa o que o painel já sabe
      error: () => undefined,
    });
  }

  protected abrirConfirmacao(): void {
    this.erro.set(null);
    this.motivo.set('');
    this.confirmando.set(true);
    // A janela sobreposta (<dialog> nativo): o navegador prende o foco, põe o fundo e o Esc cancela. O foco vai para o campo do motivo.
    this.detector.detectChanges();
    const janela = this.dialogo()?.nativeElement;
    if (janela && !janela.open) {
      if (typeof janela.showModal === 'function') janela.showModal();
      else janela.setAttribute('open', '');
    }
    this.campoMotivo()?.nativeElement.focus();
  }

  protected cancelar(): void {
    // Com o pedido de "Passar a editar" em voo, Esc e Cancelar não fazem nada (o pedido seguiria e o diálogo já teria sumido)
    if (this.enviando()) return;
    this.fecharJanela();
    this.confirmando.set(false);
    this.motivo.set('');
    this.erro.set(null);
  }

  private fecharJanela(): void {
    const janela = this.dialogo()?.nativeElement;
    if (!janela) return;
    if (typeof janela.close === 'function') janela.close();
    else janela.removeAttribute('open');
  }

  protected confirmar(): void {
    if (!this.motivoValido() || this.enviando()) return;
    this.enviando.set(true);
    this.erro.set(null);
    this.acessoAtual.passarParaEditar(this.motivo().trim()).subscribe({
      next: (aberto) => {
        // O acesso novo vale no lugar do antigo: o token só vai para a memória
        this.auth.trocarTokenDeAcesso(aberto.token, { modo: aberto.modo, expiraEm: aberto.expira_em });
        this.fecharJanela();
        this.confirmando.set(false);
        this.motivo.set('');
        this.enviando.set(false);
        this.painel.carregar(true).subscribe();
        this.carregar();
      },
      error: (e: unknown) => {
        this.enviando.set(false);
        this.erro.set(mensagemErro(e, 'Não foi possível passar a editar.'));
      },
    });
  }

  protected encerrar(): void {
    if (this.enviando()) return;
    this.enviando.set(true);
    this.erro.set(null);
    this.acessoAtual.encerrar().subscribe({
      next: () => {
        this.enviando.set(false);
        this.auth.encerrarAcesso();
        // Só fecha a aba que um script abriu; se o navegador não deixar, fica a faixa "Acesso encerrado"
        this.documento.defaultView?.close();
      },
      error: (e: unknown) => {
        this.enviando.set(false);
        this.erro.set(mensagemErro(e, 'Não foi possível encerrar o acesso.'));
      },
    });
  }
}
