import {
  ApplicationRef,
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  EnvironmentInjector,
  Injectable,
  computed,
  createComponent,
  inject,
  input,
  output,
  viewChild,
} from '@angular/core';
import { Observable } from 'rxjs';


export interface PerguntaConfirmacao {
  titulo: string;
  mensagem: string;
  confirmar: string;
  cancelar?: string;
  // Destaca o botão de confirmar (apagar, desconectar).
  perigo?: boolean;
}

let proximoId = 0;

// <dialog> nativo aberto por showModal(): o navegador prende o foco e põe o fundo. Esc e Cancelar
// respondem "não"; clicar fora não fecha (o <dialog> nativo não fecha no fundo).
@Component({
  selector: 'app-dialogo-confirmacao',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './confirmacao.css',
  template: `
    <dialog
      #dialogo
      class="dialogo-confirmacao"
      role="alertdialog"
      [attr.aria-labelledby]="idTitulo"
      [attr.aria-describedby]="idMensagem"
      (cancel)="aoCancelar($event)"
    >
      <h2 class="dialogo-confirmacao__titulo" [id]="idTitulo">{{ pergunta().titulo }}</h2>
      <div class="dialogo-confirmacao__mensagem" [id]="idMensagem">
        @for (paragrafo of paragrafos(); track $index) {
          <p>{{ paragrafo }}</p>
        }
      </div>
      <div class="dialogo-confirmacao__acoes">
        <button
          #cancelar
          type="button"
          class="otz-botao otz-botao--secundario"
          autofocus
          data-resposta="nao"
          (click)="responder(false)"
        >
          {{ pergunta().cancelar ?? 'Cancelar' }}
        </button>
        <button
          type="button"
          class="otz-botao"
          [class.otz-botao--perigo]="!!pergunta().perigo"
          data-resposta="sim"
          (click)="responder(true)"
        >
          {{ pergunta().confirmar }}
        </button>
      </div>
    </dialog>
  `,
})
export class DialogoConfirmacao {
  readonly pergunta = input.required<PerguntaConfirmacao>();
  readonly resposta = output<boolean>();

  protected readonly idTitulo = `dialogo-confirmacao-${++proximoId}-titulo`;
  protected readonly idMensagem = `dialogo-confirmacao-${proximoId}-mensagem`;
  // Cada quebra de linha da mensagem vira um parágrafo.
  protected readonly paragrafos = computed(() =>
    this.pergunta()
      .mensagem.split('\n')
      .filter((p) => p.trim()),
  );

  private readonly dialogo = viewChild.required<ElementRef<HTMLDialogElement>>('dialogo');
  private readonly cancelar = viewChild.required<ElementRef<HTMLButtonElement>>('cancelar');
  private respondido = false;

  abrir(): void {
    this.dialogo().nativeElement.showModal();
    // Foco no Cancelar: Enter por engano não confirma nada.
    this.cancelar().nativeElement.focus();
  }

  fechar(): void {
    const dialogo = this.dialogo().nativeElement;
    if (dialogo.open) dialogo.close();
  }

  protected aoCancelar(evento: Event): void {
    // Quem fecha é o serviço, depois de entregar a resposta.
    evento.preventDefault();
    this.responder(false);
  }

  protected responder(sim: boolean): void {
    if (this.respondido) return;
    this.respondido = true;
    this.resposta.emit(sim);
  }
}

// Confirmação única do painel (spec 40, D11): era a ConfirmacaoAtendimento; a versão spartan/Tailwind saiu.
@Injectable({ providedIn: 'root' })
export class Confirmacao {
  private readonly app = inject(ApplicationRef);
  private readonly injetor = inject(EnvironmentInjector);

  // Emite true só se o usuário confirmou; Esc e Cancelar contam como não. Quem desistir de ouvir leva
  // o diálogo junto. Ao fechar, o foco volta para quem abriu o diálogo.
  perguntar(pergunta: PerguntaConfirmacao): Observable<boolean> {
    return new Observable<boolean>((assinante) => {
      const origem = document.activeElement instanceof HTMLElement ? document.activeElement : null;
      const ref = createComponent(DialogoConfirmacao, { environmentInjector: this.injetor });
      ref.setInput('pergunta', pergunta);
      document.body.appendChild(ref.location.nativeElement);
      this.app.attachView(ref.hostView);
      ref.changeDetectorRef.detectChanges();
      const inscricao = ref.instance.resposta.subscribe((sim) => {
        assinante.next(sim);
        assinante.complete();
      });
      ref.instance.abrir();
      return () => {
        inscricao.unsubscribe();
        ref.instance.fechar();
        this.app.detachView(ref.hostView);
        ref.destroy();
        // O host foi anexado à mão ao body; o destroy não o tira de lá.
        ref.location.nativeElement.remove();
        if (origem?.isConnected) origem.focus();
      };
    });
  }
}
