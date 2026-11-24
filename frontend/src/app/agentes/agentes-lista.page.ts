import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  OnInit,
  afterNextRender,
  computed,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { Agente, Opcoes } from '../core/api';
import { EuService } from '../core/eu.service';
import { AgentesService } from './agentes.service';

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

// Spec 24a: design system. O editor abre na coluna de detalhe (rotas filhas).
// TODO(design-system): mestre-detalhe (docs/pendencias.md, seção 10).
@Component({
  selector: 'app-agentes-lista-page',
  imports: [RouterLink, RouterLinkActive, RouterOutlet],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './agentes-lista.page.css',
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo">Agentes</h1>
        <p class="otz-cabecalho-pagina__subtitulo">
          Cada agente é uma personalidade do assistente: instruções, modelo e ferramentas. Escolha um
          na lista para editar.
        </p>
      </div>
      @if (podeEditar()) {
        <div class="otz-cabecalho-pagina__acoes">
          <a
            class="otz-botao"
            id="agentes-novo"
            routerLink="/agentes/novo"
            [state]="{ focarTitulo: true }"
          >
            <i class="pi pi-plus" aria-hidden="true"></i>Novo agente
          </a>
        </div>
      }
    </header>

    <div
      class="otz-grade agentes__grade"
      [class.agentes__grade--com-detalhe]="comDetalhe()"
      [class.agentes__grade--so-lista]="!comDetalhe() && !listaNormal()"
    >
      <section class="otz-card agentes__lista" aria-labelledby="agentes-titulo-lista">
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="agentes-titulo-lista" tabindex="-1">Lista de agentes</h2>
          @if (servico.lista().length) {
            <div class="otz-secao__contadores">
              <span class="otz-tag otz-tag--neutra">{{ contagem() }}</span>
            </div>
          }
        </div>

        @if (servico.lista().length > 1 || busca()) {
          <div class="otz-filtros agentes__filtros">
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="agentes-busca">Buscar agente por nome</label>
              <input
                class="otz-campo__controle"
                id="agentes-busca"
                type="search"
                placeholder="Digite o nome"
                autocomplete="off"
                [value]="busca()"
                (input)="busca.set(valorDe($event))"
              />
            </div>
          </div>
        }

        @if (servico.carregando() && !servico.lista().length) {
          <div class="otz-estado" aria-busy="true">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
            <p class="otz-estado__titulo">Carregando agentes</p>
            <span class="otz-esqueleto otz-esqueleto--titulo"></span>
            <span class="otz-esqueleto"></span>
            <span class="otz-esqueleto"></span>
            <span class="otz-esqueleto otz-esqueleto--bloco"></span>
          </div>
        } @else if (servico.erro(); as mensagem) {
          <div class="otz-estado" role="alert">
            <img
              class="otz-estado__ilustracao"
              [src]="ilustracoes + '/generic-system-error.svg'"
              alt=""
            />
            <p class="otz-estado__titulo">Não conseguimos carregar os agentes</p>
            <p class="otz-estado__texto">{{ mensagem }}</p>
            <button class="otz-botao otz-botao--secundario" type="button" (click)="tentarDeNovo()">
              Tentar de novo
            </button>
          </div>
        } @else if (!servico.lista().length) {
          <div class="otz-estado">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
            <p class="otz-estado__titulo">Nenhum agente ainda</p>
            <p class="otz-estado__texto">Crie o primeiro agente para atender uma conversa.</p>
            @if (podeEditar()) {
              <a class="otz-botao" routerLink="/agentes/novo" [state]="{ focarTitulo: true }">
                <i class="pi pi-plus" aria-hidden="true"></i>Novo agente
              </a>
            }
          </div>
        } @else if (!filtrados().length) {
          <div class="otz-estado">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/search.svg'" alt="" />
            <p class="otz-estado__titulo">Nenhum agente encontrado</p>
            <p class="otz-estado__texto">
              Nenhum agente com "{{ busca().trim() }}" no nome. Apague a busca para ver todos.
            </p>
            <button class="otz-botao otz-botao--secundario" type="button" (click)="limparBusca()">
              Limpar busca
            </button>
          </div>
        } @else {
          <div class="otz-tabela-rolagem agentes__rolagem">
            <table class="otz-tabela otz-tabela--compacta" aria-labelledby="agentes-titulo-lista">
              <thead>
                <tr>
                  <th scope="col">Nome</th>
                  <th scope="col">Modelo</th>
                  <th scope="col">Situação</th>
                </tr>
              </thead>
              <tbody>
                @for (a of filtrados(); track a.id) {
                  <tr [attr.data-agente]="a.id">
                    <td class="agentes__celula-nome">
                      <a
                        class="agentes__nome"
                        [routerLink]="['/agentes', a.id]"
                        routerLinkActive="agentes__nome--atual"
                        ariaCurrentWhenActive="page"
                        [state]="{ focarTitulo: true }"
                        >{{ a.nome }}</a
                      >
                    </td>
                    <td class="agentes__celula-modelo">
                      @if (modeloConhecido(a)) {
                        {{ nomeModelo(a) }}
                      } @else {
                        <code class="agentes__token">{{ a.modelo }}</code>
                      }
                    </td>
                    <td>
                      @if (a.ativo) {
                        <span class="otz-tag otz-tag--concluido otz-tag--pequena" data-ativo="true">
                          <i class="pi pi-check-circle" aria-hidden="true"></i>Ativo
                        </span>
                      } @else {
                        <span class="otz-tag otz-tag--neutra otz-tag--pequena" data-ativo="false">
                          <i class="pi pi-ban" aria-hidden="true"></i>Inativo
                        </span>
                      }
                    </td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        }
      </section>

      <div class="agentes__detalhe">
        <router-outlet (activate)="comDetalhe.set(true)" (deactivate)="comDetalhe.set(false)" />
        @if (!comDetalhe() && listaNormal()) {
          <section class="otz-card" aria-label="Detalhe do agente">
            <p class="agentes__escolha">
              Escolha um agente na lista para editar, ou crie um em "Novo agente".
            </p>
          </section>
        }
      </div>
    </div>
  `,
})
export class AgentesListaPage implements OnInit {
  // Spec 13: com só ver, sem o botão de criar
  private readonly euService = inject(EuService);
  protected readonly podeEditar = computed(() => this.euService.podeEditar('agentes'));
  protected readonly servico = inject(AgentesService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  protected readonly ilustracoes = ILUSTRACOES;
  protected readonly busca = signal('');
  protected readonly comDetalhe = signal(false);
  private readonly opcoes = signal<Opcoes | null>(null);
  private readonly nomesModelo = computed(
    () => new Map((this.opcoes()?.modelos ?? []).map((m) => [m.id, m.nome])),
  );

  // Lista com itens e sem erro: só então a coluna de detalhe mostra o "Escolha um agente".
  protected readonly listaNormal = computed(
    () => this.servico.lista().length > 0 && !this.servico.erro(),
  );

  protected readonly contagem = computed(() => {
    const n = this.servico.lista().length;
    return n === 1 ? '1 agente' : `${n} agentes`;
  });

  protected readonly filtrados = computed(() => {
    const termo = this.busca().trim().toLocaleLowerCase('pt-BR');
    const lista = this.servico.lista();
    return termo ? lista.filter((a) => a.nome.toLocaleLowerCase('pt-BR').includes(termo)) : lista;
  });

  ngOnInit(): void {
    this.servico.carregar();
    // Sem opções, a lista mostra o id do modelo: não vale um erro na tela.
    this.servico
      .opcoes()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({ next: (o) => this.opcoes.set(o), error: () => undefined });
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  protected modeloConhecido(a: Agente): boolean {
    return this.nomesModelo().has(a.modelo);
  }

  protected nomeModelo(a: Agente): string {
    return this.nomesModelo().get(a.modelo) ?? a.modelo;
  }

  protected limparBusca(): void {
    this.busca.set('');
    // Com um item só, o campo de busca some junto com o termo: o foco vai para o título da lista.
    this.focar('#agentes-busca', '#agentes-titulo-lista');
  }

  protected tentarDeNovo(): void {
    this.servico.carregar();
    this.focar('#agentes-titulo-lista');
  }

  // Foco depois da próxima renderização, no primeiro destino que existir. Fora da tela, nada.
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
