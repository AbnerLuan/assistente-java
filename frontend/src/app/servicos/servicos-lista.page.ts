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
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { EuService } from '../core/eu.service';
import { ServicosService } from './servicos.service';

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

// Spec 24a: design system. O editor abre na coluna de detalhe (rotas filhas), como em Agentes.
// TODO(design-system): mestre-detalhe (docs/pendencias.md, seção 10).
@Component({
  selector: 'app-servicos-lista-page',
  imports: [RouterLink, RouterLinkActive, RouterOutlet],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './servicos-lista.page.css',
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo">Serviços</h1>
        <p class="otz-cabecalho-pagina__subtitulo">
          Endereços externos que recebem as mensagens de uma conversa no lugar de um agente. Escolha um
          na lista para editar ou testar.
        </p>
      </div>
      @if (podeEditar()) {
        <div class="otz-cabecalho-pagina__acoes">
          <a
            class="otz-botao"
            id="servicos-novo"
            routerLink="/servicos/novo"
            [state]="{ focarTitulo: true }"
          >
            <i class="pi pi-plus" aria-hidden="true"></i>Novo serviço
          </a>
        </div>
      }
    </header>

    <div
      class="otz-grade servicos__grade"
      [class.servicos__grade--com-detalhe]="comDetalhe()"
      [class.servicos__grade--so-lista]="!comDetalhe() && !listaNormal()"
    >
      <section class="otz-card servicos__lista" aria-labelledby="servicos-titulo-lista">
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="servicos-titulo-lista" tabindex="-1">
            Lista de serviços
          </h2>
          @if (servico.lista().length) {
            <div class="otz-secao__contadores">
              <span class="otz-tag otz-tag--neutra">{{ contagem() }}</span>
            </div>
          }
        </div>

        @if (servico.lista().length > 1 || busca()) {
          <div class="otz-filtros servicos__filtros">
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="servicos-busca"
                >Buscar serviço por nome ou URL</label
              >
              <input
                class="otz-campo__controle"
                id="servicos-busca"
                type="search"
                placeholder="Digite o nome ou a URL"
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
            <p class="otz-estado__titulo">Carregando serviços</p>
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
            <p class="otz-estado__titulo">Não conseguimos carregar os serviços</p>
            <p class="otz-estado__texto">{{ mensagem }}</p>
            <button class="otz-botao otz-botao--secundario" type="button" (click)="tentarDeNovo()">
              Tentar de novo
            </button>
          </div>
        } @else if (!servico.lista().length) {
          <div class="otz-estado">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
            <p class="otz-estado__titulo">Nenhum serviço ainda</p>
            <p class="otz-estado__texto">
              Cadastre um endereço para receber as mensagens de uma conversa no lugar de um agente.
            </p>
            @if (podeEditar()) {
              <a class="otz-botao" routerLink="/servicos/novo" [state]="{ focarTitulo: true }">
                <i class="pi pi-plus" aria-hidden="true"></i>Novo serviço
              </a>
            }
          </div>
        } @else if (!filtrados().length) {
          <div class="otz-estado">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/search.svg'" alt="" />
            <p class="otz-estado__titulo">Nenhum serviço encontrado</p>
            <p class="otz-estado__texto">
              Nenhum serviço com "{{ busca().trim() }}" no nome ou na URL. Apague a busca para ver
              todos.
            </p>
            <button class="otz-botao otz-botao--secundario" type="button" (click)="limparBusca()">
              Limpar busca
            </button>
          </div>
        } @else {
          <div class="otz-tabela-rolagem servicos__rolagem">
            <table class="otz-tabela otz-tabela--compacta" aria-labelledby="servicos-titulo-lista">
              <thead>
                <tr>
                  <th scope="col">Nome</th>
                  <th scope="col">Endereço que recebe</th>
                  <th scope="col">Situação</th>
                </tr>
              </thead>
              <tbody>
                @for (s of filtrados(); track s.id) {
                  <tr [attr.data-servico]="s.id">
                    <td class="servicos__celula-nome">
                      <a
                        class="servicos__nome"
                        [routerLink]="['/servicos', s.id]"
                        routerLinkActive="servicos__nome--atual"
                        ariaCurrentWhenActive="page"
                        [state]="{ focarTitulo: true }"
                        >{{ s.nome }}</a
                      >
                    </td>
                    <td class="servicos__celula-url">
                      <code class="servicos__token">{{ s.webhook_url }}</code>
                    </td>
                    <td>
                      @if (s.ativo) {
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

      <div class="servicos__detalhe">
        <router-outlet (activate)="comDetalhe.set(true)" (deactivate)="comDetalhe.set(false)" />
        @if (!comDetalhe() && listaNormal()) {
          <section class="otz-card" aria-label="Detalhe do serviço">
            <p class="servicos__escolha">
              Escolha um serviço na lista para editar ou testar, ou crie um em "Novo serviço".
            </p>
          </section>
        }
      </div>
    </div>
  `,
})
export class ServicosListaPage implements OnInit {
  // Spec 13: com só ver, sem o botão de criar
  private readonly euService = inject(EuService);
  protected readonly podeEditar = computed(() => this.euService.podeEditar('servicos'));
  protected readonly servico = inject(ServicosService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  protected readonly ilustracoes = ILUSTRACOES;
  protected readonly busca = signal('');
  protected readonly comDetalhe = signal(false);

  // Lista com itens e sem erro: só então a coluna de detalhe mostra o "Escolha um serviço".
  protected readonly listaNormal = computed(
    () => this.servico.lista().length > 0 && !this.servico.erro(),
  );

  protected readonly contagem = computed(() => {
    const n = this.servico.lista().length;
    return n === 1 ? '1 serviço' : `${n} serviços`;
  });

  protected readonly filtrados = computed(() => {
    const termo = this.busca().trim().toLocaleLowerCase('pt-BR');
    const lista = this.servico.lista();
    if (!termo) return lista;
    return lista.filter(
      (s) =>
        s.nome.toLocaleLowerCase('pt-BR').includes(termo) ||
        s.webhook_url.toLocaleLowerCase('pt-BR').includes(termo),
    );
  });

  ngOnInit(): void {
    this.servico.carregar();
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  protected limparBusca(): void {
    this.busca.set('');
    // Com um item só, o campo de busca some junto com o termo: o foco vai para o título da lista.
    this.focar('#servicos-busca', '#servicos-titulo-lista');
  }

  protected tentarDeNovo(): void {
    this.servico.carregar();
    this.focar('#servicos-titulo-lista');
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
