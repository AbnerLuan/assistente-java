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
import { LIMITE_RESUMO, Resumo } from '../../core/api';
import { EuService } from '../../core/eu.service';
import { Ajuda } from '../../shared/ajuda/ajuda';
import { ConversasService, idDaRota } from '../conversas.service';
import { Avisos } from '../../shared/avisos';
import { PerguntaConfirmacao, Confirmacao } from '../../shared/confirmacao';
import { ComAlteracoesPendentes } from '../../shared/alteracoes-pendentes.guard';
import { mensagemErro } from '../../shared/erro';
import { tamanhoEmCaracteres } from '../../shared/validadores';

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

// O resumo é texto puro (vai como está para o Claude): sem markdown renderizado.
@Component({
  selector: 'app-resumo-tab',
  imports: [DatePipe, Ajuda],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './resumo.tab.css',
  host: { '(window:beforeunload)': 'avisarAoFecharAba($event)' },
  template: `
    <section class="otz-card" aria-labelledby="resumo-titulo">
      <div class="otz-secao__cabecalho">
        <h3 class="otz-secao__titulo" id="resumo-titulo" tabindex="-1">Resumo</h3>
        @if (!carregando() && !erro() && !(editando() && podeEditar()) && resumo()?.resumo) {
          <div class="otz-secao__acoes">
            @if (resumo()?.atualizado_em; as quando) {
              <span class="resumo__quando">Atualizado em {{ quando | date: 'dd/MM/yyyy HH:mm' }}</span>
            }
            @if (podeEditar()) {
              <button
                class="otz-botao otz-botao--secundario"
                id="resumo-editar"
                type="button"
                (click)="editar()"
              >
                <i class="pi pi-pencil" aria-hidden="true"></i>Editar
              </button>
              <button
                class="otz-botao otz-botao--secundario"
                id="resumo-apagar"
                type="button"
                [disabled]="salvando()"
                (click)="apagar()"
              >
                <i class="pi pi-trash" aria-hidden="true"></i>Apagar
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
          <p class="otz-estado__titulo">Carregando resumo</p>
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
          <p class="otz-estado__titulo">Não conseguimos carregar o resumo</p>
          <p class="otz-estado__texto">{{ mensagem }}</p>
          <button class="otz-botao otz-botao--secundario" type="button" (click)="tentarDeNovo()">
            Tentar de novo
          </button>
        </div>
      } @else if (editando() && podeEditar()) {
        <div class="otz-campo" [class.otz-campo--invalido]="!!erroCampo()">
          <div class="resumo__rotulo">
            <label class="otz-campo__rotulo" for="resumo-texto">Resumo da conversa anterior</label>
            <span class="resumo__contador" id="resumo-contador" aria-live="polite">{{
              caracteres()
            }}</span>
          </div>
          <textarea
            class="otz-campo__controle resumo__editor"
            id="resumo-texto"
            rows="12"
            [value]="rascunho()"
            [attr.aria-invalid]="erroCampo() ? true : null"
            [attr.aria-describedby]="erroCampo() ? 'resumo-contador erro-resumo' : 'resumo-contador'"
            (input)="rascunho.set(valorDe($event))"
            (blur)="tocado.set(true)"
          ></textarea>
          @if (erroCampo(); as e) {
            <p class="otz-campo__erro" id="erro-resumo">
              <i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>{{ e }}</span>
            </p>
          }
        </div>
        <div class="otz-secao__acoes resumo__acoes">
          <button
            class="otz-botao"
            id="resumo-salvar"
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
      } @else if (resumo()?.resumo; as texto) {
        <p class="resumo__apoio">
          O que o assistente lembra das mensagens que já saíram do contexto. É reescrito sozinho a cada
          corte da conversa; o que você editar vale até o próximo corte.
        </p>
        <article class="resumo__texto" aria-label="Resumo">{{ texto }}</article>
      } @else {
        <div class="otz-estado">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
          <p class="otz-estado__titulo">Ainda não há resumo</p>
          <p class="otz-estado__texto">
            O assistente escreve um sozinho quando a conversa passa de 60 mensagens; você também pode
            escrever o que ele deve lembrar do que veio antes.
          </p>
          @if (podeEditar()) {
            <button
              class="otz-botao otz-botao--secundario"
              id="resumo-editar"
              type="button"
              (click)="editar()"
            >
              Escrever resumo
            </button>
          } @else {
            <app-ajuda chave="acesso.soLeitura" [comRotulo]="true" />
          }
        </div>
      }
    </section>
  `,
})
export class ResumoTab implements ComAlteracoesPendentes {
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
  protected readonly resumo = signal<Resumo | null>(null);
  protected readonly carregando = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly editando = signal(false);
  protected readonly rascunho = signal('');
  protected readonly salvando = signal(false);
  protected readonly tocado = signal(false);

