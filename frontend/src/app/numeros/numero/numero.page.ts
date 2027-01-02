import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  computed,
  effect,
  inject,
  input,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink, RouterOutlet } from '@angular/router';
import { filter, interval, map } from 'rxjs';
import { idDaRota } from '../../conversas/conversas.service';
import { EuService } from '../../core/eu.service';
import { NumerosService, rotuloDaConexao } from '../numeros.service';
import { NumeroContexto, MODO_CURTO, RAIZ_DO_NUMERO } from './numero-contexto';
import { respondeDeVerdade, textoDoMotivo } from './motivo-ia';

const ILUSTRACOES = 'otz/ilustracoes';
const INTERVALO_NUMERO_MS = 15_000;

export type AbaNumero =
  | 'resumo'
  | 'conexao'
  | 'quem-responde'
  | 'limites'
  | 'horario'
  | 'equipe'
  | 'contatos'
  | 'comandos';

// O caminho de cada aba (Resumo é a rota vazia de /numeros/:id).
const ABAS: { aba: AbaNumero; rotulo: string }[] = [
  { aba: 'resumo', rotulo: 'Resumo' },
  { aba: 'conexao', rotulo: 'Conexão' },
  { aba: 'quem-responde', rotulo: 'Quem responde' },
  { aba: 'limites', rotulo: 'Limites e passagem' },
  { aba: 'horario', rotulo: 'Horário' },
  { aba: 'equipe', rotulo: 'Equipe' },
  { aba: 'contatos', rotulo: 'Contatos' },
  { aba: 'comandos', rotulo: 'Comandos' },
];

