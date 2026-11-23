import {
  ApplicationRef,
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  EnvironmentInjector,
  Injectable,
  InjectionToken,
  Injector,
  Type,
  createComponent,
  inject,
  input,
  output,
  viewChild,
} from '@angular/core';
import { Location } from '@angular/common';
import { Observable } from 'rxjs';

// TODO(design-system): diálogo modal. Janela com conteúdo (formulário, QR), local até o design system
// ter o componente dele (docs/pendencias.md, seção 10).

// O contexto que quem abriu passou para o conteúdo da janela.
export const CONTEXTO_JANELA = new InjectionToken<unknown>('CONTEXTO_JANELA');

// O conteúdo fecha a janela por aqui, com o resultado (ou sem nada, se cancelou). Só o primeiro vale.
export class JanelaRef<R> {
  private fechada = false;

  constructor(private readonly aoFechar: (resultado: R | undefined) => void) {}

  fechar(resultado?: R): void {
    if (this.fechada) return;
    this.fechada = true;
    this.aoFechar(resultado);
  }
}

export interface OpcoesJanela<C> {
  contexto?: C;
  idTitulo: string;
  idDescricao?: string;
  // Para onde o foco volta ao fechar. Sem isto, é o elemento focado na abertura. Uma função é lida só
  // no fechamento: serve quando o botão que abriu foi trocado (por um spinner) antes de a janela abrir.
  origem?: HTMLElement | (() => HTMLElement | null);
}

const FOCAVEIS =
  'input:not([disabled]), select:not([disabled]), textarea:not([disabled]), button:not([disabled]), ' +
  'a[href], [tabindex]:not([tabindex="-1"])';

// <dialog> nativo aberto por showModal(): o navegador prende o foco e põe o fundo. Esc fecha como
// "Cancelar"; clicar fora não fecha (o <dialog> nativo não fecha no fundo).
@Component({
  selector: 'app-janela-modal',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './janela-modal.css',
  template: `
    <dialog
      #dialogo
      class="janela-modal"
      role="dialog"
      [attr.aria-labelledby]="idTitulo()"
      [attr.aria-describedby]="idDescricao()"
      (cancel)="aoCancelar($event)"
    >
      <ng-content />
    </dialog>
  `,
})
export class JanelaModalComponente {
  readonly idTitulo = input.required<string>();
  readonly idDescricao = input<string | null>(null);
  readonly cancelada = output<void>();

  private readonly dialogo = viewChild.required<ElementRef<HTMLDialogElement>>('dialogo');

  abrir(): void {
    const dialogo = this.dialogo().nativeElement;
    dialogo.showModal();
    dialogo.querySelector<HTMLElement>(FOCAVEIS)?.focus();
  }

  fechar(): void {
    const dialogo = this.dialogo().nativeElement;
    if (dialogo.open) dialogo.close();
  }

  protected aoCancelar(evento: Event): void {
    // Quem fecha é o serviço, depois de entregar o resultado.
    evento.preventDefault();
    this.cancelada.emit();
  }
}

// Abre um componente dentro da janela modal. No lugar do HlmDialogService nos diálogos de Números.
@Injectable({ providedIn: 'root' })
export class JanelaModal {
  private readonly app = inject(ApplicationRef);
  private readonly injetor = inject(EnvironmentInjector);
  private readonly location = inject(Location, { optional: true });

  // Emite o resultado (undefined com Esc ou Cancelar) e completa. Quem desistir de ouvir leva a janela
  // junto. Voltar/Avançar do navegador fecha como Cancelar (como o closeOnNavigation do CDK). Ao
  // fechar, o foco volta para a origem.
  abrir<R, C = unknown>(componente: Type<unknown>, opcoes: OpcoesJanela<C>): Observable<R | undefined> {
    return new Observable<R | undefined>((assinante) => {
      const focado = document.activeElement instanceof HTMLElement ? document.activeElement : null;
      const origem = () => {
        const o = opcoes.origem;
        if (!o) return focado;
        return typeof o === 'function' ? o() : o;
      };
      let aberta = true;
      // Limpa antes de entregar o resultado: quem ouve pode abrir outra janela (o QR depois do
      // Conectar novo), e o foco devolvido a quem abriu esta não pode roubar o foco da nova.
      const limpar = () => {
        if (!aberta) return;
        aberta = false;
        inscricao.unsubscribe();
        navegacao?.unsubscribe();
        janela.instance.fechar();
        this.app.detachView(conteudo.hostView);
        this.app.detachView(janela.hostView);
        conteudo.destroy();
        janela.destroy();
        // O host foi anexado à mão ao body; o destroy não o tira de lá.
        janela.location.nativeElement.remove();
        const destino = origem();
        if (destino?.isConnected) destino.focus();
      };
      const ref = new JanelaRef<R>((resultado) => {
        limpar();
        assinante.next(resultado);
        assinante.complete();
      });
      const injetorDoConteudo = Injector.create({
        providers: [
          { provide: JanelaRef, useValue: ref },
          { provide: CONTEXTO_JANELA, useValue: opcoes.contexto },
        ],
        parent: this.injetor,
      });
      const conteudo = createComponent(componente, {
        environmentInjector: this.injetor,
        elementInjector: injetorDoConteudo,
      });
      const janela = createComponent(JanelaModalComponente, {
        environmentInjector: this.injetor,
        projectableNodes: [[conteudo.location.nativeElement]],
      });
      janela.setInput('idTitulo', opcoes.idTitulo);
      janela.setInput('idDescricao', opcoes.idDescricao ?? null);
      document.body.appendChild(janela.location.nativeElement);
      this.app.attachView(conteudo.hostView);
      this.app.attachView(janela.hostView);
      conteudo.changeDetectorRef.detectChanges();
      janela.changeDetectorRef.detectChanges();
      const inscricao = janela.instance.cancelada.subscribe(() => ref.fechar(undefined));
      const navegacao = this.location?.subscribe(() => ref.fechar(undefined));
      janela.instance.abrir();
      return limpar;
    });
  }
}
