import {
  ChangeDetectionStrategy,
  ChangeDetectorRef,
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
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, FormControl, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { Observable, Subscription, forkJoin, of } from 'rxjs';
import { nomeDoChat } from '../shared/telefone';
import { Agente, AgenteEntrada, Conversa, LIMITE_NOME, Opcoes } from '../core/api';
import { EuService } from '../core/eu.service';
import { AgentesService } from './agentes.service';
import { Avisos } from '../shared/avisos';
import { PerguntaConfirmacao, Confirmacao } from '../shared/confirmacao';
import { ComAlteracoesPendentes } from '../shared/alteracoes-pendentes.guard';
import { mensagemErro } from '../shared/erro';
import { avisarPrimeiroErro } from '../shared/foco-erro';
import { AjudaImports, ChaveAjuda } from '../shared/ajuda';
import {
  maximoCaracteres,
  obrigatorioSemEspacos,
  tamanhoEmCaracteres,
} from '../shared/validadores';

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

type AcaoAgente = 'salvar' | 'duplicar' | 'apagar';

// Spec 24a: design system. Sem ReactiveFormsModule: o formControlName poria classes ng-* fora do
// design system; os FormGroup continuam como modelo e o template liga cada campo à mão.
// TODO(design-system): grupo de caixas de seleção (docs/pendencias.md, seção 10).
// TODO(design-system): interruptor liga/desliga (docs/pendencias.md, seção 10).
@Component({
  selector: 'app-agente-editor-page',
  imports: [RouterLink, AjudaImports],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './agente-editor.page.css',
  host: { '(window:beforeunload)': 'avisarAoFecharAba($event)' },
  template: `
    @if (carregando() || erroCarga()) {
      <header class="otz-cabecalho-pagina">
        <h2 class="otz-cabecalho-pagina__titulo agente__titulo" id="titulo-agente" tabindex="-1">
          {{ titulo() }}
        </h2>
      </header>
    }
    @if (carregando()) {
      <section class="otz-card">
        <div class="otz-estado" aria-busy="true">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
          <p class="otz-estado__titulo">Carregando agente</p>
          <span class="otz-esqueleto otz-esqueleto--titulo"></span>
          <span class="otz-esqueleto"></span>
          <span class="otz-esqueleto"></span>
          <span class="otz-esqueleto otz-esqueleto--bloco"></span>
        </div>
      </section>
    } @else if (erroCarga(); as mensagem) {
      <section class="otz-card">
        <div class="otz-estado" role="alert">
          <img
            class="otz-estado__ilustracao"
            [src]="ilustracoes + '/generic-system-error.svg'"
            alt=""
          />
          <p class="otz-estado__titulo">Não conseguimos carregar o agente</p>
          <p class="otz-estado__texto">{{ mensagem }}</p>
          <div class="otz-secao__acoes agente__acoes-estado">
            @if (!idInvalido()) {
              <button class="otz-botao otz-botao--secundario" type="button" (click)="tentarDeNovo()">
                Tentar de novo
              </button>
            }
            <a class="otz-botao otz-botao--secundario" routerLink="/agentes">Voltar à lista</a>
          </div>
        </div>
      </section>
    } @else {
      <form
        class="agente__form"
        novalidate
        aria-labelledby="titulo-agente"
        [attr.aria-busy]="ocupado() ? 'true' : null"
        (submit)="$event.preventDefault(); salvar()"
      >
        <header class="otz-cabecalho-pagina">
          <div class="agente__cabecalho-texto">
            <h2 class="otz-cabecalho-pagina__titulo agente__titulo" id="titulo-agente" tabindex="-1">
              {{ titulo() }}
            </h2>
            <p class="otz-cabecalho-pagina__subtitulo">
              Agente · nome, modelo, instruções e ferramentas.
              <a class="agente__link" routerLink="/agentes">Voltar para Agentes</a>
            </p>
          </div>
          <div class="otz-cabecalho-pagina__acoes">
            @if (!podeEditar()) {
              <!-- Spec 13: só ver, sem salvar nem as outras ações -->
              <app-ajuda chave="acesso.soLeitura" [comRotulo]="true" />
            } @else {
              @if (!novo() && form.dirty) {
                <button
                  class="otz-botao otz-botao--secundario"
                  id="agente-descartar"
                  type="button"
                  [disabled]="ocupado()"
                  (click)="descartar()"
                >
                  <i class="pi pi-undo" aria-hidden="true"></i>Descartar alterações
                </button>
              }
              <button
                class="otz-botao"
                id="agente-salvar"
                type="submit"
                [disabled]="ocupado()"
              >
                @if (acaoEmCurso() === 'salvar') {
                  <i class="pi pi-spin pi-spinner" aria-hidden="true"></i>Salvando…
                } @else {
                  <i class="pi pi-check" aria-hidden="true"></i>Salvar
                }
              </button>
            }
          </div>
        </header>

        <section class="otz-card">
          <app-como-funciona chave="agentes.comoFunciona" />
        </section>

        <section class="otz-card" aria-labelledby="agente-titulo-dados">
          <div class="otz-secao__cabecalho">
            <h2 class="otz-secao__titulo" id="agente-titulo-dados">Dados do agente</h2>
          </div>
          <div class="agente__campos">
            <div class="otz-campo" [class.otz-campo--invalido]="mostrarErro('nome')">
              <div class="agente__rotulo agente__rotulo--campo">
                <label class="otz-campo__rotulo" for="agente-nome">Nome</label>
                <span class="agente__contador" id="agente-nome-contador" aria-live="polite"
                  >{{ tamanhoNome() }}/{{ limiteNome }}</span
                >
              </div>
              <input
                class="otz-campo__controle"
                id="agente-nome"
                autocomplete="off"
                required
                [value]="form.controls.nome.value"
                [disabled]="form.controls.nome.disabled"
                [attr.aria-invalid]="mostrarErro('nome') ? 'true' : null"
                [attr.aria-describedby]="
                  mostrarErro('nome') ? 'agente-nome-contador erro-nome' : 'agente-nome-contador'
                "
                (input)="mudar(form.controls.nome, $event)"
                (blur)="form.controls.nome.markAsTouched()"
              />
              @if (mostrarErro('nome')) {
                <!-- Sem role="alert": o erro aparece a cada tecla -->
                <p class="otz-campo__erro" id="erro-nome">
                  <i class="pi pi-exclamation-circle" aria-hidden="true"></i>
                  @if (form.controls.nome.hasError('required')) {
                    <span>Informe o nome.</span>
                  } @else {
                    <span>Use no máximo {{ limiteNome }} caracteres.</span>
                  }
                </p>
              }
            </div>

            <div class="otz-campo" [class.otz-campo--invalido]="mostrarErro('modelo')">
              <div class="agente__rotulo">
                <label class="otz-campo__rotulo" for="agente-modelo">Modelo</label>
                <app-ajuda chave="agentes.modelo" />
              </div>
              <select
                class="otz-campo__controle agente__modelo"
                id="agente-modelo"
                [disabled]="form.controls.modelo.disabled"
                [attr.aria-invalid]="mostrarErro('modelo') ? 'true' : null"
                [attr.aria-describedby]="mostrarErro('modelo') ? 'erro-modelo' : null"
                (change)="mudar(form.controls.modelo, $event)"
                (blur)="form.controls.modelo.markAsTouched()"
              >
                @for (m of modelos(); track m.id) {
                  <option [value]="m.id" [selected]="form.controls.modelo.value === m.id">
                    {{ m.nome }}
                  </option>
                }
              </select>
              @if (mostrarErro('modelo')) {
                <p class="otz-campo__erro" id="erro-modelo">
                  <i class="pi pi-exclamation-circle" aria-hidden="true"></i
                  ><span>Escolha o modelo.</span>
                </p>
              }
            </div>
          </div>
        </section>

        <section class="otz-card" aria-labelledby="agente-titulo-instrucoes">
          <div class="otz-secao__cabecalho">
            <h2 class="otz-secao__titulo" id="agente-titulo-instrucoes">Instruções</h2>
            <div class="otz-secao__contadores">
              <span class="otz-tag otz-tag--neutra">{{ caracteresPrompt() }}</span>
            </div>
          </div>
          <div class="otz-campo" [class.otz-campo--invalido]="mostrarErro('system_prompt')">
            <label class="otz-campo__rotulo" for="agente-prompt">Instruções do agente</label>
            <textarea
              class="otz-campo__controle agente__prompt"
              id="agente-prompt"
              spellcheck="false"
              required
              rows="12"
              [value]="form.controls.system_prompt.value"
              [disabled]="form.controls.system_prompt.disabled"
              [attr.aria-invalid]="mostrarErro('system_prompt') ? 'true' : null"
              [attr.aria-describedby]="
                mostrarErro('system_prompt') ? 'erro-prompt apoio-prompt' : 'apoio-prompt'
              "
              (input)="mudar(form.controls.system_prompt, $event)"
              (blur)="form.controls.system_prompt.markAsTouched()"
            ></textarea>
            @if (mostrarErro('system_prompt')) {
              <p class="otz-campo__erro" id="erro-prompt">
                <i class="pi pi-exclamation-circle" aria-hidden="true"></i
                ><span>Escreva as instruções do agente.</span>
              </p>
            }
            <app-apoio id="apoio-prompt" chave="agentes.systemPrompt" />
          </div>
        </section>

        <section class="otz-card" aria-labelledby="agente-titulo-ferramentas">
          <div class="otz-secao__cabecalho">
            <h2 class="otz-secao__titulo" id="agente-titulo-ferramentas">Ferramentas</h2>
          </div>
          @if (ferramentas().length) {
            <div
              class="otz-chips agente__ferramentas"
              role="group"
              aria-labelledby="agente-titulo-ferramentas"
            >
              @for (f of ferramentas(); track f) {
                <span class="agente__ferramenta">
                  <button
                    class="otz-chip-filtro agente__chip"
                    type="button"
                    [attr.data-ferramenta]="f"
                    [attr.aria-pressed]="temFerramenta(f)"
                    [disabled]="!podeEditar()"
                    (click)="alternarFerramenta(f, !temFerramenta(f))"
                  >
                    @if (temFerramenta(f)) {
                      <i class="pi pi-check" aria-hidden="true"></i>
                    }
                    {{ rotuloFerramenta(f) }}
                  </button>
                  @if (ajudaFerramenta(f); as chave) {
                    <app-ajuda [chave]="chave" />
                  }
                </span>
              }
            </div>
            @for (f of ferramentas(); track f) {
              @if (notaFerramenta(f); as nota) {
                <div class="otz-mensagem otz-mensagem--info agente__nota">
                  <i class="pi pi-info-circle" aria-hidden="true"></i
                  ><span>{{ rotuloFerramenta(f) }}: {{ nota }}</span>
                </div>
              }
            }
          } @else {
            <div class="otz-estado">
              <p class="otz-estado__texto">Nenhuma ferramenta disponível.</p>
            </div>
          }
        </section>

        <section class="otz-card" aria-labelledby="agente-titulo-situacao">
          <div class="otz-secao__cabecalho">
            <div class="agente__rotulo">
              <h2 class="otz-secao__titulo" id="agente-titulo-situacao">Situação</h2>
              <app-ajuda chave="agentes.ativo" />
            </div>
          </div>
          <div
            class="otz-segmentado agente__segmentado"
            role="group"
            aria-labelledby="agente-titulo-situacao"
            [attr.data-ativo]="form.controls.ativo.value"
          >
            <button
              class="otz-segmentado__opcao"
              type="button"
              [attr.aria-pressed]="form.controls.ativo.value"
              [disabled]="form.controls.ativo.disabled"
              (click)="mudarAtivo(true)"
            >
              Ativo
            </button>
            <button
              class="otz-segmentado__opcao"
              type="button"
              [attr.aria-pressed]="!form.controls.ativo.value"
              [disabled]="form.controls.ativo.disabled"
              (click)="mudarAtivo(false)"
            >
              Inativo
            </button>
          </div>
          @if (bloqueiaDesativar()) {
            <div class="otz-mensagem otz-mensagem--info agente__nota">
              <i class="pi pi-lock" aria-hidden="true"></i
              ><span
                >Não dá para desativar:
                {{
                  conversas().length === 1
                    ? 'uma conversa usa'
                    : conversas().length + ' conversas usam'
                }}
                este agente. Troque o destino delas antes.</span
              >
            </div>
          }
        </section>
      </form>

      @if (!novo() && podeVerConversas()) {
        <section class="otz-card" aria-labelledby="titulo-conversas">
          <div class="otz-secao__cabecalho">
            <h2
              #tituloConversas
              class="otz-secao__titulo"
              id="titulo-conversas"
              tabindex="-1"
            >
              Conversas que usam este agente
            </h2>
            @if (!carregandoConversas() && !erroConversas() && conversas().length) {
              <div class="otz-secao__contadores">
                <span class="otz-tag otz-tag--neutra">{{ contagemConversas() }}</span>
              </div>
            }
          </div>
          @if (carregandoConversas()) {
            <div class="otz-estado" aria-busy="true">
              <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
              <p class="otz-estado__titulo">Carregando as conversas</p>
              <span class="otz-esqueleto"></span>
              <span class="otz-esqueleto"></span>
            </div>
          } @else if (erroConversas(); as mensagem) {
            <div class="otz-mensagem otz-mensagem--erro agente__erro" role="alert">
              <i class="pi pi-times-circle" aria-hidden="true"></i>
              <div class="agente__erro-corpo">
                <span>{{ mensagem }}</span>
                <button
                  class="otz-botao otz-botao--secundario"
                  type="button"
                  (click)="tentarConversas()"
                >
                  Tentar de novo
                </button>
              </div>
            </div>
          } @else if (!conversas().length) {
            <div class="otz-estado">
              <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
              <p class="otz-estado__titulo">Nenhuma conversa usa este agente</p>
              <p class="otz-estado__texto">
                Para uma conversa usar este agente, escolha-o no destino dela em Conversas.
              </p>
              <a class="otz-botao otz-botao--secundario" routerLink="/conversas">Ir para Conversas</a>
            </div>
          } @else {
            <div class="otz-tabela-rolagem agente__rolagem">
              <table class="otz-tabela otz-tabela--compacta" aria-labelledby="titulo-conversas">
                <thead>
                  <tr>
                    <th scope="col">Conversa</th>
                    <th scope="col">Situação</th>
                  </tr>
                </thead>
                <tbody>
                  @for (c of conversas(); track c.id) {
                    <tr>
                      <td class="agente__celula-nome">
                        <a class="agente__link" [routerLink]="['/conversas', c.id]">{{
                          nomeConversa(c)
                        }}</a>
                        <details class="agente__tecnico">
                          <summary>Detalhes técnicos</summary>
                          <code class="agente__token">{{ c.jid }}</code>
                        </details>
                      </td>
                      <td>
                        @if (c.autorizada) {
                          <span
                            class="otz-tag otz-tag--concluido otz-tag--pequena"
                            data-autorizada="true"
                          >
                            <i class="pi pi-check-circle" aria-hidden="true"></i>Autorizada
                          </span>
                        } @else {
                          <span
                            class="otz-tag otz-tag--externo otz-tag--pequena"
                            data-autorizada="false"
                          >
                            <i class="pi pi-clock" aria-hidden="true"></i>Pendente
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
      }

      @if (!novo() && agente() && podeEditar()) {
        <section class="otz-card" aria-labelledby="agente-titulo-mais">
          <div class="otz-secao__cabecalho">
            <h2 class="otz-secao__titulo" id="agente-titulo-mais">Mais ações</h2>
          </div>
          <div class="otz-secao__acoes">
            <span class="agente__rotulo">
              <button
                class="otz-botao otz-botao--secundario"
                id="agente-duplicar"
                type="button"
                [disabled]="ocupado() || form.dirty"
                [attr.aria-describedby]="form.dirty ? 'agente-duplicar-apoio' : null"
                (click)="duplicar()"
              >
                @if (acaoEmCurso() === 'duplicar') {
                  <i class="pi pi-spin pi-spinner" aria-hidden="true"></i>Duplicando…
                } @else {
                  <i class="pi pi-copy" aria-hidden="true"></i>Duplicar
                }
              </button>
              <app-ajuda chave="agentes.duplicar" />
            </span>
            @if (podeVerConversas()) {
              <button class="otz-botao otz-botao--secundario" type="button" (click)="verConversas()">
                <i class="pi pi-comments" aria-hidden="true"></i>Ver conversas
              </button>
            }
            <button
              class="otz-botao otz-botao--secundario"
              id="agente-apagar"
              type="button"
              [disabled]="ocupado()"
              (click)="excluir()"
            >
              @if (acaoEmCurso() === 'apagar') {
                <i class="pi pi-spin pi-spinner" aria-hidden="true"></i>Apagando…
              } @else {
                <i class="pi pi-trash" aria-hidden="true"></i>Apagar
              }
            </button>
          </div>
          @if (form.dirty) {
            <p class="agente__apoio" id="agente-duplicar-apoio">
              Salve as alterações antes de duplicar.
            </p>
          }
        </section>
      }
    }
  `,
})
export class AgenteEditorPage implements ComAlteracoesPendentes {
  private readonly servico = inject(AgentesService);
  private readonly router = inject(Router);
  private readonly confirmacao = inject(Confirmacao);
  private readonly avisos = inject(Avisos);
  private readonly fb = inject(FormBuilder).nonNullable;
  private readonly euService = inject(EuService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly cdr = inject(ChangeDetectorRef);
  protected readonly podeEditar = computed(() => this.euService.podeEditar('agentes'));
  protected readonly podeVerConversas = computed(() => this.euService.pode('conversas'));

  protected readonly ilustracoes = ILUSTRACOES;
  protected readonly limiteNome = LIMITE_NOME;
  private readonly tituloConversas = viewChild<ElementRef<HTMLElement>>('tituloConversas');

  // Parâmetro :id da rota (ausente em /agentes/novo).
  readonly id = input<string>();

  protected readonly novo = computed(() => !this.id());
  protected readonly agente = signal<Agente | null>(null);
  protected readonly opcoes = signal<Opcoes | null>(null);
  protected readonly conversas = signal<Conversa[]>([]);
  protected readonly carregandoConversas = signal(false);
  protected readonly erroConversas = signal<string | null>(null);
  protected readonly carregando = signal(false);
  protected readonly erroCarga = signal<string | null>(null);
  // O pedido em voo: dá o texto do botão da ação e desabilita os outros.
  protected readonly acaoEmCurso = signal<AcaoAgente | null>(null);
  protected readonly ocupado = computed(() => this.acaoEmCurso() !== null);
  private readonly selecionadas = signal<string[]>([]);
  // O segundo de dois cliques rápidos chega antes de o diálogo cobrir o botão.
  private dialogoAberto = false;
  private dialogo?: Subscription;
  // Navegação do painel (link, Novo, criar, Duplicar) pede o foco no título ao fim da carga.
  private focarNaCarga = false;

  protected readonly form = this.fb.group({
    nome: ['', [obrigatorioSemEspacos, maximoCaracteres(LIMITE_NOME)]],
    modelo: ['', Validators.required],
    system_prompt: ['', obrigatorioSemEspacos],
    ferramentas: [[] as string[]],
    ativo: [true],
  });

  protected readonly titulo = computed(() =>
    this.novo() ? 'Novo agente' : (this.agente()?.nome ?? 'Agente'),
  );

  protected readonly idInvalido = computed(() => !!this.id() && this.idNumerico() === null);

  protected readonly contagemConversas = computed(() => {
    const n = this.conversas().length;
    return n === 1 ? '1 conversa' : `${n} conversas`;
  });

  protected tamanhoNome(): number {
    return tamanhoEmCaracteres(this.form.controls.nome.value);
  }

  protected caracteresPrompt(): string {
    const n = [...this.form.controls.system_prompt.value].length;
    return `${n.toLocaleString('pt-BR')} ${n === 1 ? 'caractere' : 'caracteres'}`;
  }

  // Erro de campo só depois que a pessoa mexeu nele.
  protected nomeConversa(c: Conversa): string {
    return nomeDoChat(c.jid, c.apelido);
  }

  protected mostrarErro(campo: 'nome' | 'modelo' | 'system_prompt'): boolean {
    const controle = this.form.controls[campo];
    return controle.invalid && (controle.touched || controle.dirty);
  }

  protected readonly ferramentas = computed(() => {
    const disponiveis = this.opcoes()?.ferramentas ?? [];
    // Ferramenta salva que saiu da lista continua visível para poder ser desmarcada.
    const extras = (this.agente()?.ferramentas ?? []).filter((f) => !disponiveis.includes(f));
    return [...disponiveis, ...extras];
  });

  protected readonly modelos = computed(() => {
    const lista = this.opcoes()?.modelos ?? [];
    const atual = this.agente()?.modelo;
    if (atual && !lista.some((m) => m.id === atual)) {
      return [...lista, { id: atual, nome: `${atual} (fora da lista)` }];
    }
    return lista;
  });

  // Desativar agente em uso deixaria conversas sem resposta; o backend também recusa com 409.
  protected readonly bloqueiaDesativar = computed(
    () => !this.novo() && !!this.agente()?.ativo && this.conversas().length > 0,
  );

  // /agentes/1 → /agentes/2 reaproveita o componente. Cada troca (e a destruição) abre uma nova
  // visita: resposta de carga, salvamento, duplicação ou exclusão de outra visita não mexe nesta tela.
  private visita = 0;
  private carga?: Subscription;
  private cargaConversas?: Subscription;

  constructor() {
    // OnPush: sem as diretivas de formulário, quem avisa a view das mudanças do modelo (valor,
    // validade, sujo, tocado, habilitado) é o próprio FormGroup.
    this.form.events.pipe(takeUntilDestroyed()).subscribe(() => this.cdr.markForCheck());
    effect(() => {
      this.id();
      untracked(() => {
        this.visita++;
        this.acaoEmCurso.set(null);
        // O diálogo aberto do item anterior sai junto.
        this.dialogo?.unsubscribe();
        this.dialogoAberto = false;
        this.focarNaCarga = this.navegacaoPedeFoco();
        this.carregar();
      });
    });
    this.destroyRef.onDestroy(() => {
      this.visita++;
      this.carga?.unsubscribe();
      this.cargaConversas?.unsubscribe();
    });
    effect(() => {
      const bloquear = this.bloqueiaDesativar();
      const soLeitura = !this.podeEditar();
      const controle = this.form.controls.ativo;
      untracked(() => {
        // O disable sem evento não passa pelo form.events.
        this.cdr.markForCheck();
        // Spec 13: com só ver, todos os campos ficam só leitura
        if (soLeitura) {
          this.form.disable({ emitEvent: false });
          return;
        }
        if (this.form.disabled) this.form.enable({ emitEvent: false });
        if (bloquear) controle.disable();
        else controle.enable();
      });
    });
  }

  alteracoesPendentes(): boolean {
    return this.form.dirty;
  }

  // Spec 24a: o guard de saída pergunta com o diálogo do design system.
  perguntarDescarte(pergunta: PerguntaConfirmacao): Observable<boolean> {
    return this.confirmacao.perguntar(pergunta);
  }

  protected avisarAoFecharAba(evento: BeforeUnloadEvent): void {
    if (this.alteracoesPendentes()) evento.preventDefault();
  }

  carregar(): void {
    const id = this.idNumerico();
    const visita = this.visita;
    this.carga?.unsubscribe();
    this.cargaConversas?.unsubscribe();
    this.carregando.set(true);
    this.erroCarga.set(null);
    this.erroConversas.set(null);
    this.carregandoConversas.set(false);
    this.agente.set(null);
    this.conversas.set([]);
    // Erro na carga do 2 não pode deixar o form sujo com dados do 1 (o guard perguntaria à toa).
    this.preencher(null);

    if (this.id() && id === null) {
      this.carregando.set(false);
      this.erroCarga.set('Identificador de agente inválido.');
      return;
    }

    this.carga = forkJoin({
      opcoes: this.servico.opcoes(),
      agente: id === null ? of(null) : this.servico.obter(id),
    })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: ({ opcoes, agente }) => {
          if (visita !== this.visita) return;
          this.opcoes.set(opcoes);
          this.agente.set(agente);
          this.preencher(agente);
          this.carregando.set(false);
          if (id !== null) this.carregarConversas(id);
          this.focarTituloDaCarga();
        },
        error: (e: unknown) => {
          if (visita !== this.visita) return;
          this.carregando.set(false);
          this.erroCarga.set(mensagemErro(e, 'Não foi possível carregar o agente.'));
          this.focarTituloDaCarga();
        },
      });
  }

  protected tentarDeNovo(): void {
    // O botão some durante a carga: o foco fica no título, que existe em todos os estados.
    this.focarNaCarga = true;
    this.carregar();
    this.focar('#titulo-agente');
  }

  protected readonly rotuloFerramenta = rotuloFerramenta;
  protected readonly ajudaFerramenta = ajudaFerramenta;
  protected readonly notaFerramenta = notaFerramenta;

  protected temFerramenta(f: string): boolean {
    return this.selecionadas().includes(f);
  }

  protected alternarFerramenta(f: string, marcada: boolean): void {
    const atual = this.form.controls.ferramentas.value;
    const nova = marcada ? [...new Set([...atual, f])] : atual.filter((x) => x !== f);
    this.form.controls.ferramentas.setValue(nova);
    this.form.controls.ferramentas.markAsDirty();
    this.selecionadas.set(nova);
  }

  protected mudar(controle: FormControl<string>, evento: Event): void {
    controle.setValue((evento.target as HTMLInputElement).value);
    controle.markAsDirty();
  }

  protected mudarAtivo(ativo: boolean): void {
    const controle = this.form.controls.ativo;
    if (controle.disabled || controle.value === ativo) return;
    controle.setValue(ativo);
    controle.markAsDirty();
  }

  protected descartar(): void {
    this.preencher(this.agente());
    // O botão some com o formulário limpo.
    this.recuperarFoco('#titulo-agente');
  }

  // Os POST/PUT/DELETE não são cancelados ao sair da tela; a resposta atrasada só dá o aviso com o
  // nome (a visita mudou) e não mexe em foco nem navega.
  protected salvar(): void {
    if (this.ocupado() || !this.podeEditar()) return;
    // Spec 37, D1: o Salvar fica habilitado; com erro, marca os campos e leva o foco ao primeiro inválido.
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      if (this.destroyRef.destroyed) return;
      // O aria-invalid só existe depois de nova detecção de mudanças: o foco e o aviso esperam a renderização.
      afterNextRender(
        { write: () => avisarPrimeiroErro(this.avisos, this.form, this.host.nativeElement) },
        { injector: this.injector },
      );
      return;
    }
    const dados: AgenteEntrada = this.form.getRawValue();
    const id = this.idNumerico();
    const visita = this.visita;
    this.acaoEmCurso.set('salvar');
    const pedido = id === null ? this.servico.criar(dados) : this.servico.salvar(id, dados);
    pedido.subscribe({
      next: (agente) => {
        if (visita !== this.visita) {
          this.avisos.sucesso(`${agente.nome}: Agente salvo.`);
          return;
        }
        this.acaoEmCurso.set(null);
        this.avisos.sucesso('Agente salvo.');
        if (id === null) {
          // Já está salvo: sair de /agentes/novo não pode perguntar se descarta.
          this.form.markAsPristine();
          void this.router.navigate(['/agentes', agente.id], {
            replaceUrl: true,
            state: { focarTitulo: true },
          });
        } else {
          this.agente.set(agente);
          this.preencher(agente);
          this.recuperarFoco('#titulo-agente');
        }
      },
      error: (e: unknown) => {
        if (visita !== this.visita) {
          this.avisos.erro(e, `${dados.nome}: Não foi possível salvar o agente.`);
          return;
        }
        this.acaoEmCurso.set(null);
        this.avisos.erro(e, 'Não foi possível salvar o agente.');
        this.recuperarFoco('#agente-salvar', '#titulo-agente');
      },
    });
  }

  protected duplicar(): void {
    const id = this.idNumerico();
    if (id === null || this.ocupado() || this.form.dirty) return;
    const visita = this.visita;
    const origem = this.agente()?.nome ?? `Agente ${id}`;
    this.acaoEmCurso.set('duplicar');
    this.servico.duplicar(id).subscribe({
      next: (copia) => {
        this.avisos.sucesso(`Cópia criada: ${copia.nome}`);
        if (visita !== this.visita) return;
        this.acaoEmCurso.set(null);
        void this.router.navigate(['/agentes', copia.id], { state: { focarTitulo: true } });
      },
      error: (e: unknown) => {
        const mesma = visita === this.visita;
        if (mesma) this.acaoEmCurso.set(null);
        const prefixo = mesma ? '' : `${origem}: `;
        this.avisos.erro(e, `${prefixo}Não foi possível duplicar o agente.`);
        if (mesma) this.recuperarFoco('#agente-duplicar', '#titulo-agente');
      },
    });
  }

  protected verConversas(): void {
    const titulo = this.tituloConversas()?.nativeElement;
    titulo?.scrollIntoView?.({ block: 'start' });
    titulo?.focus({ preventScroll: true });
  }

  protected tentarConversas(): void {
    const id = this.idNumerico();
    if (id === null) return;
    this.carregarConversas(id);
    this.focar('#titulo-conversas');
  }

  protected excluir(): void {
    const agente = this.agente();
    if (!agente || this.ocupado() || this.dialogoAberto) return;
    const visita = this.visita;
    this.dialogoAberto = true;
    this.dialogo = this.confirmacao
      .perguntar({
        titulo: 'Apagar agente',
        mensagem: `Apagar o agente "${agente.nome}"? Esta ação não pode ser desfeita.`,
        confirmar: 'Apagar',
        perigo: true,
      })
      // Ao sair da tela com o diálogo aberto, ele sai junto.
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((ok) => {
        if (visita !== this.visita) return;
        this.dialogoAberto = false;
        if (!ok) return;
        this.acaoEmCurso.set('apagar');
        this.servico.excluir(agente.id).subscribe({
          next: () => {
            if (visita !== this.visita) {
              this.avisos.sucesso(`${agente.nome}: Agente apagado.`);
              return;
            }
            this.acaoEmCurso.set(null);
            this.avisos.sucesso('Agente apagado.');
            // O agente não existe mais: o que estava sem salvar não tem para onde ir.
            this.form.markAsPristine();
            void this.router.navigate(['/agentes']).then((navegou) => {
              // A lista fica montada: quem apaga sempre pode criar.
              if (navegou) document.getElementById('agentes-novo')?.focus();
            });
          },
          error: (e: unknown) => {
            const mesma = visita === this.visita;
            if (mesma) this.acaoEmCurso.set(null);
            const prefixo = mesma ? '' : `${agente.nome}: `;
            this.avisos.erro(e, `${prefixo}Não foi possível apagar o agente.`);
            if (mesma) this.recuperarFoco('#agente-apagar', '#titulo-agente');
          },
        });
      });
  }

  private carregarConversas(id: number): void {
    // Spec 13: a lista mostra as conversas (e os números delas): pede a função Conversas
    if (!this.podeVerConversas()) return;
    const visita = this.visita;
    this.cargaConversas?.unsubscribe();
    this.carregandoConversas.set(true);
    this.erroConversas.set(null);
    this.cargaConversas = this.servico
      .conversas(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (c) => {
          if (visita !== this.visita) return;
          this.carregandoConversas.set(false);
          this.conversas.set(c);
        },
        error: (e: unknown) => {
          if (visita !== this.visita) return;
          this.carregandoConversas.set(false);
          this.erroConversas.set(mensagemErro(e, 'Não foi possível carregar as conversas.'));
        },
      });
  }

  private preencher(agente: Agente | null): void {
    const ferramentas = agente ? [...agente.ferramentas] : [];
    this.form.reset({
      nome: agente?.nome ?? '',
      modelo: agente?.modelo ?? this.opcoes()?.modelos[0]?.id ?? '',
      system_prompt: agente?.system_prompt ?? '',
      ferramentas,
      ativo: agente?.ativo ?? true,
    });
    this.selecionadas.set(ferramentas);
  }

  private idNumerico(): number | null {
    const bruto = this.id();
    if (!bruto) return null;
    const n = Number(bruto);
    return Number.isInteger(n) && n > 0 ? n : null;
  }

  // Só a navegação do próprio painel (não a URL aberta direto nem o Voltar do navegador).
  private navegacaoPedeFoco(): boolean {
    const navegacao = this.router.currentNavigation() ?? this.router.lastSuccessfulNavigation();
    return navegacao?.trigger === 'imperative' && navegacao.extras.state?.['focarTitulo'] === true;
  }

  private focarTituloDaCarga(): void {
    if (!this.focarNaCarga) return;
    this.focarNaCarga = false;
    this.focar('#titulo-agente');
  }

  // Foco depois da próxima renderização, quando o destino já existe. Fora da tela (resposta que chegou
  // depois de sair), nada: sem view, o afterNextRender lançaria NG0911.
  private focar(seletor: string): void {
    if (this.destroyRef.destroyed) return;
    afterNextRender(
      { write: () => this.host.nativeElement.querySelector<HTMLElement>(seletor)?.focus() },
      { injector: this.injector },
    );
  }

  // Se o foco estava num botão que sumiu ou ficou desabilitado (ou caiu no body), vai para o primeiro
  // destino que existir e aceitar foco.
  private recuperarFoco(...seletores: string[]): void {
    if (this.destroyRef.destroyed) return;
    afterNextRender(
      {
        write: () => {
          const ativo = document.activeElement;
          const perdido =
            !ativo ||
            ativo === document.body ||
            !ativo.isConnected ||
            (ativo instanceof HTMLButtonElement && ativo.disabled);
          if (!perdido) return;
          for (const seletor of seletores) {
            const alvo = this.host.nativeElement.querySelector<HTMLElement>(seletor);
            if (alvo && !(alvo instanceof HTMLButtonElement && alvo.disabled)) {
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

// /api/opcoes só manda as chaves de agentes.FERRAMENTAS; chave nova sem rótulo aparece como veio.
const ROTULOS_FERRAMENTA: Record<string, string> = {
  web_search: 'Busca na web',
  lembretes: 'Lembretes',
  historico: 'Busca no histórico antigo',
  central: 'Central (finanças e saúde)',
};

const NOTAS_FERRAMENTA: Record<string, string> = {
  central: 'só funciona na conversa do dono; nas outras conversas a ferramenta recusa.',
};

// A dica de cada ferramenta conhecida; ferramenta nova sem dica fica só com o rótulo.
const AJUDA_FERRAMENTA: Record<string, ChaveAjuda> = {
  web_search: 'agentes.ferramenta.web_search',
  lembretes: 'agentes.ferramenta.lembretes',
  historico: 'agentes.ferramenta.historico',
  central: 'agentes.ferramenta.central',
};

// hasOwn: a chave vem do servidor e não pode casar com constructor, toString etc. do protótipo.
function ajudaFerramenta(chave: string): ChaveAjuda | null {
  return Object.hasOwn(AJUDA_FERRAMENTA, chave) ? AJUDA_FERRAMENTA[chave] : null;
}

function rotuloFerramenta(chave: string): string {
  return Object.hasOwn(ROTULOS_FERRAMENTA, chave) ? ROTULOS_FERRAMENTA[chave] : chave;
}

function notaFerramenta(chave: string): string | null {
  return Object.hasOwn(NOTAS_FERRAMENTA, chave) ? NOTAS_FERRAMENTA[chave] : null;
}