// Spec 38, D7: a página de um número. O cabeçalho responde se a IA está respondendo ali e por quê; as abas
// (cada uma com URL própria) são as filhas da rota.
@Component({
  selector: 'app-numero-page',
  imports: [RouterOutlet, RouterLink],
  providers: [NumeroContexto],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './numero.page.css',
  template: `
    @if (!naInstalacao) {
      <a class="cliente-voltar" [routerLink]="listaDosNumeros"><i class="pi pi-arrow-left" aria-hidden="true"></i>Todos os números</a>
    }
    <header class="otz-cabecalho-pagina">
      <div class="numero__titulos">
        <h1 class="otz-cabecalho-pagina__titulo numero__titulo" id="numero-titulo" tabindex="-1">
          {{ ctx.idInvalido() ? 'Número' : ctx.apelido() }}
        </h1>
        @if (frase(); as f) {
          <p class="otz-cabecalho-pagina__subtitulo" data-frase-estado>{{ f }}</p>
        }
      </div>
      <div class="otz-cabecalho-pagina__acoes">
        @if (numeros.lista().length > 1 && !ctx.idInvalido()) {
          <div class="otz-campo numero__seletor">
            <label class="otz-campo__rotulo" for="numero-seletor">Trocar de número</label>
            <select class="otz-campo__controle" id="numero-seletor" (change)="trocar($any($event.target).value, $event)">
              @for (n of numeros.lista(); track n.id) {
                <option [value]="'' + n.id" [selected]="n.id === ctx.numeroId()">{{ n.apelido }}</option>
              }
            </select>
          </div>
        }
        @if (naInstalacao) {
          <a class="otz-botao otz-botao--secundario" [routerLink]="listaDosNumeros">
            <i class="pi pi-arrow-left" aria-hidden="true"></i>Todos os números
          </a>
        }
      </div>
    </header>

    @if (ctx.idInvalido() || ctx.erro()) {
      <section class="otz-card" aria-label="Número">
        <div class="otz-estado" role="alert">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/generic-system-error.svg'" alt="" />
          <p class="otz-estado__titulo">Não conseguimos carregar o número</p>
          <p class="otz-estado__texto">{{ ctx.erro() }}</p>
          @if (ctx.idInvalido()) {
            <!-- No portal o link "Todos os números", no topo, já é o caminho de volta -->
            @if (naInstalacao) {
              <a class="otz-botao otz-botao--secundario" [routerLink]="listaDosNumeros">
                <i class="pi pi-arrow-left" aria-hidden="true"></i>Voltar à lista
              </a>
            }
          } @else {
            <button class="otz-botao otz-botao--secundario" type="button" (click)="ctx.carregar()">Tentar de novo</button>
          }
        </div>
      </section>
    } @else {
      @if (ctx.motivo(); as motivo) {
        <section class="otz-card numero__resposta" aria-label="A IA está respondendo?" data-resposta-ia>
          <p class="numero__pergunta">A IA está respondendo neste número?</p>
          <p class="numero__motivo" [class.numero__motivo--sim]="responde()" data-motivo-ia>
            <i class="pi" [class]="responde() ? 'pi-check-circle' : 'pi-minus-circle'" aria-hidden="true"></i>
            {{ textoMotivo(motivo) }}
          </p>
          <p class="numero__nota">Conversas silenciadas ou com a equipe não recebem resposta da IA</p>
        </section>
      }

      @if (ctx.semHorarioNoModo()) {
        <div id="config-modo-sem-horario" class="otz-mensagem otz-mensagem--alerta" role="status">
          <i class="pi pi-exclamation-triangle" aria-hidden="true"></i>
          <span>
            Sem horário cadastrado: a IA responde a qualquer hora.
            <a [routerLink]="[raiz, ctx.numeroId(), 'horario']" data-ir-horario>Configure o horário comercial</a>
          </span>
        </div>
      }
      @if (ctx.semGrupoNoModo()) {
        <div id="config-modo-sem-grupo" class="otz-mensagem otz-mensagem--alerta" role="status">
          <i class="pi pi-exclamation-triangle" aria-hidden="true"></i>
          <span>
            Sem grupo interno: as transferências só aparecem no painel.
            <a [routerLink]="[raiz, ctx.numeroId(), 'equipe']" data-ir-equipe>Escolha o grupo da equipe</a>
          </span>
        </div>
      }

      @if (naInstalacao) {
      <nav class="numero__atalhos" aria-label="Atalhos deste número">
        @if (ctx.podeVerConversas()) {
          <a class="otz-botao otz-botao--secundario" routerLink="/atendimento" [queryParams]="{ numero: ctx.numeroId() }" data-atalho="conversas">
            <i class="pi pi-headphones" aria-hidden="true"></i>Conversas
          </a>
        }
        @if (ctx.podeVerFila()) {
          <a class="otz-botao otz-botao--secundario" routerLink="/atendimento/aguardando" [queryParams]="{ numero: ctx.numeroId() }" data-atalho="aguardando">
            <i class="pi pi-clock" aria-hidden="true"></i>Aguardando
          </a>
        }
        @if (ctx.podeVerSombra()) {
          <a class="otz-botao otz-botao--secundario" routerLink="/atendimento/sombra" [queryParams]="{ numero: ctx.numeroId() }" data-atalho="sugestoes">
            <i class="pi pi-eye" aria-hidden="true"></i>Sugestões da IA
          </a>
        }
        @if (ctx.podeVerEnvios()) {
          <a class="otz-botao otz-botao--secundario" routerLink="/atendimento/envios" [queryParams]="{ numero: ctx.numeroId() }" data-atalho="envios">
            <i class="pi pi-send" aria-hidden="true"></i>Envios
          </a>
        }
      </nav>
      }

      <div class="otz-abas" role="tablist" aria-label="Abas do número" (keydown)="teclaNasAbas($event)">
        @for (a of abasVisiveis(); track a.aba) {
          <button
            class="otz-abas__aba"
            role="tab"
            type="button"
            [id]="'numero-aba-' + a.aba"
            [attr.data-aba]="a.aba"
            [attr.aria-selected]="abaAtiva() === a.aba"
            [attr.tabindex]="abaAtiva() === a.aba ? 0 : -1"
            [attr.aria-controls]="abaAtiva() === a.aba ? 'numero-painel' : null"
            (click)="irPara(a.aba)"
          >
            {{ a.rotulo }}
          </button>
        }
      </div>

      <div
        class="numero__painel"
        role="tabpanel"
        id="numero-painel"
        [attr.aria-labelledby]="abaVisivelAtiva() ? 'numero-aba-' + abaVisivelAtiva() : null"
      >
        @if (ctx.carregando()) {
          <p class="numero__nota" aria-busy="true">Carregando a configuração…</p>
        }
        <router-outlet />
      </div>
    }
  `,
})
export class NumeroPage {
  protected readonly ctx = inject(NumeroContexto);
  protected readonly numeros = inject(NumerosService);
  private readonly euService = inject(EuService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly elemento = inject<ElementRef<HTMLElement>>(ElementRef);
  // Spec O, O3: a página serve a lista de Números (a instalação) e a ficha do cliente (o "ver como"): a raiz das URLs muda, e os atalhos para as telas da equipe só existem na primeira
  protected readonly raiz = inject(RAIZ_DO_NUMERO);
  protected readonly naInstalacao = this.raiz === '/numeros';
  protected readonly listaDosNumeros = this.naInstalacao ? '/numeros' : '/cliente/whatsapp';
  private readonly posicaoDaAba = this.raiz.split('/').filter(Boolean).length + 1;

  // Parâmetro :numeroId da rota.
  readonly numeroId = input.required<number, unknown>({ transform: idDaRota });

  protected readonly ilustracoes = ILUSTRACOES;

  // A aba ativa é o último segmento da URL depois do id (nenhum = Resumo).
  private readonly url = toSignal(
    this.router.events.pipe(
      filter((e) => e instanceof NavigationEnd),
      map(() => this.router.url),
    ),
    { initialValue: this.router.url },
  );
  protected readonly abaAtiva = computed<AbaNumero | null>(() => {
    const segmentos = this.router.parseUrl(this.url()).root.children['primary']?.segments ?? [];
    const depois = segmentos[this.posicaoDaAba]?.path;
    if (depois === undefined) return 'resumo';
    return ABAS.find((a) => a.aba === depois)?.aba ?? null;
  });

  // O painel só se liga à aba que tem botão: numa aba que não vale, até o efeito voltar ao Resumo.
  protected readonly abaVisivelAtiva = computed(() => {
    const aba = this.abaAtiva();
    return this.abasVisiveis().some((a) => a.aba === aba) ? aba : null;
  });

  // Cada aba aparece conforme o papel do número e as permissões (a função de ver da API dela).
  protected readonly abasVisiveis = computed(() =>
    ABAS.filter(({ aba }) => {
      const config = this.ctx.podeVerConfig();
      const comandos = this.ctx.comandos();
      switch (aba) {
        case 'resumo':
          return true;
        case 'conexao':
          return this.euService.pode('numeros');
        case 'quem-responde':
          return config;
        case 'limites':
        case 'horario':
        case 'equipe':
          return config && !comandos;
        case 'contatos':
          return this.ctx.podeVerBloqueios() || config;
        case 'comandos':
          return config && comandos;
      }
    }),
  );

  protected readonly responde = computed(() => {
    const m = this.ctx.motivo();
    return m !== null && respondeDeVerdade(m);
  });

  // "Conectado · IA primeiro · fora do horário agora · 2 aguardando"
  protected readonly frase = computed(() => {
    const partes: string[] = [];
    const n = this.ctx.numero();
    if (n) partes.push(rotuloDaConexao(n));
    if (n && !n.ativo) partes.push('Desativado');
    const c = this.ctx.config();
    if (c) partes.push(c.papel === 'comandos' ? 'Número de comandos' : MODO_CURTO[c.modo]);
    const r = this.ctx.resumo();
    if (r && c?.papel !== 'comandos') {
      if (r.horario === 'dentro') partes.push('dentro do horário agora');
      else if (r.horario === 'fora') partes.push('fora do horário agora');
      else partes.push('sem horário cadastrado');
    }
    if (r) partes.push(r.aguardando === 1 ? '1 aguardando' : `${r.aguardando} aguardando`);
    return partes.join(' · ');
  });

  protected textoMotivo(motivo: Parameters<typeof textoDoMotivo>[0]): string {
    return textoDoMotivo(motivo, this.ctx.config()?.carencia_s, this.ctx.resumo()?.frase);
  }

  constructor() {
    effect(() => {
      const id = this.numeroId();
      untracked(() => this.ctx.abrir(id));
    });
    // A lista de Números dá o apelido e a conexão; só com a função de ver Números.
    if (this.numeros.lista().length === 0 && this.podeVerNumeros()) this.numeros.carregar(true);
    // Aba que não vale para o papel ou a permissão (troca de número, URL direta): volta ao Resumo.
    effect(() => {
      const pronto = this.ctx.config() !== null || !this.ctx.podeVerConfig();
      const aba = this.abaAtiva();
      const validas = this.abasVisiveis();
      const id = this.ctx.numeroId();
      if (!pronto || aba === null || aba === 'resumo' || !Number.isSafeInteger(id)) return;
      if (!validas.some((a) => a.aba === aba)) untracked(() => void this.router.navigate([this.raiz, id], { replaceUrl: true }));
    });
    interval(INTERVALO_NUMERO_MS)
      .pipe(takeUntilDestroyed())
      .subscribe(() => {
        if (this.podeVerNumeros()) this.numeros.carregar(true);
        this.ctx.recarregarResumo();
      });
  }

  private podeVerNumeros(): boolean {
    return this.euService.pode('numeros');
  }

  protected irPara(aba: AbaNumero): void {
    if (aba === this.abaAtiva()) return;
    const destino = aba === 'resumo' ? [this.raiz, this.ctx.numeroId()] : [this.raiz, this.ctx.numeroId(), aba];
    void this.router.navigate(destino).then((navegou) => {
      // O guard de alterações não salvas pode ter segurado a troca: o foco volta para a aba que ficou.
      if (!navegou && !this.destroyRef.destroyed) this.focarAba(this.abaAtiva());
    });
  }

  // Trocar de número mantém a aba; o guard da aba pergunta antes se há alteração pendente.
  protected trocar(valor: string, evento: Event): void {
    const id = Number(valor);
    if (!Number.isSafeInteger(id) || id === this.ctx.numeroId()) return;
    const aba = this.abaAtiva();
    const destino = !aba || aba === 'resumo' ? [this.raiz, id] : [this.raiz, id, aba];
    const seletor = evento.target as HTMLSelectElement;
    void this.router.navigate(destino).then((navegou) => {
      if (!navegou) seletor.value = String(this.ctx.numeroId());
    });
  }

  // Setas, Home e End trocam de aba e levam o foco à aba nova (padrão de abas do WAI-ARIA).
  protected teclaNasAbas(evento: KeyboardEvent): void {
    const abas = this.abasVisiveis();
    if (!abas.length) return;
    const atual = Math.max(0, abas.findIndex((a) => a.aba === this.abaAtiva()));
    let nova: number;
    if (evento.key === 'ArrowRight') nova = (atual + 1) % abas.length;
    else if (evento.key === 'ArrowLeft') nova = (atual - 1 + abas.length) % abas.length;
    else if (evento.key === 'Home') nova = 0;
    else if (evento.key === 'End') nova = abas.length - 1;
    else return;
    evento.preventDefault();
    this.focarAba(abas[nova].aba);
    this.irPara(abas[nova].aba);
  }

  private focarAba(aba: AbaNumero | null): void {
    if (!aba) return;
    this.elemento.nativeElement.querySelector<HTMLElement>(`#numero-aba-${aba}`)?.focus();
  }
}
