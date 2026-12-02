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
  input,
  signal,
} from '@angular/core';
import { DatePipe } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable } from 'rxjs';
import {
  FuncaoDoCatalogo,
  FuncaoPainel,
  NivelNaGrade,
  NivelPermissao,
  UsuarioEntrada,
  UsuarioPainel,
} from '../core/api';
import { EuService } from '../core/eu.service';
import { Confirmacao, PerguntaConfirmacao } from '../shared/confirmacao';
import { AjudaImports, ChaveAjuda } from '../shared/ajuda';
import { Avisos } from '../shared/avisos';
import { ComAlteracoesPendentes } from '../shared/alteracoes-pendentes.guard';
import { avisarPrimeiroErro } from '../shared/foco-erro';
import { UsuariosService } from './usuarios.service';

// LOGIN_VALIDO do backend (rotas.py): de 3 a 60 caracteres ASCII; o servidor apara e passa para
// minúsculas.
const LOGIN_VALIDO = /^\s*[A-Za-z0-9._@-]{3,60}\s*$/;
const LIMITE_NOME = 100;

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

// A descrição de cada função, no catálogo de ajuda (spec 11): a grade mostra a do perfil.
const DESCRICAO: Record<FuncaoPainel, ChaveAjuda> = {
  numeros: 'usuarios.funcao.numeros',
  conversas: 'usuarios.funcao.conversas',
  agentes: 'usuarios.funcao.agentes',
  servicos: 'usuarios.funcao.servicos',
  custos: 'usuarios.funcao.custos',
  admins_whatsapp: 'usuarios.funcao.admins_whatsapp',
  atendimento_indicadores: 'usuarios.funcao.atendimento_indicadores',
  atendimento_conversas: 'usuarios.funcao.atendimento_conversas',
  atendimento_fila: 'usuarios.funcao.atendimento_fila',
  atendimento_sombra: 'usuarios.funcao.atendimento_sombra',
  atendimento_config: 'usuarios.funcao.atendimento_config',
  atendimento_bloqueios: 'usuarios.funcao.atendimento_bloqueios',
  atendimento_envio: 'usuarios.funcao.atendimento_envio',
  atendimento_envio_massa: 'usuarios.funcao.atendimento_envio_massa',
  atendimento_exclusao: 'usuarios.funcao.atendimento_exclusao',
  atendimento_integracao: 'usuarios.funcao.atendimento_integracao',
  atendimento_assistente: 'usuarios.funcao.atendimento_assistente',
  cliente_config: 'usuarios.funcao.cliente_config',
  cliente_equipe: 'usuarios.funcao.cliente_equipe',
  agenda: 'usuarios.funcao.agenda',
  logs: 'usuarios.funcao.logs',
};

// Spec 29: onde a mesma função tem outra descrição no ATENDIMENTO
const DESCRICAO_NO_ATENDIMENTO: Partial<Record<FuncaoPainel, ChaveAjuda>> = {
  conversas: 'usuarios.funcao.conversas_tecnico',
};

const PERGUNTA_DESCARTE: PerguntaConfirmacao = {
  titulo: 'Descartar alterações?',
  mensagem: 'Há alterações que ainda não foram salvas. Se continuar, elas se perdem.',
  confirmar: 'Descartar e continuar',
  cancelar: 'Continuar editando',
};

const ROTULO_NIVEL: Record<NivelNaGrade, string> = {
  nenhum: 'Nenhum',
  ver: 'Ver',
  editar: 'Editar',
};

type Grade = Partial<Record<FuncaoPainel, NivelNaGrade>>;
type AcaoUsuario = 'salvar' | 'redefinir' | 'excluir';

