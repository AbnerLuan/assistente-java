import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  OnInit,
  afterNextRender,
  computed,
  effect,
  inject,
  signal,
} from '@angular/core';
import { DatePipe } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ClienteDoSuporte, LinhaAuditoria } from '../core/api';
import { StatusService } from '../core/status.service';
import { nomeDoCliente } from '../core/nome-do-cliente';
import { EquipeService } from '../equipe/equipe.service';
import { ComoFunciona } from '../shared/ajuda/como-funciona';
import { mensagemErro } from '../shared/erro';
import { UsuariosService } from '../usuarios/usuarios.service';
import {
  AuditoriaService,
  FiltroAuditoria,
  acaoDaAuditoria,
  alvoDaAuditoria,
  resultadoDaAuditoria,
} from './auditoria.service';

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

const FILTRO_VAZIO: FiltroAuditoria = { usuario: '', desde: '', ate: '' };

// Spec 23: a tag do resultado é verde só no 2xx; o texto ao lado diz o resultado (nunca só a cor).
export function tagDoResultado(status: number): 'concluido' | 'erro' {
  return status >= 200 && status < 300 ? 'concluido' : 'erro';
}

// Spec 13: só o administrador. Quem, quando, ação, alvo e resultado de cada escrita no painel.
@Component({
  selector: 'app-auditoria-page',
  imports: [DatePipe, ComoFunciona],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './auditoria.page.css',
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo">Auditoria</h1>
        <p class="otz-cabecalho-pagina__subtitulo">
          Cada alteração feita no painel: quem, quando, o que e como terminou.
        </p>
      </div>
    </header>

    <section class="otz-card">
      <app-como-funciona chave="auditoria.comoFunciona" />
    </section>

    <section class="otz-card" aria-label="Filtros">
      <!-- Sem FormsModule: o ngModel poria classes ng-* fora do design system -->
      <form
        class="otz-filtros auditoria__filtros"
        novalidate
        aria-label="Filtros da auditoria"
        (submit)="$event.preventDefault()"
      >
        @if (clientes().length) {
          <!-- Spec O, O6: só a equipe. Escolhido um cliente, a lista é a auditoria dele (a do próprio cliente), não a da instalação -->
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="auditoria-cliente">Cliente</label>
            <select class="otz-campo__controle" id="auditoria-cliente" name="cliente" data-filtro="cliente" (change)="mudarFiltro({ clienteId: clienteDe($event), usuario: '' })">
              <option value="" [selected]="!filtro().clienteId">Esta instalação</option>
              @for (c of clientes(); track c.id) {
                <option [value]="c.id" [selected]="filtro().clienteId === c.id">{{ nomeDoCliente(c) }}</option>
              }
            </select>
          </div>
        }
        <div class="otz-campo">
          <label class="otz-campo__rotulo" for="auditoria-usuario">Quem</label>
          <select
            class="otz-campo__controle"
            id="auditoria-usuario"
            name="usuario"
            [disabled]="!!filtro().clienteId"
            (change)="mudarFiltro({ usuario: valorDe($event) })"
          >
            <!-- [selected] em cada opção: as dos usuários chegam depois do valor -->
            <option value="" [selected]="filtro().usuario === ''">Todos</option>
            <option value="master" [selected]="filtro().usuario === 'master'">Administrador</option>
            @for (u of usuarios.lista(); track u.id) {
              <option [value]="'' + u.id" [selected]="filtro().usuario === '' + u.id">
                {{ u.nome }} ({{ u.login }})
              </option>
            }
          </select>
        </div>
        <div class="otz-campo">
          <label class="otz-campo__rotulo" for="auditoria-desde">De</label>
          <input
            class="otz-campo__controle"
            id="auditoria-desde"
            name="desde"
            type="date"
            [value]="filtro().desde"
            (input)="mudarFiltro({ desde: valorDe($event) })"
            (change)="mudarFiltro({ desde: valorDe($event) })"
          />
        </div>
        <div class="otz-campo">
          <label class="otz-campo__rotulo" for="auditoria-ate">Até</label>
          <input
            class="otz-campo__controle"
            id="auditoria-ate"
            name="ate"
            type="date"
            [value]="filtro().ate"
            (input)="mudarFiltro({ ate: valorDe($event) })"
            (change)="mudarFiltro({ ate: valorDe($event) })"
          />
        </div>
      </form>
    </section>

    <section class="otz-card" aria-labelledby="auditoria-titulo-resultado">
      <div class="otz-secao__cabecalho">
        <h2 class="otz-secao__titulo" id="auditoria-titulo-resultado" tabindex="-1">Alterações</h2>
        @if (linhas().length) {
          <div class="otz-secao__contadores">
            <span class="otz-tag otz-tag--neutra">Mais novas primeiro</span>
          </div>
        }
      </div>
      @if (carregando() && !linhas().length) {
        <div class="otz-estado" aria-busy="true">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
          <p class="otz-estado__titulo">Carregando a auditoria</p>
          <span class="otz-esqueleto otz-esqueleto--titulo"></span>
          <span class="otz-esqueleto"></span>
          <span class="otz-esqueleto"></span>
          <span class="otz-esqueleto otz-esqueleto--bloco"></span>
        </div>
      } @else if (erro(); as mensagem) {
        <div class="otz-estado" role="alert">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/generic-system-error.svg'" alt="" />
          <p class="otz-estado__titulo">Não conseguimos carregar a auditoria</p>
          <p class="otz-estado__texto">{{ mensagem }}</p>
          <button class="otz-botao otz-botao--secundario" type="button" (click)="tentarDeNovo()">
            Tentar de novo
          </button>
        </div>
      } @else if (!linhas().length) {
        <div class="otz-estado">
          @if (comFiltro()) {
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/search.svg'" alt="" />
            <p class="otz-estado__titulo">Nenhuma alteração registrada</p>
            <p class="otz-estado__texto">
              Não há alteração com esses filtros. Mude a pessoa ou o período.
            </p>
          } @else {
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
            <p class="otz-estado__titulo">Nenhuma alteração registrada</p>
            <p class="otz-estado__texto">Quando alguém alterar algo no painel, a alteração aparece aqui.</p>
          }
        </div>
      } @else {
        <div class="otz-tabela-rolagem auditoria__rolagem">
          <table class="otz-tabela otz-tabela--compacta" aria-labelledby="auditoria-titulo-resultado">
            <thead>
              <tr>
                <th scope="col">Quando</th>
                <th scope="col">Quem</th>
                <th scope="col">Ação</th>
                <th scope="col">Alvo</th>
                <th scope="col">Resultado</th>
              </tr>
            </thead>
            <tbody>
              @for (l of linhas(); track l.id) {
                <tr [attr.data-status]="l.status">
                  <td class="otz-num auditoria__sem-quebra">{{ l.criado_em | date: 'dd/MM/yyyy HH:mm:ss' }}</td>
                  <td class="auditoria__texto auditoria__quem">
                    @if (l.usuario_id === null) {
                      Administrador
                    } @else {
                      <code>{{ l.login }}</code>
                    }
                  </td>
                  <td class="auditoria__texto auditoria__acao">
                    @if (acaoCrua(l)) {
                      <code>{{ acao(l) }}</code>
                    } @else {
                      {{ acao(l) }}
                    }
                  </td>
                  <td class="auditoria__texto auditoria__alvo">
                    @if (alvo(l); as a) {
                      {{ a }}
                    } @else {
                      <em>nenhum</em>
                    }
                  </td>
                  <td>
                    <span class="auditoria__resultado" [attr.data-resultado]="tag(l.status)">
                      @if (tag(l.status) === 'concluido') {
                        <span class="otz-tag otz-tag--concluido otz-tag--pequena">
                          <i class="pi pi-check-circle" aria-hidden="true"></i>{{ resultado(l) }}
                        </span>
                      } @else {
                        <span class="otz-tag otz-tag--erro otz-tag--pequena">
                          <i class="pi pi-times-circle" aria-hidden="true"></i>{{ resultado(l) }}
                        </span>
                      }
                      <details data-detalhes-tecnicos>
                        <summary>Detalhes técnicos</summary>
                        <!-- Spec U5, U27: a rota fica aqui, não na frase da ação -->
                        <code>{{ l.status }}</code>
                        <code data-rota>{{ l.metodo }} {{ l.rota }}</code>
                      </details>
                    </span>
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </div>
        @if (erroMais(); as mensagem) {
          <div class="otz-mensagem otz-mensagem--erro auditoria__erro-mais" role="alert">
            <i class="pi pi-times-circle" aria-hidden="true"></i>
            <span class="auditoria__texto">{{ mensagem }}</span>
            <button
              class="otz-botao otz-botao--secundario"
              type="button"
              data-acao="tentar-mais"
              (click)="mais()"
            >
              Tentar de novo
            </button>
          </div>
        } @else if (proximo() !== null) {
          <div class="auditoria__mais">
            <button
              class="otz-botao otz-botao--secundario"
              type="button"
              data-acao="mais"
              [disabled]="carregando()"
              [attr.aria-busy]="carregando() ? 'true' : null"
              (click)="mais()"
            >
              <i class="pi" [class]="carregando() ? 'pi-spin pi-spinner' : 'pi-angle-down'" aria-hidden="true"></i
              >Mostrar mais antigas
            </button>
          </div>
        }
      }
    </section>
  `,
})
export class AuditoriaPage implements OnInit {
  private readonly servico = inject(AuditoriaService);
  private readonly statusService = inject(StatusService);
  private readonly equipe = inject(EquipeService);
  protected readonly usuarios = inject(UsuariosService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  protected readonly ilustracoes = ILUSTRACOES;
  protected readonly tag = tagDoResultado;
  protected readonly nomeDoCliente = nomeDoCliente;
  // Spec O, O6: os clientes para o filtro "por cliente" (vazia fora da equipe)
  protected readonly clientes = signal<ClienteDoSuporte[]>([]);

  // O que está nos campos; a busca usa o filtroAplicado, copiado no Filtrar.
  protected readonly filtro = signal<FiltroAuditoria>({ ...FILTRO_VAZIO });
  protected readonly filtroAplicado = signal<FiltroAuditoria>({ ...FILTRO_VAZIO });
  protected readonly linhas = signal<LinhaAuditoria[]>([]);
  protected readonly proximo = signal<number | null>(null);
  protected readonly carregando = signal(false);
  // Erro da primeira página (estado de erro) e da página seguinte (as linhas ficam).
  protected readonly erro = signal<string | null>(null);
  protected readonly erroMais = signal<string | null>(null);

  protected readonly comFiltro = computed(() => {
    const f = this.filtroAplicado();
    return !!(f.usuario || f.desde || f.ate || f.clienteId);
  });

  // Só a resposta da busca mais recente vale (troca de filtro com uma página a caminho).
  private busca = 0;

  ngOnInit(): void {
    this.usuarios.carregar();
    this.filtrar();
  }

  // Spec U5, U27: a lista de clientes (o filtro e os nomes das frases) carrega assim que o /api/status diz que o suporte está ligado, mesmo que ele chegue depois de abrir a tela
  private clientesPedidos = false;
  private readonly carregarClientes = effect(() => {
    if (this.statusService.status()?.recursos?.suporte !== true || this.clientesPedidos) return;
    this.clientesPedidos = true;
    this.equipe
      .clientesDoSuporte()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({ next: (lista) => this.clientes.set(Array.isArray(lista) ? lista : []), error: () => this.clientes.set([]) });
  });

  protected clienteDe(evento: Event): number | null {
    const id = Number(this.valorDe(evento));
    return Number.isSafeInteger(id) && id > 0 ? id : null;
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement | HTMLSelectElement).value ?? '';
  }

  protected mudarFiltro(parte: Partial<FiltroAuditoria>): void {
    const novo = { ...this.filtro(), ...parte };
    // O input e o change do mesmo valor não buscam duas vezes
    if (
      novo.usuario === this.filtro().usuario &&
      novo.desde === this.filtro().desde &&
      novo.ate === this.filtro().ate &&
      (novo.clienteId ?? null) === (this.filtro().clienteId ?? null)
    ) {
      return;
    }
    // Spec 40, D10: o filtro vale na hora, sem botão
    this.filtro.set(novo);
    this.filtrar();
  }

  protected filtrar(): void {
    this.filtroAplicado.set({ ...this.filtro() });
    this.linhas.set([]);
    this.proximo.set(null);
    this.buscar(null);
  }

  protected tentarDeNovo(): void {
    this.filtrar();
    // O botão some com o carregando: o foco vai para o título da região.
    this.focar('#auditoria-titulo-resultado');
  }

  // A página seguinte da busca exibida (o mesmo antes_de também no Tentar de novo do erro).
  protected mais(): void {
    const antesDe = this.proximo();
    if (antesDe === null || this.carregando()) return;
    const tinhaErro = this.erroMais() !== null;
    this.buscar(antesDe);
    if (tinhaErro) this.focar('#auditoria-titulo-resultado');
  }

  private buscar(antesDe: number | null): void {
    const busca = ++this.busca;
    this.carregando.set(true);
    this.erro.set(null);
    this.erroMais.set(null);
    this.servico
      .pagina(this.filtroAplicado(), antesDe)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (p) => {
          if (busca !== this.busca) return;
          this.linhas.update((l) => [...l, ...(Array.isArray(p?.itens) ? p.itens : [])]);
          const proximo = typeof p?.proximo === 'number' ? p.proximo : null;
          this.proximo.set(proximo);
          this.carregando.set(false);
          // O botão desabilitado durante a carga perdeu o foco; na última página ele some.
          if (antesDe !== null) {
            this.focar(proximo === null ? '#auditoria-titulo-resultado' : '[data-acao="mais"]');
          }
        },
        error: (e: unknown) => {
          if (busca !== this.busca) return;
          const mensagem = mensagemErro(e, 'Não foi possível carregar a auditoria.');
          if (antesDe === null) this.erro.set(mensagem);
          else this.erroMais.set(mensagem);
          this.carregando.set(false);
          if (antesDe !== null) this.focar('[data-acao="tentar-mais"]');
        },
      });
  }

  // Spec U5, U27: o nome do cliente sai da lista que o filtro já carrega (só a equipe a tem)
  private readonly nomePorId = (id: number): string | null => {
    const c = this.clientes().find((x) => x.id === id);
    return c ? nomeDoCliente(c) : null;
  };

  protected acao(l: LinhaAuditoria): string {
    return acaoDaAuditoria(l, this.nomePorId);
  }

  // Sem frase no mapa, a ação aparece como veio (MÉTODO /rota).
  protected acaoCrua(l: LinhaAuditoria): boolean {
    return acaoDaAuditoria(l, this.nomePorId) === `${l.metodo} ${l.rota}`;
  }

  protected alvo(l: LinhaAuditoria): string {
    return alvoDaAuditoria(l.alvo);
  }

  protected resultado(l: LinhaAuditoria): string {
    return resultadoDaAuditoria(l.status);
  }

  private focar(seletor: string): void {
    if (this.destroyRef.destroyed) return;
    afterNextRender(
      { write: () => this.host.nativeElement.querySelector<HTMLElement>(seletor)?.focus() },
      { injector: this.injector },
    );
  }
}
