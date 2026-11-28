import {
  ChangeDetectionStrategy,
  Component,
  DOCUMENT,
  computed,
  inject,
  signal,
} from '@angular/core';
import { AcessoAtual } from '../../core/api';
import { AuthService } from '../../core/auth.service';
import { mensagemErro } from '../../shared/erro';
import { PainelDoClienteService } from '../painel-do-cliente.service';
import { AcessoAtualService } from './acesso-atual.service';

const MOTIVO_MINIMO = 3;
const MOTIVO_MAXIMO = 500;

// A faixa fixa do "ver como" (spec Suporte, S3, D8 e D9): mostra de quem é o painel, o modo e a hora em que o acesso acaba, tudo lido do servidor
// (GET /api/equipe/acesso-atual), não do que a aba de origem mandou. "Encerrar" fecha o acesso e a aba; "Passar a editar" pede o motivo, encerra o acesso `ver` e abre
// um `editar` novo (a F4 não troca o modo de um acesso aberto). Acabando o acesso (o tempo ou o 401), vira "Acesso encerrado" e o painel não pede mais nada.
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
        <p class="faixa__texto"><strong>Acesso encerrado.</strong> Feche esta aba.</p>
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
        @if (erro(); as e) {
          <p class="faixa__erro" role="alert" data-erro>{{ e }}</p>
        }
        @if (confirmando()) {
          <div
            class="faixa__confirmacao"
            role="dialog"
            aria-modal="true"
            aria-labelledby="faixa-editar-titulo"
            data-dialogo="editar"
          >
            <h2 class="otz-secao__titulo" id="faixa-editar-titulo">Passar a editar {{ nome() }}</h2>
            <p>
              Você vai poder alterar os dados deste cliente. O acesso de leitura é encerrado, um de
              edição é aberto e a troca fica registrada na auditoria do cliente, com o motivo.
            </p>
            <label for="faixa-motivo">Motivo (de {{ minimo }} a {{ maximo }} caracteres)</label>
            <textarea
              id="faixa-motivo"
              class="faixa__motivo"
              data-motivo
              [maxLength]="maximo"
              [value]="motivo()"
              (input)="motivo.set($any($event.target).value)"
            ></textarea>
            <div class="faixa__acoes">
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
          </div>
        }
      </div>
    }
  `,
})
export class FaixaVerComo {
  protected readonly auth = inject(AuthService);
  private readonly acessoAtual = inject(AcessoAtualService);
  private readonly painel = inject(PainelDoClienteService);
  private readonly documento = inject(DOCUMENT);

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
      next: (a) => this.atual.set(a),
      // 401: o interceptor já marcou o acesso como encerrado. Outro erro (rota fora do ar): a faixa usa o que o painel já sabe
      error: () => undefined,
    });
  }

  protected abrirConfirmacao(): void {
    this.erro.set(null);
    this.motivo.set('');
    this.confirmando.set(true);
  }

  protected cancelar(): void {
    this.confirmando.set(false);
    this.motivo.set('');
  }

  protected confirmar(): void {
    if (!this.motivoValido() || this.enviando()) return;
    this.enviando.set(true);
    this.erro.set(null);
    this.acessoAtual.passarParaEditar(this.motivo().trim()).subscribe({
      next: (aberto) => {
        // O acesso novo vale no lugar do antigo: o token só vai para a memória
        this.auth.trocarTokenDeAcesso(aberto.token);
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