// Spec 13: só o administrador. Lista e cadastro lado a lado, sem mudar a URL. Spec 23: design system.
// TODO(design-system): grade de permissões (docs/pendencias.md, seção 10).
// TODO(design-system): interruptor liga/desliga (docs/pendencias.md, seção 10).
@Component({
  selector: 'app-usuarios-page',
  imports: [DatePipe, AjudaImports],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './usuarios.page.css',
  host: { '(window:beforeunload)': 'avisarAoFecharAba($event)' },
  template: `
    <header class="otz-cabecalho-pagina">
      @if (!embutida()) {
        <div>
          <h1 class="otz-cabecalho-pagina__titulo">Usuários</h1>
          <p class="otz-cabecalho-pagina__subtitulo">
            Cadastre quem usa este painel e escolha o que cada pessoa vê e edita.
          </p>
        </div>
      }
      <div class="otz-cabecalho-pagina__acoes">
        <button class="otz-botao" id="usuarios-novo" type="button" (click)="novo()">
          <i class="pi pi-plus" aria-hidden="true"></i>Novo usuário
        </button>
      </div>
    </header>

    <div class="otz-grade">
      <section class="otz-card" aria-labelledby="titulo-usuarios">
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="titulo-usuarios" tabindex="-1">Usuários do painel</h2>
          @if (servico.lista().length) {
            <div class="otz-secao__contadores">
              <span class="otz-tag otz-tag--neutra">{{ contagem() }}</span>
            </div>
          }
        </div>
        @if (servico.carregando() && !servico.lista().length) {
          <div class="otz-estado" aria-busy="true">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
            <p class="otz-estado__titulo">Carregando os usuários</p>
            <span class="otz-esqueleto otz-esqueleto--titulo"></span>
            <span class="otz-esqueleto"></span>
            <span class="otz-esqueleto"></span>
            <span class="otz-esqueleto otz-esqueleto--bloco"></span>
          </div>
        } @else if (servico.erro(); as mensagem) {
          <div class="otz-estado" role="alert">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/generic-system-error.svg'" alt="" />
            <p class="otz-estado__titulo">Não conseguimos carregar os usuários</p>
            <p class="otz-estado__texto">{{ mensagem }}</p>
            <button class="otz-botao otz-botao--secundario" type="button" (click)="tentarLista()">
              Tentar de novo
            </button>
          </div>
        } @else if (!servico.lista().length) {
          <div class="otz-estado">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
            <p class="otz-estado__titulo">Nenhum usuário ainda</p>
            <p class="otz-estado__texto">Cadastre quem vai usar este painel além de você.</p>
            <button class="otz-botao" type="button" (click)="novo()">
              <i class="pi pi-plus" aria-hidden="true"></i>Novo usuário
            </button>
          </div>
        } @else {
          <div class="otz-tabela-rolagem usuarios__rolagem">
            <table class="otz-tabela otz-tabela--compacta" aria-labelledby="titulo-usuarios">
              <thead>
                <tr>
                  <th scope="col">Nome</th>
                  <th scope="col">Login</th>
                  <th scope="col">Situação</th>
                  <th scope="col">Último acesso</th>
                </tr>
              </thead>
              <tbody>
                @for (u of servico.lista(); track u.id) {
                  <tr [attr.data-usuario]="u.id">
                    <td class="usuarios__celula-nome">
                      <button
                        class="usuarios__nome"
                        type="button"
                        [attr.aria-current]="selecionado()?.id === u.id ? 'true' : null"
                        (click)="abrir(u)"
                      >
                        {{ u.nome }}
                      </button>
                    </td>
                    <td class="usuarios__celula-login"><code>{{ u.login }}</code></td>
                    <td>
                      @if (u.ativo) {
                        <span class="otz-tag otz-tag--concluido otz-tag--pequena" data-ativo="true">
                          <i class="pi pi-check-circle" aria-hidden="true"></i>Ativo
                        </span>
                      } @else {
                        <span class="otz-tag otz-tag--neutra otz-tag--pequena" data-ativo="false">
                          <i class="pi pi-ban" aria-hidden="true"></i>Inativo
                        </span>
                      }
                    </td>
                    <td class="usuarios__sem-quebra">
                      @if (u.ultimo_login_em) {
                        <span class="otz-num">{{ u.ultimo_login_em | date: 'dd/MM/yyyy HH:mm' }}</span>
                      } @else {
                        <em>Nunca entrou</em>
                      }
                    </td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        }
      </section>

      @if (editando()) {
        <section class="otz-card" aria-labelledby="titulo-usuario">
          <!-- Sem FormsModule: o ngModel poria classes ng-* fora do design system -->
          <form
            class="otz-grade usuarios__form"
            novalidate
            aria-labelledby="titulo-usuario"
            [attr.aria-busy]="ocupado() ? 'true' : null"
            (submit)="$event.preventDefault(); salvar()"
          >
            <div class="otz-secao__cabecalho">
              <h2 class="otz-secao__titulo usuarios__titulo" id="titulo-usuario" tabindex="-1">
                {{ selecionado()?.nome ?? 'Novo usuário' }}
              </h2>
              <div class="otz-secao__acoes">
                <button
                  class="otz-botao"
                  type="submit"
                  data-acao="salvar"
                  [disabled]="ocupado()"
                >
                  @if (acaoEmCurso() === 'salvar') {
                    <i class="pi pi-spin pi-spinner" aria-hidden="true"></i>Salvando…
                  } @else {
                    <i class="pi pi-check" aria-hidden="true"></i>Salvar
                  }
                </button>
                @if (selecionado()) {
                  <span class="usuarios__linha">
                    <button
                      class="otz-botao otz-botao--secundario"
                      type="button"
                      data-acao="redefinir"
                      [disabled]="ocupado()"
                      (click)="redefinir()"
                    >
                      @if (acaoEmCurso() === 'redefinir') {
                        <i class="pi pi-spin pi-spinner" aria-hidden="true"></i>Redefinindo…
                      } @else {
                        <i class="pi pi-key" aria-hidden="true"></i>Redefinir a senha
                      }
                    </button>
                    <app-ajuda chave="usuarios.redefinir" />
                  </span>
                  <button
                    class="otz-botao otz-botao--secundario"
                    type="button"
                    data-acao="excluir"
                    [disabled]="ocupado()"
                    (click)="excluir()"
                  >
                    @if (acaoEmCurso() === 'excluir') {
                      <i class="pi pi-spin pi-spinner" aria-hidden="true"></i>Excluindo…
                    } @else {
                      <i class="pi pi-trash" aria-hidden="true"></i>Excluir
                    }
                  </button>
                }
              </div>
            </div>

            <app-como-funciona chave="usuarios.comoFunciona" />

            @if (senhaProvisoria(); as senha) {
              <div class="otz-mensagem otz-mensagem--info usuarios__senha" data-senha-provisoria>
                <i class="pi pi-info-circle" aria-hidden="true"></i>
                <div class="usuarios__senha-corpo">
                  <p class="usuarios__senha-titulo" id="usuarios-senha-titulo" tabindex="-1">
                    Senha provisória de <code>{{ loginDaSenha() }}</code>
                  </p>
                  <code class="usuarios__senha-valor" aria-describedby="apoio-provisoria">{{ senha }}</code>
                  <app-apoio id="apoio-provisoria" chave="usuarios.senhaProvisoria" />
                  <div class="otz-secao__acoes">
                    <button class="otz-botao otz-botao--secundario" type="button" (click)="copiar(senha)">
                      @if (copiada()) {
                        <i class="pi pi-check" aria-hidden="true"></i>Copiada
                      } @else {
                        <i class="pi pi-copy" aria-hidden="true"></i>Copiar
                      }
                    </button>
                    <button class="otz-botao" type="button" (click)="jaEntreguei()">Já entreguei</button>
                  </div>
                </div>
              </div>
            }

            <div class="otz-filtros">
              <div class="otz-campo" [class.otz-campo--invalido]="loginInvalido()">
                <label class="otz-campo__rotulo" for="usuario-login">Login</label>
                <input
                  class="otz-campo__controle"
                  id="usuario-login"
                  name="login"
                  autocomplete="off"
                  autocapitalize="none"
                  spellcheck="false"
                  maxlength="60"
                  required
                  [attr.aria-invalid]="loginInvalido() ? 'true' : null"
                  [attr.aria-describedby]="loginInvalido() ? 'erro-login' : null"
                  [value]="login()"
                  (input)="login.set(valorDe($event))"
                  (change)="login.set(valorDe($event))"
                />
                @if (loginInvalido()) {
                  <!-- Sem role="alert": o erro aparece a cada tecla -->
                  <p class="otz-campo__erro" id="erro-login">
                    <i class="pi pi-exclamation-circle" aria-hidden="true"></i
                    ><span
                      >De 3 a 60 caracteres: letras sem acento, dígitos e . _ &#64; - (maiúsculas viram
                      minúsculas).</span
                    >
                  </p>
                }
              </div>
              <div class="otz-campo" [class.otz-campo--invalido]="nomeInvalido()">
                <label class="otz-campo__rotulo" for="usuario-nome">Nome</label>
                <input
                  class="otz-campo__controle"
                  id="usuario-nome"
                  name="nome"
                  autocomplete="off"
                  required
                  [attr.maxlength]="limiteNome"
                  [attr.aria-invalid]="nomeInvalido() ? 'true' : null"
                  [attr.aria-describedby]="nomeInvalido() ? 'erro-nome' : null"
                  [value]="nome()"
                  (input)="nome.set(valorDe($event))"
                  (change)="nome.set(valorDe($event))"
                />
                @if (nomeInvalido()) {
                  <p class="otz-campo__erro" id="erro-nome">
                    <i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>Informe o nome.</span>
                  </p>
                }
              </div>
            </div>

            @if (selecionado()) {
              <div class="otz-campo">
                <span class="otz-campo__rotulo" id="usuarios-rotulo-ativo">Situação</span>
                <div class="usuarios__linha">
                  <div
                    class="otz-segmentado"
                    role="group"
                    aria-labelledby="usuarios-rotulo-ativo"
                    [attr.data-ativo]="ativo()"
                  >
                    <button
                      class="otz-segmentado__opcao"
                      type="button"
                      [attr.aria-pressed]="ativo()"
                      (click)="ativo.set(true)"
                    >
                      Ativo
                    </button>
                    <button
                      class="otz-segmentado__opcao"
                      type="button"
                      [attr.aria-pressed]="!ativo()"
                      (click)="ativo.set(false)"
                    >
                      Inativo
                    </button>
                  </div>
                  <app-ajuda chave="usuarios.ativo" />
                </div>
              </div>
            }

            <fieldset class="usuarios__permissoes">
              <!-- O nome do grupo é só "Permissões": o ícone de ajuda fica fora da legend. -->
              <legend class="otz-sr-only">Permissões</legend>
              <div class="otz-secao__cabecalho">
                <span class="usuarios__linha">
                  <span class="otz-secao__titulo" aria-hidden="true">Permissões</span>
                  <app-ajuda chave="usuarios.grade" />
                </span>
                <div class="otz-secao__acoes">
                  <button class="otz-botao otz-botao--secundario" type="button" (click)="preencher('ver')">
                    Tudo ver
                  </button>
                  <button class="otz-botao otz-botao--secundario" type="button" (click)="preencher('editar')">
                    Tudo editar
                  </button>
                </div>
              </div>
              @if (!funcoes().length) {
                @if (euService.carregando()) {
                  <div
                    class="otz-mensagem otz-mensagem--info"
                    id="usuarios-catalogo"
                    role="status"
                    aria-busy="true"
                    tabindex="-1"
                  >
                    <i class="pi pi-spin pi-spinner" aria-hidden="true"></i
                    ><span>Carregando as funções deste painel…</span>
                  </div>
                } @else {
                  <div
                    class="otz-mensagem otz-mensagem--alerta usuarios__catalogo"
                    id="usuarios-catalogo"
                    role="status"
                    tabindex="-1"
                  >
                    <i class="pi pi-exclamation-triangle" aria-hidden="true"></i
                    ><span>As funções deste painel não carregaram.</span>
                    <button class="otz-botao otz-botao--secundario" type="button" (click)="tentarFuncoes()">
                      Tentar de novo
                    </button>
                  </div>
                }
              }
              <div class="otz-tabela-rolagem usuarios__rolagem">
                <table class="otz-tabela otz-tabela--compacta" aria-label="Grade de permissões">
                  <thead>
                    <tr>
                      <th scope="col">Função</th>
                      <th scope="col">O que inclui</th>
                      <th scope="col">Nível</th>
                    </tr>
                  </thead>
                  <tbody>
                    @for (f of funcoes(); track f.funcao) {
                      <tr>
                        <th scope="row" class="usuarios__funcao" [id]="'rotulo-' + f.funcao">{{ f.rotulo }}</th>
                        <td class="usuarios__descricao">
                          @if (descricao(f.funcao); as chave) {
                            <app-apoio [id]="'descricao-' + f.funcao" [chave]="chave" />
                          }
                        </td>
                        <td>
                          <div
                            class="otz-segmentado"
                            role="group"
                            [attr.aria-labelledby]="'rotulo-' + f.funcao"
                            [attr.aria-describedby]="descricao(f.funcao) ? 'descricao-' + f.funcao : null"
                            [attr.data-funcao]="f.funcao"
                          >
                            @for (n of niveisDaGrade; track n) {
                              <button
                                class="otz-segmentado__opcao"
                                type="button"
                                [attr.aria-pressed]="nivel(f.funcao) === n"
                                [attr.data-nivel]="n"
                                [disabled]="!concedivel(f, n)"
                                (click)="mudar(f.funcao, n)"
                              >
                                {{ rotuloNivel(n) }}
                              </button>
                            }
                          </div>
                        </td>
                      </tr>
                    }
                  </tbody>
                </table>
              </div>
            </fieldset>
          </form>
        </section>
      } @else if (servico.lista().length) {
        <section class="otz-card" aria-label="Cadastro">
          <p class="usuarios__escolha">Escolha um usuário na lista ou cadastre um novo.</p>
        </section>
      }
    </div>
  `,
})
export class UsuariosPage implements OnInit, ComAlteracoesPendentes {
  // Spec U5, U24: dentro da tela Pessoas a seção tem o título dela; aqui some só o título da página (o botão "Novo usuário" fica)
  readonly embutida = input(false);
  protected readonly servico = inject(UsuariosService);
  protected readonly euService = inject(EuService);
  private readonly avisos = inject(Avisos);
  private readonly confirmacao = inject(Confirmacao);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  protected readonly ilustracoes = ILUSTRACOES;
  protected readonly limiteNome = LIMITE_NOME;
  protected readonly niveisDaGrade: NivelNaGrade[] = ['nenhum', 'ver', 'editar'];

