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
} from '@angular/core';
import { DatePipe } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable, Subscription } from 'rxjs';
import { Perfil } from '../../core/api';
import { EuService } from '../../core/eu.service';
import { Ajuda } from '../../shared/ajuda/ajuda';
import { ConversasService, idDaRota } from '../conversas.service';
import { Avisos } from '../../shared/avisos';
import { PerguntaConfirmacao, Confirmacao } from '../../shared/confirmacao';
import { ComAlteracoesPendentes } from '../../shared/alteracoes-pendentes.guard';
import { mensagemErro } from '../../shared/erro';
import { DocsMarkdown } from '../../docs/docs-markdown';

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

// Spec 24b: o perfil é markdown, renderizado (e sanitizado) pelo DocsMarkdown da Documentação.
@Component({
  selector: 'app-perfil-tab',
  imports: [DatePipe, Ajuda, DocsMarkdown],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './perfil.tab.css',
  host: { '(window:beforeunload)': 'avisarAoFecharAba($event)' },
  template: `
    <section class="otz-card" aria-labelledby="perfil-titulo">
      <div class="otz-secao__cabecalho">
        <h3 class="otz-secao__titulo" id="perfil-titulo" tabindex="-1">Sobre a pessoa</h3>
        @if (!carregando() && !erro() && !(editando() && podeEditar()) && temPerfil()) {
          <div class="otz-secao__acoes">
            @if (perfil()?.atualizado_em; as quando) {
              <span class="perfil__quando">Atualizado em {{ quando | date: 'dd/MM/yyyy HH:mm' }}</span>
            }
            @if (podeEditar()) {
              <button
                class="otz-botao otz-botao--secundario"
                id="perfil-editar"
                type="button"
                (click)="editar()"
              >
                <i class="pi pi-pencil" aria-hidden="true"></i>Editar
              </button>
            } @else {
              <!-- Spec 13: só ver -->
              <app-ajuda chave="acesso.soLeitura" [comRotulo]="true" />
            }
          </div>
        }
      </div>

      @if (carregando()) {
        <div class="otz-estado" aria-busy="true">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
          <p class="otz-estado__titulo">Carregando perfil</p>
          <span class="otz-esqueleto otz-esqueleto--titulo"></span>
          <span class="otz-esqueleto"></span>
          <span class="otz-esqueleto otz-esqueleto--bloco"></span>
        </div>
      } @else if (erro(); as mensagem) {
        <div class="otz-estado" role="alert">
          <img
            class="otz-estado__ilustracao"
            [src]="ilustracoes + '/generic-system-error.svg'"
            alt=""
          />
          <p class="otz-estado__titulo">Não conseguimos carregar o perfil</p>
          <p class="otz-estado__texto">{{ mensagem }}</p>
          <button class="otz-botao otz-botao--secundario" type="button" (click)="tentarDeNovo()">
            Tentar de novo
          </button>
        </div>
      } @else if (editando() && podeEditar()) {
        <div class="otz-campo">
          <div class="perfil__rotulo">
            <label class="otz-campo__rotulo" for="perfil-md">Sobre a pessoa</label>
            <span class="perfil__contador" id="perfil-contador" aria-live="polite">{{
              caracteres()
            }}</span>
          </div>
          <textarea
            class="otz-campo__controle perfil__editor"
            id="perfil-md"
            spellcheck="false"
            rows="16"
            aria-describedby="perfil-contador"
            [value]="rascunho()"
            (input)="rascunho.set(valorDe($event))"
          ></textarea>
        </div>
        <div class="otz-secao__acoes perfil__acoes">
          <button
            class="otz-botao"
            id="perfil-salvar"
            type="button"
            (click)="salvar()"
            [disabled]="salvando()"
          >
            @if (salvando()) {
              <i class="pi pi-spin pi-spinner" aria-hidden="true"></i>Salvando…
            } @else {
              <i class="pi pi-check" aria-hidden="true"></i>Salvar
            }
          </button>
          <button
            class="otz-botao otz-botao--secundario"
            type="button"
            (click)="cancelar()"
            [disabled]="salvando()"
          >
            Cancelar
          </button>
        </div>
      } @else if (temPerfil()) {
        <!-- TODO(design-system): área de markdown renderizado (DocsMarkdown, da Documentação). -->
        <app-docs-markdown class="perfil__markdown" [texto]="perfil()?.conteudo_md ?? ''" />
      } @else {
        <div class="otz-estado">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
          <p class="otz-estado__titulo">Nada sobre a pessoa ainda</p>
          <p class="otz-estado__texto">
            Escreva o que o assistente deve saber sobre esta pessoa ou grupo; ele também completa com o
            tempo.
          </p>
          @if (podeEditar()) {
            <button
              class="otz-botao otz-botao--secundario"
              id="perfil-editar"
              type="button"
              (click)="editar()"
            >
              Escrever perfil
            </button>
          } @else {
            <app-ajuda chave="acesso.soLeitura" [comRotulo]="true" />
          }
        </div>
      }
    </section>
  `,
})
export class PerfilTab implements ComAlteracoesPendentes {
  private readonly servico = inject(ConversasService);
  private readonly avisos = inject(Avisos);
  private readonly confirmacao = inject(Confirmacao);
  private readonly euService = inject(EuService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  protected readonly podeEditar = computed(() => this.euService.podeEditar('conversas'));

  // Parâmetro :id da rota (conversa.id); nas abas, herdado da rota pai.
  readonly id = input.required<number, unknown>({ transform: idDaRota });

  protected readonly ilustracoes = ILUSTRACOES;
  protected readonly perfil = signal<Perfil | null>(null);
  protected readonly carregando = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly editando = signal(false);
  protected readonly rascunho = signal('');
  protected readonly salvando = signal(false);

  protected readonly temPerfil = computed(() => !!this.perfil()?.conteudo_md?.trim());
  protected readonly alterado = computed(
    () => this.editando() && this.rascunho() !== (this.perfil()?.conteudo_md ?? ''),
  );
  protected readonly caracteres = computed(() => {
    const n = this.rascunho().length;
    return n === 1 ? '1 caractere' : `${n.toLocaleString('pt-BR')} caracteres`;
  });

  private carga?: Subscription;
  // Cada troca de conversa (e a destruição do componente) abre uma nova visita: a resposta de um
  // salvamento feito numa visita anterior não pode fechar o editor aberto nesta.
  private visita = 0;

  constructor() {
    effect(() => {
      this.id();
      untracked(() => {
        this.visita++;
        this.carregar();
      });
    });
    this.destroyRef.onDestroy(() => {
      this.visita++;
      this.carga?.unsubscribe();
    });
  }

  alteracoesPendentes(): boolean {
    return this.alterado();
  }

  // Spec 24b: o guard de saída pergunta com o diálogo do design system.
  perguntarDescarte(pergunta: PerguntaConfirmacao): Observable<boolean> {
    return this.confirmacao.perguntar(pergunta);
  }

  protected avisarAoFecharAba(evento: BeforeUnloadEvent): void {
    if (this.alteracoesPendentes()) evento.preventDefault();
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLTextAreaElement).value;
  }

