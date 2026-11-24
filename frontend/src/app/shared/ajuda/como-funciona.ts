import { ChangeDetectionStrategy, Component, computed, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { NgIcon, provideIcons } from '@ng-icons/core';
import { lucideChevronRight } from '@ng-icons/lucide';
import { lerPerfilDaAjuda, visivelNoPerfil } from './perfil-da-ajuda';
import { EntradaComoFunciona as Entrada, ancoraDoTitulo, entradaAjuda, textoDe } from './textos';

const PREFIXO_MEMORIA = 'assistente.ajuda.';

let proximoId = 0;

// localStorage pode não existir ou recusar (modo privado, cota, bloqueio do navegador): aí o bloco
// funciona igual, só não lembra.
function lerAberto(chave: string): boolean {
  try {
    return globalThis.localStorage?.getItem(PREFIXO_MEMORIA + chave) === 'aberto';
  } catch {
    return false;
  }
}

function gravarAberto(chave: string, aberto: boolean): void {
  try {
    if (aberto) globalThis.localStorage?.setItem(PREFIXO_MEMORIA + chave, 'aberto');
    else globalThis.localStorage?.removeItem(PREFIXO_MEMORIA + chave);
  } catch {
    // sem localStorage: não lembra
  }
}

// Nível 3 da ajuda (spec 11): bloco recolhível "Como funciona", fechado por padrão. Lembra
// aberto/fechado no localStorage pela chave do bloco (que já diz a tela). O botão é nativo:
// Enter e Espaço abrem e fecham.
@Component({
  selector: 'app-como-funciona',
  imports: [RouterLink, NgIcon],
  providers: [provideIcons({ lucideChevronRight })],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'block', '[attr.data-como-funciona]': 'chave()', '[hidden]': '!entrada()' },
  template: `
    @if (entrada(); as e) {
      <section class="rounded-lg border border-line bg-surface" [attr.aria-labelledby]="idBotao">
        <div class="text-sm font-medium">
          <button
            type="button"
            class="flex w-full items-center gap-2 rounded-lg px-4 py-2 text-left hover:bg-canvas"
            [id]="idBotao"
            [attr.aria-expanded]="aberto()"
            [attr.aria-controls]="idCorpo"
            (click)="alternar()"
          >
            <ng-icon
              name="lucideChevronRight"
              size="16"
              class="shrink-0 text-muted-foreground motion-safe:transition-transform"
              [class.rotate-90]="aberto()"
              aria-hidden="true"
            />
            Como funciona: {{ e.titulo }}
          </button>
        </div>
        <div [id]="idCorpo" class="flex flex-col gap-2 px-4 pb-4 pl-10" [hidden]="!aberto()">
          <!-- O conteúdo só existe aberto: fechado, nada dele entra na página nem no leitor de tela. -->
          @if (aberto()) {
            @for (f of frases(); track $index) {
              <p>{{ f }}</p>
            }
            @if (linhas().length) {
              <table class="w-full border-collapse text-left">
                <thead>
                  <tr class="border-b border-line text-xs text-muted-foreground">
                    <th scope="col" class="py-1.5 pr-3 font-medium">{{ e.tabela!.colunas[0] }}</th>
                    <th scope="col" class="py-1.5 font-medium">{{ e.tabela!.colunas[1] }}</th>
                  </tr>
                </thead>
                <tbody>
                  @for (l of linhas(); track l[0]) {
                    <tr class="border-b border-line align-top">
                      <th scope="row" class="py-1.5 pr-3 font-medium whitespace-nowrap">{{ l[0] }}</th>
                      <td class="py-1.5">{{ l[1] }}</td>
                    </tr>
                  }
                </tbody>
              </table>
            }
            @if (secaoDocs(); as titulo) {
              <p>
                <a class="underline" routerLink="/docs" [fragment]="ancora(titulo)">Ver na documentação</a>
              </p>
            }
          }
        </div>
      </section>
    }
  `,
})
export class ComoFunciona {
  readonly chave = input.required<string>();

  protected readonly idBotao = `como-funciona-${++proximoId}`;
  protected readonly idCorpo = `${this.idBotao}-corpo`;
  private readonly alternado = signal<{ chave: string; aberto: boolean } | null>(null);
  private readonly perfil = lerPerfilDaAjuda();

  protected readonly entrada = computed(() => {
    const entrada = entradaAjuda(this.chave());
    if (entrada && entrada.nivel !== 'como-funciona') {
      console.error(`Ajuda: "${this.chave()}" não é um bloco "Como funciona"`);
      return null;
    }
    return visivelNoPerfil(entrada, this.perfil) ? (entrada as Entrada) : null;
  });
  protected readonly aberto = computed(() => {
    const alternado = this.alternado();
    return alternado?.chave === this.chave() ? alternado.aberto : lerAberto(this.chave());
  });
  protected readonly frases = computed(() => (this.entrada()?.frases ?? []).map(textoDe));
  protected readonly linhas = computed(() =>
    (this.entrada()?.tabela?.linhas ?? []).map(([rotulo, texto]) => [rotulo, textoDe(texto)] as const),
  );
  // O link só aparece quando o guia do perfil atual tem a seção.
  protected readonly secaoDocs = computed(() => {
    const docs = this.entrada()?.docs;
    if (!docs) return null;
    const perfil = this.perfil();
    return perfil ? (docs[perfil] ?? null) : null;
  });
  protected readonly ancora = ancoraDoTitulo;

  protected alternar(): void {
    const aberto = !this.aberto();
    gravarAberto(this.chave(), aberto);
    this.alternado.set({ chave: this.chave(), aberto });
  }
}