  protected readonly editando = signal(false);
  protected readonly selecionado = signal<UsuarioPainel | null>(null);
  protected readonly login = signal('');
  protected readonly nome = signal('');
  protected readonly ativo = signal(true);
  protected readonly grade = signal<Grade>({});
  // O pedido em voo: dá o texto do botão da ação e desabilita os outros.
  protected readonly acaoEmCurso = signal<AcaoUsuario | null>(null);
  protected readonly ocupado = computed(() => this.acaoEmCurso() !== null);
  protected readonly senhaProvisoria = signal<string | null>(null);
  protected readonly loginDaSenha = signal('');
  protected readonly copiada = signal(false);
  // O segundo de dois cliques rápidos chega antes de o diálogo cobrir o botão.
  private dialogoAberto = false;

  // O catálogo de funções do perfil vem no /api/eu do administrador.
  protected readonly funcoes = computed<FuncaoDoCatalogo[]>(
    () => this.euService.eu()?.funcoes ?? [],
  );

  protected readonly contagem = computed(() => {
    const n = this.servico.lista().length;
    return n === 1 ? '1 usuário' : `${n} usuários`;
  });

  protected readonly loginNormalizado = computed(() => this.login().trim().toLowerCase());
  // Spec 37, D1: depois de um Salvar com erro, os campos vazios também ficam marcados.
  protected readonly tentouSalvar = signal(false);
  protected readonly loginInvalido = computed(
    () => (!!this.login() || this.tentouSalvar()) && !LOGIN_VALIDO.test(this.login()),
  );
  protected readonly nomeInvalido = computed(() => this.tentouSalvar() && !this.nome().trim());
  protected readonly valido = computed(
    () => LOGIN_VALIDO.test(this.login()) && !!this.nome().trim(),
  );