  protected carregar(): void {
    const conversaId = this.id();
    this.carga?.unsubscribe();
    this.carregando.set(true);
    this.erro.set(null);
    this.editando.set(false);
    this.salvando.set(false);
    this.perfil.set(null);
    this.carga = this.servico
      .perfil(conversaId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (p) => {
          this.perfil.set(p);
          this.carregando.set(false);
        },
        error: (e: unknown) => {
          this.carregando.set(false);
          // Perfil inexistente já vem como conteudo_md vazio; 404 é a conversa que não existe.
          this.erro.set(mensagemErro(e, 'Não foi possível carregar o perfil.'));
        },
      });
  }

  protected tentarDeNovo(): void {
    this.carregar();
    // O botão some durante a carga: o foco vai para o título do cartão.
    this.focar('#perfil-titulo');
  }

  protected editar(): void {
    this.rascunho.set(this.perfil()?.conteudo_md ?? '');
    this.editando.set(true);
    this.focar('#perfil-md');
  }

  protected cancelar(): void {
    this.editando.set(false);
    // O editor sumiu com o botão: o foco vai para o Editar (ou o Escrever perfil).
    this.focar('#perfil-editar', '#perfil-titulo');
  }

  protected salvar(): void {
    const conversaId = this.id();
    const visita = this.visita;
    if (this.salvando()) return;
    this.salvando.set(true);
    this.servico.salvarPerfil(conversaId, this.rascunho()).subscribe({
      next: (p) => {
        if (visita !== this.visita) {
          // Voltou para a mesma conversa: atualiza o que está sendo lido, nunca um editor aberto.
          if (this.mostrando(conversaId) && !this.editando() && !this.carregando() && !this.erro()) {
            this.perfil.set(p);
          }
          this.avisos.sucesso(this.naConversa(conversaId, 'Perfil salvo.'));
          return;
        }
        this.salvando.set(false);
        this.perfil.set(p);
        this.editando.set(false);
        this.avisos.sucesso('Perfil salvo.');
        this.focar('#perfil-editar', '#perfil-titulo');
      },
      error: (e: unknown) => {
        if (visita !== this.visita) {
          this.avisos.erro(e, 'Não foi possível salvar o perfil.', this.outraConversa(conversaId));
          return;
        }
        // Continua editando para não perder o texto digitado.
        this.salvando.set(false);
        this.avisos.erro(e, 'Não foi possível salvar o perfil. O texto continua no editor.');
        this.focar('#perfil-salvar');
      },
    });
  }

  // O prefixo do aviso segue a conversa na tela (por id), não a visita: voltar para a mesma
  // conversa antes da resposta é estar lendo ela.
  private mostrando(conversaId: number): boolean {
    return !this.destroyRef.destroyed && Object.is(conversaId, this.id());
  }

  private naConversa(conversaId: number, mensagem: string): string {
    const outra = this.outraConversa(conversaId);
    return outra ? `${outra}: ${mensagem}` : mensagem;
  }

  private outraConversa(conversaId: number): string | undefined {
    return this.mostrando(conversaId) ? undefined : this.servico.rotulo(conversaId);
  }

  // Foco depois da próxima renderização, no primeiro destino que existir. Fora da tela, nada: sem
  // view, o afterNextRender lançaria NG0911.
  private focar(...seletores: string[]): void {
    if (this.destroyRef.destroyed) return;
    afterNextRender(
      {
        write: () => {
          for (const seletor of seletores) {
            const alvo = this.host.nativeElement.querySelector<HTMLElement>(seletor);
            if (alvo) {
              alvo.focus();
              return;
            }
          }
        },
      },
      { injector: this.injector },
    );
  }
}
