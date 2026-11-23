import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, NavigationEnd, Router, RouterLink, RouterOutlet } from '@angular/router';
import { Subscription, filter, map } from 'rxjs';
import { Conversa } from '../../core/api';
import { ConversasService, idDaRota } from '../conversas.service';
import { nomeDoChat } from '../../shared/telefone';
import { ComoFunciona } from '../../shared/ajuda/como-funciona';

type AbaMemoria = 'mensagens' | 'fatos' | 'perfil' | 'resumo';

const ABAS: { caminho: AbaMemoria; rotulo: string }[] = [
  { caminho: 'mensagens', rotulo: 'Mensagens' },
  { caminho: 'fatos', rotulo: 'Fatos' },
  { caminho: 'perfil', rotulo: 'Sobre a pessoa' },
  { caminho: 'resumo', rotulo: 'Resumo' },
];

// Spec 24b: design system. As abas são um tablist (como na Documentação) que navega pelo Router: a
// aba ativa continua na URL e o guard de saída de Perfil e Resumo vale ao trocar de aba.
// Limpar o contexto fica só no detalhe da conversa: um ponto de acesso para a mesma ação.
@Component({
  selector: 'app-memoria-page',
  imports: [RouterOutlet, RouterLink, ComoFunciona],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './memoria.page.css',
  template: `
    <header class="otz-cabecalho-pagina">
      <div class="memoria__cabecalho-texto">
        <h2 class="otz-cabecalho-pagina__titulo memoria__titulo" id="titulo-memoria" tabindex="-1">
          Memória ·
          {{ titulo() }}
        </h2>
        <p class="otz-cabecalho-pagina__subtitulo">
          O que fica guardado desta conversa: mensagens, fatos, o que se sabe sobre a pessoa e o resumo.
        </p>
      </div>
      <div class="otz-cabecalho-pagina__acoes">
        <a class="otz-botao otz-botao--secundario" [routerLink]="['/conversas', id()]">
          <i class="pi pi-arrow-left" aria-hidden="true"></i>Voltar para a conversa
        </a>
      </div>
    </header>

    <div
      class="otz-abas"
      role="tablist"
      aria-label="Abas da memória"
      (keydown)="teclaNasAbas($event)"
    >
      @for (aba of abas; track aba.caminho) {
        <button
          class="otz-abas__aba"
          role="tab"
          type="button"
          [id]="'memoria-aba-' + aba.caminho"
          [attr.data-aba]="aba.caminho"
          [attr.aria-selected]="abaAtiva() === aba.caminho"
          [attr.tabindex]="abaAtiva() === aba.caminho ? 0 : -1"
          [attr.aria-controls]="abaAtiva() === aba.caminho ? 'memoria-painel' : null"
          (click)="irPara(aba.caminho)"
        >
          {{ aba.rotulo }}
        </button>
      }
    </div>

    <app-como-funciona chave="conversas.memoria" />

    <div
      class="memoria__painel"
      role="tabpanel"
      id="memoria-painel"
      [attr.aria-labelledby]="abaAtiva() ? 'memoria-aba-' + abaAtiva() : null"
    >
      <router-outlet />
    </div>
  `,
})
export class MemoriaPage {
  private readonly servico = inject(ConversasService);
  private readonly router = inject(Router);
  private readonly rota = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);
  private readonly elemento = inject<ElementRef<HTMLElement>>(ElementRef);

  // Parâmetro :id da rota (conversa.id); nas abas, herdado da rota pai.
  readonly id = input.required<number, unknown>({ transform: idDaRota });

  protected readonly conversa = signal<Conversa | null>(null);
  protected readonly abas = ABAS;
  // Spec 40, D2: apelido, telefone ou "Grupo"; o jid cru não aparece na Memória
  protected readonly titulo = computed(() => {
    const c = this.conversa();
    if (c) return nomeDoChat(c.jid, c.apelido);
    return this.id() ? 'conversa ' + this.id() : 'conversa não encontrada';
  });

  // A aba ativa é o último segmento da URL (mensagens, fatos, perfil ou resumo).
  private readonly url = toSignal(
    this.router.events.pipe(
      filter((e) => e instanceof NavigationEnd),
      map(() => this.router.url),
    ),
    { initialValue: this.router.url },
  );
  protected readonly abaAtiva = computed<AbaMemoria | null>(() => {
    const segmentos = this.router.parseUrl(this.url()).root.children['primary']?.segments ?? [];
    const ultimo = segmentos.at(-1)?.path;
    return ABAS.find((a) => a.caminho === ultimo)?.caminho ?? null;
  });

  private carga?: Subscription;

  constructor() {
    // Só para o título: se falhar, o id já identifica a conversa. Ao trocar de conversa, a
    // carga da anterior é cancelada para o título dela não aparecer na nova.
    effect(() => {
      const conversaId = this.id();
      untracked(() => {
        this.carga?.unsubscribe();
        this.conversa.set(null);
        this.carga = this.servico
          .obter(conversaId)
          .pipe(takeUntilDestroyed(this.destroyRef))
          .subscribe({
            next: (c) => {
              if (Object.is(conversaId, this.id())) this.conversa.set(c);
            },
            error: () => undefined,
          });
      });
    });
  }

  protected irPara(aba: AbaMemoria): void {
    if (aba === this.abaAtiva()) return;
    void this.router.navigate([aba], { relativeTo: this.rota }).then((navegou) => {
      // O guard de Perfil ou Resumo pode ter segurado a troca: o foco volta para a aba que ficou.
      if (!navegou && !this.destroyRef.destroyed) this.focarAba(this.abaAtiva());
    });
  }

  // Setas, Home e End trocam de aba e levam o foco à aba nova (padrão de abas do WAI-ARIA).
  protected teclaNasAbas(evento: KeyboardEvent): void {
    const atual = Math.max(0, ABAS.findIndex((a) => a.caminho === this.abaAtiva()));
    let nova: number;
    if (evento.key === 'ArrowRight') nova = (atual + 1) % ABAS.length;
    else if (evento.key === 'ArrowLeft') nova = (atual - 1 + ABAS.length) % ABAS.length;
    else if (evento.key === 'Home') nova = 0;
    else if (evento.key === 'End') nova = ABAS.length - 1;
    else return;
    evento.preventDefault();
    const aba = ABAS[nova].caminho;
    this.focarAba(aba);
    this.irPara(aba);
  }

  private focarAba(aba: AbaMemoria | null): void {
    if (!aba) return;
    this.elemento.nativeElement.querySelector<HTMLElement>(`#memoria-aba-${aba}`)?.focus();
  }
}
