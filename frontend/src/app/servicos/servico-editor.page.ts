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
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  AbstractControl,
  FormArray,
  FormBuilder,
  FormControl,
  FormGroup,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { Observable, Subscription } from 'rxjs';
import { LIMITE_NOME, ResultadoTeste, Servico, ServicoEntrada } from '../core/api';
import { EuService } from '../core/eu.service';
import { ServicosService } from './servicos.service';
import { Avisos } from '../shared/avisos';
import { PerguntaConfirmacao, Confirmacao } from '../shared/confirmacao';
import { ComAlteracoesPendentes } from '../shared/alteracoes-pendentes.guard';
import { mensagemErro } from '../shared/erro';
import { avisarPrimeiroErro } from '../shared/foco-erro';
import { AjudaImports } from '../shared/ajuda';
import {
  maximoCaracteres,
  obrigatorioSemEspacos,
  tamanhoEmCaracteres,
} from '../shared/validadores';

type LinhaHeader = FormGroup<{ chave: FormControl<string>; valor: FormControl<string> }>;
type AcaoServico = 'salvar' | 'apagar';

const LIMITE_CORPO = 4000;

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

// Chave de header repetida sobrescreveria a outra em silêncio no objeto enviado.
function chavesUnicas(controle: AbstractControl): ValidationErrors | null {
  const linhas = (controle as FormArray<LinhaHeader>).controls;
  const vistas = new Set<string>();
  for (const l of linhas) {
    const chave = l.controls.chave.value.trim().toLowerCase();
    if (!chave) continue;
    if (vistas.has(chave)) return { chaveRepetida: chave };
    vistas.add(chave);
  }
  return null;
}

// " (OK)", " (não encontrado)": o código HTTP em palavras; vazio quando não há texto conhecido.
const FRASES_STATUS: Record<number, string> = {
  200: 'OK',
  201: 'criado',
  202: 'aceito',
  204: 'sem conteúdo',
  301: 'movido',
  302: 'redirecionado',
  400: 'pedido inválido',
  401: 'sem autorização',
  403: 'proibido',
  404: 'não encontrado',
  429: 'muitas chamadas',
  500: 'erro no servidor',
  502: 'servidor intermediário com erro',
  503: 'indisponível',
  504: 'sem resposta a tempo',
};

export function fraseDoStatus(status: number | null): string {
  const frase = status === null ? undefined : FRASES_STATUS[status];
  return frase ? ` (${frase})` : '';
}

// Tempo do teste com milhar pt-BR ("10.002").
export function tempoDoTeste(ms: number | null | undefined): string {
  return typeof ms === 'number' && Number.isFinite(ms) ? ms.toLocaleString('pt-BR') : '—';
}