  protected readonly alterado = computed(
    () => this.editando() && this.rascunho() !== (this.resumo()?.resumo ?? ''),
  );
  protected readonly caracteres = computed(() => {
    const n = tamanhoEmCaracteres(this.rascunho());
    return `${n.toLocaleString('pt-BR')} de ${LIMITE_RESUMO.toLocaleString('pt-BR')} caracteres`;
  });
  // O backend faz strip e recusa vazio ou acima do limite (422).
  protected readonly erroCampo = computed(() => {
    if (!this.tocado()) return null;
    const n = tamanhoEmCaracteres(this.rascunho());
    if (!n) return 'Escreva o resumo, ou cancele e use Apagar para ficar sem.';
    if (n > LIMITE_RESUMO) return `O resumo pode ter até ${LIMITE_RESUMO.toLocaleString('pt-BR')} caracteres.`;
    return null;
  });

  private carga?: Subscription;
  private dialogo?: Subscription;
  // Como no perfil: a resposta de uma visita anterior não mexe no editor desta.
  private visita = 0;

  constructor() {
    effect(() => {
      this.id();
      untracked(() => {
        this.visita++;
        this.dialogo?.unsubscribe();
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
    this.resumo.set(null);
    this.carga = this.servico
      .resumo(conversaId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (r) => {
          this.resumo.set(r);
          this.carregando.set(false);
        },
        error: (e: unknown) => {
          this.carregando.set(false);
          this.erro.set(mensagemErro(e, 'Não foi possível carregar o resumo.'));
        },
      });
  }

  protected tentarDeNovo(): void {
    this.carregar();
    // O botão some durante a carga: o foco vai para o título do cartão.
    this.focar('#resumo-titulo');
  }

  protected editar(): void {
    this.rascunho.set(this.resumo()?.resumo ?? '');
    this.tocado.set(false);
    this.editando.set(true);
    this.focar('#resumo-texto');
  }

  protected cancelar(): void {
    this.editando.set(false);
    // O editor sumiu com o botão: o foco vai para o Editar (ou o Escrever resumo).
    this.focar('#resumo-editar', '#resumo-titulo');
  }

  protected salvar(): void {
    if (this.salvando()) return;
    this.tocado.set(true);
    if (this.erroCampo()) return;
    const conversaId = this.id();
    const visita = this.visita;
    this.salvando.set(true);
    this.servico.salvarResumo(conversaId, this.rascunho()).subscribe({
      next: (r) => {
        if (visita !== this.visita) {
          this.avisos.sucesso(this.naConversa(conversaId, 'Resumo salvo.'));
          return;
        }
        this.salvando.set(false);
        this.resumo.set(r);
        this.editando.set(false);
        this.avisos.sucesso('Resumo salvo.');
        this.focar('#resumo-editar', '#resumo-titulo');
      },
      error: (e: unknown) => {
        if (visita !== this.visita) {
          this.avisos.erro(e, 'Não foi possível salvar o resumo.', this.outraConversa(conversaId));
          return;
        }
        // Continua editando para não perder o texto digitado.
        this.salvando.set(false);
        this.avisos.erro(e, 'Não foi possível salvar o resumo. O texto continua no editor.');
        this.focar('#resumo-salvar');
      },
    });
  }

  protected apagar(): void {
    if (this.salvando()) return;
    const conversaId = this.id();
    const visita = this.visita;
    this.dialogo?.unsubscribe();
    this.dialogo = this.confirmacao
      .perguntar({
        titulo: 'Apagar resumo',
        mensagem:
          'O assistente deixa de lembrar do que foi dito antes das mensagens que ainda estão no contexto.\n\n' +
          'Nenhuma mensagem é apagada: elas continuam visíveis na aba Mensagens.',
        confirmar: 'Apagar resumo',
        perigo: true,
      })
      // Ao sair da tela com o diálogo aberto, ele sai junto.
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((ok) => {
        if (!ok || visita !== this.visita) return;
        this.salvando.set(true);
        this.servico.apagarResumo(conversaId).subscribe({
          next: () => {
            this.avisos.sucesso(this.naConversa(conversaId, 'Resumo apagado.'));
            if (visita !== this.visita) return;
            this.salvando.set(false);
            this.resumo.set({ resumo: '', atualizado_em: null });
            // O Apagar sumiu com o resumo: o foco vai para o Escrever resumo.
            this.focar('#resumo-editar', '#resumo-titulo');
          },
          error: (e: unknown) => {
            this.avisos.erro(e, 'Não foi possível apagar o resumo.', this.outraConversa(conversaId));
            if (visita !== this.visita) return;
            this.salvando.set(false);
            this.focar('#resumo-apagar', '#resumo-titulo');
          },
        });
      });
  }

  // O prefixo do aviso segue a conversa na tela (por id), não a visita: voltar para a mesma
  // conversa antes da resposta é estar lendo ela.
  private naConversa(conversaId: number, mensagem: string): string {
    const outra = this.outraConversa(conversaId);
    return outra ? `${outra}: ${mensagem}` : mensagem;
  }

  private outraConversa(conversaId: number): string | undefined {
    const mostrando = !this.destroyRef.destroyed && Object.is(conversaId, this.id());
    return mostrando ? undefined : this.servico.rotulo(conversaId);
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