  ngOnInit(): void {
    this.servico.carregar();
    if (!this.funcoes().length) this.carregarFuncoes();
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  protected carregarFuncoes(): void {
    this.euService.carregar().subscribe();
  }

  protected tentarFuncoes(): void {
    this.carregarFuncoes();
    // O botão some enquanto o /api/eu está em voo: o foco fica na mensagem.
    this.focar('#usuarios-catalogo');
  }

  protected tentarLista(): void {
    this.servico.carregar();
    this.focar('#titulo-usuarios');
  }

  // hasOwn: a função vem do servidor e não pode casar com constructor, toString etc. do protótipo.
  protected descricao(funcao: string): ChaveAjuda | null {
    if (this.euService.eu()?.perfil === 'ATENDIMENTO' && Object.hasOwn(DESCRICAO_NO_ATENDIMENTO, funcao)) {
      return DESCRICAO_NO_ATENDIMENTO[funcao as FuncaoPainel] ?? null;
    }
    return Object.hasOwn(DESCRICAO, funcao) ? DESCRICAO[funcao as FuncaoPainel] : null;
  }

  protected rotuloNivel(n: string): string {
    return Object.hasOwn(ROTULO_NIVEL, n) ? ROTULO_NIVEL[n as NivelNaGrade] : n;
  }

  // Custos só tem ver; a exclusão de dados, só editar: o outro botão fica desabilitado.
  protected concedivel(f: FuncaoDoCatalogo, n: NivelNaGrade): boolean {
    return n === 'nenhum' || f.niveis.includes(n);
  }

  // hasOwn e chaves próprias (fromEntries, spread com chave computada): a função vem do servidor, e
  // constructor/toString não podem ler o protótipo nem __proto__ trocá-lo.
  protected nivel(funcao: FuncaoPainel): NivelNaGrade {
    const grade = this.grade();
    return Object.hasOwn(grade, funcao) ? (grade[funcao] ?? 'nenhum') : 'nenhum';
  }

  protected mudar(funcao: FuncaoPainel, nivel: NivelNaGrade): void {
    this.grade.update((g) => ({ ...g, [funcao]: nivel }));
  }

  // "Tudo ver" e "Tudo editar": o nível pedido onde a função tem. Sem ele, Tudo editar dá o maior
  // que ela tem (Custos fica em ver), e Tudo ver dá nenhum (a exclusão de dados só tem editar).
  protected preencher(nivel: NivelPermissao): void {
    this.grade.set(Object.fromEntries(this.funcoes().map((f) => [f.funcao, maisPerto(f.niveis, nivel)])));
  }

  // Spec 37, D3: o cadastro difere do que foi aberto (usuário) ou tem algo preenchido (novo).
  alteracoesPendentes(): boolean {
    if (!this.editando()) return false;
    const funcoes = this.funcoes().map((f) => f.funcao);
    const u = this.selecionado();
    if (!u) {
      return (
        this.login().trim() !== '' ||
        this.nome().trim() !== '' ||
        funcoes.some((f) => this.nivel(f) !== 'nenhum')
      );
    }
    const original = (f: FuncaoPainel): NivelNaGrade =>
      Object.hasOwn(u.permissoes, f) ? (u.permissoes[f] ?? 'nenhum') : 'nenhum';
    return (
      this.loginNormalizado() !== u.login ||
      this.nome().trim() !== u.nome ||
      this.ativo() !== u.ativo ||
      funcoes.some((f) => this.nivel(f) !== original(f))
    );
  }

  perguntarDescarte(pergunta: PerguntaConfirmacao): Observable<boolean> {
    return this.confirmacao.perguntar(pergunta);
  }

  protected avisarAoFecharAba(evento: BeforeUnloadEvent): void {
    if (this.alteracoesPendentes()) evento.preventDefault();
  }

  // Trocar de usuário (ou abrir um novo) com a grade alterada pede para descartar antes.
  private seguirSemPerder(seguir: () => void): void {
    if (!this.alteracoesPendentes()) {
      seguir();
      return;
    }
    if (this.dialogoAberto) return;
    this.dialogoAberto = true;
    this.confirmacao
      .perguntar(PERGUNTA_DESCARTE)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((ok) => {
        this.dialogoAberto = false;
        if (ok) seguir();
      });
  }

  protected novo(): void {
    this.seguirSemPerder(() => {
      this.selecionado.set(null);
      this.login.set('');
      this.nome.set('');
      this.ativo.set(true);
      this.grade.set({});
      this.tentouSalvar.set(false);
      this.editando.set(true);
      this.focar('#usuario-login');
    });
  }

  protected abrir(u: UsuarioPainel): void {
    if (this.selecionado()?.id === u.id && this.editando()) return;
    this.seguirSemPerder(() => this.preencherForm(u));
  }

  // A senha provisória fica na tela até a pessoa fechar o aviso ("Já entreguei"): ela diz de qual login é.
  private preencherForm(u: UsuarioPainel): void {
    this.selecionado.set(u);
    this.login.set(u.login);
    this.nome.set(u.nome);
    this.ativo.set(u.ativo);
    this.grade.set({ ...u.permissoes });
    this.tentouSalvar.set(false);
    this.editando.set(true);
  }

  protected jaEntreguei(): void {
    this.senhaProvisoria.set(null);
    this.focar('#titulo-usuario');
  }

  private entrada(): UsuarioEntrada {
    const permissoes: UsuarioEntrada['permissoes'] = Object.fromEntries(
      this.funcoes().map((f) => [f.funcao, this.nivel(f.funcao)]),
    );
    return {
      login: this.loginNormalizado(),
      nome: this.nome().trim(),
      ativo: this.ativo(),
      permissoes,
    };
  }

  // Os POST/PUT/DELETE não são cancelados ao sair da tela; a resposta atrasada só mexe em sinais e
  // avisos (o foco depende da view, que já não existe).
  protected salvar(): void {
    if (this.ocupado()) return;
    // Spec 37, D1: o Salvar fica habilitado; com erro, marca os campos, foca o primeiro e avisa.
    if (!this.valido()) {
      this.tentouSalvar.set(true);
      afterNextRender(
        { write: () => avisarPrimeiroErro(this.avisos, null, this.host.nativeElement) },
        { injector: this.injector },
      );
      return;
    }
    // Spec 37, D15: sem nenhuma função, o usuário cai em "Sem acesso".
    if (this.funcoes().length && this.funcoes().every((f) => this.nivel(f.funcao) === 'nenhum')) {
      if (this.dialogoAberto) return;
      this.dialogoAberto = true;
      this.confirmacao
        .perguntar({
          titulo: 'Usuário sem nenhuma função',
          mensagem: 'Este usuário não verá nenhuma tela. Salvar assim mesmo?',
          confirmar: 'Salvar assim mesmo',
        })
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe((ok) => {
          this.dialogoAberto = false;
          if (ok) this.enviarCadastro();
        });
      return;
    }
    this.enviarCadastro();
  }

  private enviarCadastro(): void {
    if (this.ocupado()) return;
    this.acaoEmCurso.set('salvar');
    const atual = this.selecionado();
    if (!atual) {
      this.servico.criar(this.entrada()).subscribe({
        next: (criado) => {
          this.acaoEmCurso.set(null);
          const { senha_provisoria, ...usuario } = criado;
          this.preencherForm(usuario);
          this.mostrarSenha(usuario.login, senha_provisoria);
          this.avisos.sucesso('Usuário criado. Entregue a senha provisória a ele.');
        },
        error: (e: unknown) => {
          this.acaoEmCurso.set(null);
          this.avisos.erro(e, 'Não foi possível criar o usuário.');
          this.focar('[data-acao="salvar"]');
        },
      });
      return;
    }
    this.servico.atualizar(atual.id, this.entrada()).subscribe({
      next: (usuario) => {
        this.acaoEmCurso.set(null);
        this.preencherForm(usuario);
        this.avisos.sucesso('Usuário salvo. As permissões valem no próximo clique dele.');
        this.focar('[data-acao="salvar"]');
      },
      error: (e: unknown) => {
        this.acaoEmCurso.set(null);
        this.avisos.erro(e, 'Não foi possível salvar o usuário.');
        this.focar('[data-acao="salvar"]');
      },
    });
  }

  protected redefinir(): void {
    const u = this.selecionado();
    if (!u || this.ocupado() || this.dialogoAberto) return;
    this.dialogoAberto = true;
    this.confirmacao
      .perguntar({
        titulo: 'Redefinir a senha',
        mensagem: `${u.nome} recebe uma senha provisória e as sessões abertas dele são encerradas.`,
        confirmar: 'Redefinir',
      })
      // Ao sair da tela com o diálogo aberto, ele sai junto.
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((ok) => {
        this.dialogoAberto = false;
        if (!ok) return;
        this.acaoEmCurso.set('redefinir');
        this.servico.redefinirSenha(u.id).subscribe({
          next: (r) => {
            this.acaoEmCurso.set(null);
            this.mostrarSenha(u.login, r.senha_provisoria);
          },
          error: (e: unknown) => {
            this.acaoEmCurso.set(null);
            this.avisos.erro(e, 'Não foi possível redefinir a senha.');
            this.focar('[data-acao="redefinir"]');
          },
        });
      });
  }

  protected excluir(): void {
    const u = this.selecionado();
    if (!u || this.ocupado() || this.dialogoAberto) return;
    this.dialogoAberto = true;
    this.confirmacao
      .perguntar({
        titulo: 'Excluir usuário',
        mensagem: `${u.nome} não entra mais neste painel. O que ele fez continua na auditoria.`,
        confirmar: 'Excluir',
        perigo: true,
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((ok) => {
        this.dialogoAberto = false;
        if (!ok) return;
        this.acaoEmCurso.set('excluir');
        this.servico.excluir(u.id).subscribe({
          next: () => {
            this.acaoEmCurso.set(null);
            this.selecionado.set(null);
            this.senhaProvisoria.set(null);
            this.editando.set(false);
            this.avisos.sucesso('Usuário excluído.');
            this.focar('#usuarios-novo');
          },
          error: (e: unknown) => {
            this.acaoEmCurso.set(null);
            this.avisos.erro(e, 'Não foi possível excluir o usuário.');
            this.focar('[data-acao="excluir"]');
          },
        });
      });
  }

  private mostrarSenha(login: string, senha: string): void {
    this.loginDaSenha.set(login);
    this.copiada.set(false);
    this.senhaProvisoria.set(senha);
    this.focar('#usuarios-senha-titulo');
  }

  protected copiar(senha: string): void {
    const area = globalThis.navigator?.clipboard;
    if (!area) {
      this.avisos.erro(null, 'Este navegador não deixa copiar: selecione a senha e copie à mão.');
      return;
    }
    area.writeText(senha).then(
      () => this.copiada.set(true),
      (e: unknown) =>
        this.avisos.erro(e, 'Não foi possível copiar: selecione a senha e copie à mão.'),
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
}

function maisPerto(niveis: NivelPermissao[], pedido: NivelPermissao): NivelNaGrade {
  if (niveis.includes(pedido)) return pedido;
  return pedido === 'editar' ? (niveis[niveis.length - 1] ?? 'nenhum') : 'nenhum';
}