// Spec 24a: design system. Sem ReactiveFormsModule: o formControlName poria classes ng-* fora do
// design system; os FormGroup continuam como modelo e o template liga cada campo à mão.
// TODO(design-system): campo e bloco de código (docs/pendencias.md, seção 10).
// TODO(design-system): interruptor liga/desliga (docs/pendencias.md, seção 10).
@Component({
  selector: 'app-servico-editor-page',
  imports: [RouterLink, AjudaImports],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './servico-editor.page.css',
  host: { '(window:beforeunload)': 'avisarAoFecharAba($event)' },
  template: `
    @if (carregando() || erroCarga()) {
      <header class="otz-cabecalho-pagina">
        <h2 class="otz-cabecalho-pagina__titulo servico__titulo" id="titulo-servico" tabindex="-1">
          {{ titulo() }}
        </h2>
      </header>
    }
    @if (carregando()) {
      <section class="otz-card">
        <div class="otz-estado" aria-busy="true">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
          <p class="otz-estado__titulo">Carregando serviço</p>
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
          <p class="otz-estado__titulo">Não conseguimos carregar o serviço</p>
          <p class="otz-estado__texto">{{ mensagem }}</p>
          <div class="otz-secao__acoes servico__acoes-estado">
            @if (idNumerico() !== null) {
              <button class="otz-botao otz-botao--secundario" type="button" (click)="tentarDeNovo()">
                Tentar de novo
              </button>
            }
            <a class="otz-botao otz-botao--secundario" routerLink="/servicos">Voltar à lista</a>
          </div>
        </div>
      </section>
    } @else {
      <form
        class="servico__form"
        novalidate
        aria-labelledby="titulo-servico"
        [attr.aria-busy]="ocupado() ? 'true' : null"
        (submit)="$event.preventDefault(); salvar()"
      >
        <header class="otz-cabecalho-pagina">
          <div class="servico__cabecalho-texto">
            <h2
              class="otz-cabecalho-pagina__titulo servico__titulo"
              id="titulo-servico"
              tabindex="-1"
            >
              {{ titulo() }}
            </h2>
            <p class="otz-cabecalho-pagina__subtitulo">
              Serviço · nome, endereço que recebe, cabeçalhos e situação.
              <a class="servico__link" routerLink="/servicos">Voltar para Serviços</a>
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
                  id="servico-descartar"
                  type="button"
                  [disabled]="ocupado()"
                  (click)="descartar()"
                >
                  <i class="pi pi-undo" aria-hidden="true"></i>Descartar alterações
                </button>
              }
              <button
                class="otz-botao"
                id="servico-salvar"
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
          <app-como-funciona chave="servicos.comoFunciona" />
        </section>

        <section class="otz-card" aria-labelledby="servico-titulo-dados">
          <div class="otz-secao__cabecalho">
            <h2 class="otz-secao__titulo" id="servico-titulo-dados">Dados do serviço</h2>
          </div>
          <div class="servico__campos">
            <div class="otz-campo" [class.otz-campo--invalido]="mostrarErro(form.controls.nome)">
              <div class="servico__rotulo servico__rotulo--campo">
                <label class="otz-campo__rotulo" for="servico-nome">Nome</label>
                <span class="servico__contador" id="servico-nome-contador" aria-live="polite"
                  >{{ tamanhoNome() }}/{{ limiteNome }}</span
                >
              </div>
              <input
                class="otz-campo__controle"
                id="servico-nome"
                autocomplete="off"
                required
                [value]="form.controls.nome.value"
                [disabled]="form.controls.nome.disabled"
                [attr.aria-invalid]="mostrarErro(form.controls.nome) ? 'true' : null"
                [attr.aria-describedby]="
                  mostrarErro(form.controls.nome)
                    ? 'servico-nome-contador erro-nome'
                    : 'servico-nome-contador'
                "
                (input)="mudar(form.controls.nome, $event)"
                (blur)="form.controls.nome.markAsTouched()"
              />
              @if (mostrarErro(form.controls.nome)) {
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

            <div
              class="otz-campo"
              [class.otz-campo--invalido]="mostrarErro(form.controls.webhook_url)"
            >
              <div class="servico__rotulo">
                <label class="otz-campo__rotulo" for="servico-url">Endereço que recebe</label>
                <app-ajuda chave="servicos.url" />
              </div>
              <input
                class="otz-campo__controle"
                id="servico-url"
                type="url"
                autocomplete="off"
                spellcheck="false"
                required
                placeholder="https://exemplo.com/webhook"
                [value]="form.controls.webhook_url.value"
                [disabled]="form.controls.webhook_url.disabled"
                [attr.aria-invalid]="mostrarErro(form.controls.webhook_url) ? 'true' : null"
                [attr.aria-describedby]="mostrarErro(form.controls.webhook_url) ? 'erro-url' : null"
                (input)="mudar(form.controls.webhook_url, $event)"
                (blur)="form.controls.webhook_url.markAsTouched()"
              />
              @if (mostrarErro(form.controls.webhook_url)) {
                <p class="otz-campo__erro" id="erro-url">
                  <i class="pi pi-exclamation-circle" aria-hidden="true"></i>
                  @if (form.controls.webhook_url.hasError('required')) {
                    <span>Informe a URL.</span>
                  } @else {
                    <span>A URL deve começar com http:// ou https:// e não ter espaços.</span>
                  }
                </p>
              }
            </div>
          </div>
        </section>

        <section class="otz-card" aria-labelledby="servico-titulo-headers">
          <fieldset class="servico__headers">
            <!-- O nome do grupo é só "Cabeçalhos": o ícone de ajuda fica fora da legend. -->
            <legend class="otz-sr-only">Cabeçalhos</legend>
            <div class="otz-secao__cabecalho">
              <div class="servico__rotulo">
                <h2 class="otz-secao__titulo" id="servico-titulo-headers">Cabeçalhos</h2>
                <app-ajuda chave="servicos.headers" />
              </div>
              @if (podeEditar() && headers.length) {
                <div class="otz-secao__acoes">
                  <button
                    class="otz-botao otz-botao--secundario"
                    id="servico-adicionar-header"
                    type="button"
                    (click)="adicionarHeader()"
                  >
                    <i class="pi pi-plus" aria-hidden="true"></i>Adicionar header
                  </button>
                </div>
              }
            </div>
            @if (!headers.length) {
              <div class="otz-estado">
                <img
                  class="otz-estado__ilustracao"
                  [src]="ilustracoes + '/empty-state.svg'"
                  alt=""
                />
                <p class="otz-estado__titulo">Nenhum header</p>
                <p class="otz-estado__texto">
                  Adicione um se o endereço pedir autenticação, como Authorization.
                </p>
                @if (podeEditar()) {
                  <button
                    class="otz-botao otz-botao--secundario"
                    id="servico-adicionar-header"
                    type="button"
                    (click)="adicionarHeader()"
                  >
                    <i class="pi pi-plus" aria-hidden="true"></i>Adicionar header
                  </button>
                }
              </div>
            } @else {
              <div class="otz-tabela-rolagem servico__rolagem">
                <table class="otz-tabela otz-tabela--compacta" aria-label="Cabeçalhos enviados">
                  <thead>
                    <tr>
                      <th scope="col">Nome</th>
                      <th scope="col">Valor</th>
                      @if (podeEditar()) {
                        <th scope="col"><span class="otz-sr-only">Ações</span></th>
                      }
                    </tr>
                  </thead>
                  <tbody>
                    @for (linha of headers.controls; track linha; let i = $index) {
                      <tr>
                        <td class="servico__celula-chave">
                          <div
                            class="otz-campo"
                            [class.otz-campo--invalido]="chaveInvalida(linha)"
                          >
                            <input
                              class="otz-campo__controle servico__chave"
                              [id]="'servico-header-nome-' + (i + 1)"
                              autocomplete="off"
                              spellcheck="false"
                              placeholder="Authorization"
                              [attr.aria-label]="'Nome do header ' + (i + 1)"
                              [attr.aria-invalid]="chaveInvalida(linha) ? 'true' : null"
                              [attr.aria-describedby]="descricaoChave(linha, i)"
                              [value]="linha.controls.chave.value"
                              [disabled]="linha.controls.chave.disabled"
                              (input)="mudar(linha.controls.chave, $event)"
                              (blur)="linha.controls.chave.markAsTouched()"
                            />
                            @if (mostrarErro(linha.controls.chave)) {
                              <p class="otz-campo__erro" [id]="'erro-header-' + (i + 1)">
                                <i class="pi pi-exclamation-circle" aria-hidden="true"></i
                                ><span>Informe o nome.</span>
                              </p>
                            }
                          </div>
                        </td>
                        <td class="servico__celula-valor">
                          <div class="otz-campo">
                            <!-- type="text" com máscara via CSS: um type="password" faria o navegador
                                 autopreencher a senha do painel aqui e oferecer salvar o segredo. -->
                            <input
                              class="otz-campo__controle servico__valor"
                              type="text"
                              autocomplete="off"
                              spellcheck="false"
                              data-1p-ignore
                              data-lpignore="true"
                              data-form-type="other"
                              [class.servico__valor-oculto]="!visiveis().has(linha)"
                              [attr.aria-label]="
                                'Valor do header ' +
                                (i + 1) +
                                (visiveis().has(linha) ? '' : ' (oculto)')
                              "
                              [value]="linha.controls.valor.value"
                              [disabled]="linha.controls.valor.disabled"
                              (input)="mudar(linha.controls.valor, $event)"
                              (blur)="linha.controls.valor.markAsTouched()"
                            />
                          </div>
                        </td>
                        <!-- Com só ver, o servidor nem manda os valores: não há o que mostrar -->
                        @if (podeEditar()) {
                          <td class="servico__celula-acoes">
                            <button
                              class="otz-botao otz-botao--icone"
                              type="button"
                              [attr.aria-label]="
                                visiveis().has(linha) ? 'Ocultar valor' : 'Mostrar valor'
                              "
                              (click)="alternarVisivel(linha)"
                            >
                              <i
                                class="pi"
                                [class.pi-eye]="!visiveis().has(linha)"
                                [class.pi-eye-slash]="visiveis().has(linha)"
                                aria-hidden="true"
                              ></i>
                            </button>
                            <button
                              class="otz-botao otz-botao--icone"
                              type="button"
                              aria-label="Remover header"
                              (click)="removerHeader(i)"
                            >
                              <i class="pi pi-times" aria-hidden="true"></i>
                            </button>
                          </td>
                        }
                      </tr>
                    }
                  </tbody>
                </table>
              </div>
            }
            @if (chaveRepetida(); as repetida) {
              <p class="otz-campo__erro servico__repetido" id="servico-erro-header-repetido" role="alert">
                <i class="pi pi-exclamation-circle" aria-hidden="true"></i
                ><span
                  >O header <code class="servico__token">{{ repetida }}</code> aparece duas vezes.
                  Remova um deles ou mude o nome.</span
                >
              </p>
            }
          </fieldset>
        </section>

        <section class="otz-card" aria-labelledby="servico-titulo-situacao">
          <div class="otz-secao__cabecalho">
            <h2 class="otz-secao__titulo" id="servico-titulo-situacao">Situação</h2>
          </div>
          <div
            class="otz-segmentado servico__segmentado"
            role="group"
            aria-labelledby="servico-titulo-situacao"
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
          <label class="servico__rede">
            <input
              id="servico-rede-interna"
              type="checkbox"
              [checked]="form.controls.permite_rede_interna.value"
              [disabled]="form.controls.permite_rede_interna.disabled"
              (change)="mudarRedeInterna($event)"
            />
            <span>Permitir endereço da rede interna (só o administrador)</span>
          </label>
          <p class="otz-campo__ajuda">
            Por padrão o painel recusa endereços internos (localhost, redes privadas, metadados de nuvem), para que
            um serviço não alcance o que só o servidor enxerga. Libere só para um serviço seu, em outro container.
          </p>
        </section>
      </form>

      @if (podeEditar()) {
        <section class="otz-card" aria-labelledby="titulo-teste">
          <div class="otz-secao__cabecalho">
            <h2 class="otz-secao__titulo" id="titulo-teste">Testar envio</h2>
            <div class="otz-secao__acoes">
              <button
                class="otz-botao otz-botao--secundario"
                id="servico-testar"
                type="button"
                [disabled]="testando() || ocupado()"
                [attr.aria-busy]="testando() ? 'true' : null"
                (click)="testar()"
              >
                @if (testando()) {
                  <i class="pi pi-spin pi-spinner" aria-hidden="true"></i>Testando…
                } @else {
                  <i class="pi pi-send" aria-hidden="true"></i>Testar
                }
              </button>
              <app-ajuda chave="servicos.testar" />
            </div>
          </div>
          <p class="servico__texto">
            Envia uma requisição de teste para o endereço e os cabeçalhos que estão no formulário, sem salvar.
          </p>
          @if (testando()) {
            <p class="servico__apoio" role="status">Testando envio…</p>
          }
          @if (resultado(); as r) {
            <div class="servico__resultado" id="servico-resultado" tabindex="-1" [attr.data-ok]="r.ok">
              @if (r.ok) {
                <div class="otz-mensagem otz-mensagem--sucesso" role="status">
                  <i class="pi pi-check-circle" aria-hidden="true"></i
                  ><span
                    >Respondeu <span class="otz-num">{{ r.status ?? '—' }}</span>{{ frase(r.status) }}
                    @if (r.tempo_ms != null) {
                      em <span class="otz-num">{{ tempoDoTeste(r.tempo_ms) }}</span> ms
                    }</span
                  >
                </div>
              } @else {
                <div class="otz-mensagem otz-mensagem--erro" role="status">
                  <i class="pi pi-times-circle" aria-hidden="true"></i
                  ><span
                    >{{ r.status === null ? 'Não houve resposta' : 'Respondeu com erro ' + r.status + frase(r.status) }}
                    @if (r.tempo_ms != null) {
                      em <span class="otz-num">{{ tempoDoTeste(r.tempo_ms) }}</span> ms
                    }</span
                  >
                </div>
              }
              @if (r.erro) {
                <p class="servico__erro-teste">{{ r.erro }}</p>
              }
              @if (r.corpo) {
                <pre class="servico__corpo" tabindex="0" aria-label="Corpo da resposta">{{
                  corpoResumido()
                }}</pre>
              } @else if (!r.erro) {
                <p class="servico__apoio">Resposta sem corpo.</p>
              }
              <div>
                <button
                  class="otz-botao otz-botao--secundario"
                  type="button"
                  (click)="fecharResultado()"
                >
                  Fechar resultado
                </button>
              </div>
            </div>
          }
        </section>
      }

      @if (!novo() && servicoAtual() && podeEditar()) {
        <section class="otz-card" aria-labelledby="servico-titulo-mais">
          <div class="otz-secao__cabecalho">
            <h2 class="otz-secao__titulo" id="servico-titulo-mais">Mais ações</h2>
          </div>
          <div class="otz-secao__acoes">
            <button
              class="otz-botao otz-botao--secundario"
              id="servico-apagar"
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
        </section>
      }
    }
  `,
})
export class ServicoEditorPage implements ComAlteracoesPendentes {
  private readonly servico = inject(ServicosService);
  private readonly router = inject(Router);
  private readonly confirmacao = inject(Confirmacao);
  private readonly avisos = inject(Avisos);
  private readonly fb = inject(FormBuilder).nonNullable;
  private readonly euService = inject(EuService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly cdr = inject(ChangeDetectorRef);
  protected readonly podeEditar = computed(() => this.euService.podeEditar('servicos'));
  protected readonly limiteNome = LIMITE_NOME;
  protected readonly ilustracoes = ILUSTRACOES;
  protected readonly tempoDoTeste = tempoDoTeste;

  // Parâmetro :id da rota (ausente em /servicos/novo).
  readonly id = input<string>();

  protected readonly novo = computed(() => !this.id());
  protected readonly servicoAtual = signal<Servico | null>(null);
  protected readonly carregando = signal(false);
  protected readonly erroCarga = signal<string | null>(null);
  // O pedido em voo: dá o texto do botão da ação e desabilita os outros.
  protected readonly acaoEmCurso = signal<AcaoServico | null>(null);
  // O teste em voo também bloqueia Salvar, Descartar e Apagar (decisão 3, editores 5).
  protected readonly ocupado = computed(() => this.acaoEmCurso() !== null || this.testando());
  protected readonly testando = signal(false);
  protected readonly resultado = signal<ResultadoTeste | null>(null);
  protected readonly visiveis = signal(new Set<LinhaHeader>());
  // O segundo de dois cliques rápidos chega antes de o diálogo cobrir o botão.
  private dialogoAberto = false;
  private dialogo?: Subscription;
  // Navegação do painel (link, Novo, criar) pede o foco no título ao fim da carga.
  private focarNaCarga = false;

  protected readonly titulo = computed(() =>
    this.novo() ? 'Novo serviço' : (this.servicoAtual()?.nome ?? 'Serviço'),
  );

  protected readonly corpoResumido = computed(() => {
    const corpo = this.resultado()?.corpo ?? '';
    if (corpo.length <= LIMITE_CORPO) return corpo;
    // Cortar no meio de um par surrogate deixaria meio emoji solto na tela.
    const alto = /[\uD800-\uDBFF]/.test(corpo[LIMITE_CORPO - 1]);
    return `${corpo.slice(0, alto ? LIMITE_CORPO - 1 : LIMITE_CORPO)}\n… (truncado)`;
  });

  protected readonly form = this.fb.group({
    nome: ['', [obrigatorioSemEspacos, maximoCaracteres(LIMITE_NOME)]],
    webhook_url: ['', [Validators.required, Validators.pattern(/^https?:\/\/\S+$/i)]],
    headers: this.fb.array<LinhaHeader>([], chavesUnicas),
    ativo: [true],
    permite_rede_interna: [false],
  });

  // /servicos/1 → /servicos/2 reaproveita o componente. Cada troca (e a destruição) abre uma nova
  // visita: resposta de carga, salvamento, teste ou exclusão de outra visita não mexe nesta tela.
  private visita = 0;
  private carga?: Subscription;

  protected tamanhoNome(): number {
    return tamanhoEmCaracteres(this.form.controls.nome.value);
  }

  protected get headers(): FormArray<LinhaHeader> {
    return this.form.controls.headers;
  }

  constructor() {
    // OnPush: sem as diretivas de formulário, quem avisa a view das mudanças do modelo (valor,
    // validade, sujo, tocado, habilitado) é o próprio FormGroup.
    this.form.events.pipe(takeUntilDestroyed()).subscribe(() => this.cdr.markForCheck());
    // Spec 41 D3: o /api/eu pode chegar depois do serviço; a liberação habilita quando o dono for conhecido
    effect(() => {
      const dono = this.euService.master();
      untracked(() => {
        const controle = this.form.controls.permite_rede_interna;
        if (dono && this.podeEditar()) controle.enable({ emitEvent: false });
        else controle.disable({ emitEvent: false });
        this.cdr.markForCheck();
      });
    });
    effect(() => {
      this.id();
      untracked(() => {
        this.visita++;
        this.acaoEmCurso.set(null);
        this.testando.set(false);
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

  // Erro de campo só depois que a pessoa mexeu nele.
  protected mostrarErro(controle: AbstractControl): boolean {
    return controle.invalid && (controle.touched || controle.dirty);
  }

  // A chave aparada e minúscula que aparece duas vezes (o erro do FormArray).
  protected chaveRepetida(): string | null {
    return this.headers.hasError('chaveRepetida') ? this.headers.getError('chaveRepetida') : null;
  }

  private repetidaNa(linha: LinhaHeader): boolean {
    const repetida = this.chaveRepetida();
    return repetida !== null && linha.controls.chave.value.trim().toLowerCase() === repetida;
  }

  protected chaveInvalida(linha: LinhaHeader): boolean {
    return this.mostrarErro(linha.controls.chave) || this.repetidaNa(linha);
  }

  protected descricaoChave(linha: LinhaHeader, i: number): string | null {
    if (this.mostrarErro(linha.controls.chave)) return `erro-header-${i + 1}`;
    if (this.repetidaNa(linha)) return 'servico-erro-header-repetido';
    return null;
  }

  carregar(): void {
    const id = this.idNumerico();
    const visita = this.visita;
    this.carga?.unsubscribe();
    this.servicoAtual.set(null);
    this.resultado.set(null);
    this.erroCarga.set(null);
    this.carregando.set(false);
    // Erro na carga do 2 não pode deixar o form sujo com dados do 1 (o guard perguntaria à toa).
    this.preencher(null);
    if (id === null) {
      if (this.id()) {
        this.erroCarga.set('Serviço não encontrado: o endereço não tem um número de serviço válido.');
      } else {
        // /servicos/novo abre sem pedido.
        this.focarTituloDaCarga();
      }
      return;
    }
    this.carregando.set(true);
    this.carga = this.servico
      .obter(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (s) => {
          if (visita !== this.visita) return;
          this.servicoAtual.set(s);
          this.preencher(s);
          this.carregando.set(false);
          this.focarTituloDaCarga();
        },
        error: (e: unknown) => {
          if (visita !== this.visita) return;
          this.carregando.set(false);
          this.erroCarga.set(mensagemErro(e, 'Não foi possível carregar o serviço.'));
          this.focarTituloDaCarga();
        },
      });
  }

  protected tentarDeNovo(): void {
    // O botão some durante a carga: o foco fica no título, que existe em todos os estados.
    this.focarNaCarga = true;
    this.carregar();
    this.focar('#titulo-servico');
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

  protected mudarRedeInterna(evento: Event): void {
    const controle = this.form.controls.permite_rede_interna;
    if (controle.disabled) return;
    controle.setValue((evento.target as HTMLInputElement).checked);
    controle.markAsDirty();
  }

  protected descartar(): void {
    if (this.ocupado()) return;
    this.preencher(this.servicoAtual());
    // O botão some com o formulário limpo.
    this.recuperarFoco('#titulo-servico');
  }

  protected adicionarHeader(): void {
    this.headers.push(this.novaLinha('', ''));
    this.headers.markAsDirty();
    this.focar(`#servico-header-nome-${this.headers.length}`);
  }

  protected removerHeader(i: number): void {
    const linha = this.headers.at(i);
    this.headers.removeAt(i);
    this.headers.markAsDirty();
    this.visiveis.update((v) => {
      const novo = new Set(v);
      novo.delete(linha);
      return novo;
    });
    // A linha que ficou no lugar, senão a anterior, senão o "Adicionar header" do estado vazio.
    if (this.headers.length > i) this.focar(`#servico-header-nome-${i + 1}`);
    else if (i > 0) this.focar(`#servico-header-nome-${i}`);
    else this.focar('#servico-adicionar-header');
  }

  protected alternarVisivel(linha: LinhaHeader): void {
    this.visiveis.update((v) => {
      const novo = new Set(v);
      if (!novo.delete(linha)) novo.add(linha);
      return novo;
    });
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
    const v = this.form.getRawValue();
    const dados: ServicoEntrada = {
      nome: v.nome.trim(),
      webhook_url: v.webhook_url.trim(),
      headers: Object.fromEntries(v.headers.map((h) => [h.chave.trim(), h.valor.trim()])),
      ativo: v.ativo,
      // Só o administrador muda; para os outros o servidor ignora e o campo fica só leitura
      ...(this.euService.master() ? { permite_rede_interna: v.permite_rede_interna } : {}),
    };
    const id = this.idNumerico();
    const visita = this.visita;
    this.acaoEmCurso.set('salvar');
    const pedido = id === null ? this.servico.criar(dados) : this.servico.salvar(id, dados);
    pedido.subscribe({
      next: (s) => {
        if (visita !== this.visita) {
          this.avisos.sucesso(`${s.nome}: Serviço salvo.`);
          return;
        }
        this.acaoEmCurso.set(null);
        this.avisos.sucesso('Serviço salvo.');
        if (id === null) {
          // Já está salvo: sair de /servicos/novo não pode perguntar se descarta.
          this.form.markAsPristine();
          void this.router.navigate(['/servicos', s.id], {
            replaceUrl: true,
            state: { focarTitulo: true },
          });
        } else {
          this.servicoAtual.set(s);
          this.preencher(s);
          this.recuperarFoco('#titulo-servico');
        }
      },
      error: (e: unknown) => {
        if (visita !== this.visita) {
          this.avisos.erro(e, `${dados.nome}: Não foi possível salvar o serviço.`);
          return;
        }
        this.acaoEmCurso.set(null);
        this.avisos.erro(e, 'Não foi possível salvar o serviço.');
        this.recuperarFoco('#servico-salvar', '#titulo-servico');
      },
    });
  }

  protected readonly frase = fraseDoStatus;

  // Spec 40, D7: testa com o que está no formulário, salvo ou não; o servidor não grava nada.
  protected testar(): void {
    if (this.testando() || this.ocupado()) return;
    const url = this.form.controls.webhook_url;
    if (url.invalid) {
      url.markAsTouched();
      if (this.destroyRef.destroyed) return;
      afterNextRender(
        { write: () => avisarPrimeiroErro(this.avisos, this.form, this.host.nativeElement) },
        { injector: this.injector },
      );
      return;
    }
    const v = this.form.getRawValue();
    const visita = this.visita;
    this.testando.set(true);
    this.resultado.set(null);
    this.servico
      .testarSemSalvar({
        nome: v.nome.trim(),
        webhook_url: v.webhook_url.trim(),
        headers: Object.fromEntries(
          v.headers.filter((h) => h.chave.trim()).map((h) => [h.chave.trim(), h.valor.trim()]),
        ),
        ...(this.euService.master() ? { permite_rede_interna: v.permite_rede_interna } : {}),
      })
      .subscribe({
      next: (r) => {
        if (visita !== this.visita) return;
        this.testando.set(false);
        this.resultado.set(r);
        this.focarResultado();
      },
      error: (e: unknown) => {
        if (visita !== this.visita) return;
        this.testando.set(false);
        this.avisos.erro(e, 'Não foi possível executar o teste.');
        this.recuperarFoco('#servico-testar', '#titulo-servico');
      },
    });
  }

  protected fecharResultado(): void {
    this.resultado.set(null);
    this.focar('#servico-testar');
  }

  protected excluir(): void {
    const s = this.servicoAtual();
    if (!s || this.ocupado() || this.dialogoAberto) return;
    const visita = this.visita;
    this.dialogoAberto = true;
    this.dialogo = this.confirmacao
      .perguntar({
        titulo: 'Apagar serviço',
        mensagem: `Apagar o serviço "${s.nome}"? Esta ação não pode ser desfeita.`,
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
        this.servico.excluir(s.id).subscribe({
          next: () => {
            if (visita !== this.visita) {
              this.avisos.sucesso(`${s.nome}: Serviço apagado.`);
              return;
            }
            this.acaoEmCurso.set(null);
            this.avisos.sucesso('Serviço apagado.');
            // O serviço não existe mais: o que estava sem salvar não tem para onde ir.
            this.form.markAsPristine();
            void this.router.navigate(['/servicos']).then((navegou) => {
              // A lista fica montada: quem apaga sempre pode criar.
              if (navegou) document.getElementById('servicos-novo')?.focus();
            });
          },
          error: (e: unknown) => {
            // 409: ainda é destino de alguma conversa; o detail do backend diz quais e o que fazer.
            const mesma = visita === this.visita;
            if (mesma) this.acaoEmCurso.set(null);
            const prefixo = mesma ? '' : `${s.nome}: `;
            this.avisos.erro(e, `${prefixo}Não foi possível apagar o serviço.`);
            if (mesma) this.recuperarFoco('#servico-apagar', '#titulo-servico');
          },
        });
      });
  }

  protected preencher(s: Servico | null): void {
    this.headers.clear();
    for (const [chave, valor] of Object.entries(s?.headers ?? {})) {
      this.headers.push(this.novaLinha(chave, valor));
    }
    this.visiveis.set(new Set());
    this.form.reset({
      nome: s?.nome ?? '',
      webhook_url: s?.webhook_url ?? '',
      ativo: s?.ativo ?? true,
      permite_rede_interna: s?.permite_rede_interna ?? false,
    });
    // Spec 41 D3: só o administrador muda a liberação; para os outros é só leitura
    if (!this.euService.master()) this.form.controls.permite_rede_interna.disable({ emitEvent: false });
    // Spec 13: com só ver, todos os campos ficam só leitura (as linhas novas nascem habilitadas)
    if (!this.podeEditar()) this.form.disable({ emitEvent: false });
    this.cdr.markForCheck();
  }

  private novaLinha(chave: string, valor: string): LinhaHeader {
    return this.fb.group({
      chave: [chave, obrigatorioSemEspacos],
      valor: [valor],
    });
  }

  protected idNumerico(): number | null {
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
    this.focar('#titulo-servico');
  }

  // O resultado chegou: se o foco estava no Testar (desabilitado durante o teste) ou caiu no body,
  // vai para o resultado.
  private focarResultado(): void {
    if (this.destroyRef.destroyed) return;
    afterNextRender(
      {
        write: () => {
          const ativo = document.activeElement;
          if (ativo && ativo !== document.body && ativo.isConnected && ativo.id !== 'servico-testar') {
            return;
          }
          this.host.nativeElement.querySelector<HTMLElement>('#servico-resultado')?.focus();
        },
      },
      { injector: this.injector },
    );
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
