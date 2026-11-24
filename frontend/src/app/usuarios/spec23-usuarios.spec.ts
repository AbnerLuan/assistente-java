// QA da spec 23 (painel): Usuários no design system do Otimiza, nos dois perfis.
// CA23.1 (só otz-/pi/usuarios__/dialogo-confirmacao em todos os estados, host sem classe), CA23.3
// (cabeçalho, tabela, contagem, aria-current, tags, último acesso, nome hostil), CA23.4 (carregando,
// vazio, erro, não-lista, "Escolha um usuário"), CA23.5 (campos, login inválido, Salvar, corpos, duplo
// envio), CA23.6 (Situação), CA23.7 (grade, níveis, Tudo ver/editar, função fora do mapa, catálogo
// vazio e em voo), CA23.8 (ocupado), CA23.9 (senha provisória), CA23.10 (Redefinir e Excluir com a
// Confirmacao de verdade), CA23.11 (Novo usuário), CA23.22 (sair da tela com diálogo e com
// escrita em voo), CA23.23 (foco), CA23.24 (vocabulário e segredo), CA23.25 (status, ícones,
// controles), CA23.27 (Object.hasOwn).
// Ataques: listas de 0, 1 e 30, nome de 100 com HTML/emoji/RTL, login de 60 e com acento, catálogo
// vazio/em voo/com constructor, toString, __proto__ e hasOwnProperty, 409/500/rede fora, Esc,
// duplo clique, área de transferência ausente e que rejeita, destruir com diálogo aberto e PUT em voo.
// O jsdom não implementa showModal/close: substituídos no protótipo (restaurados no afterEach).
// API sempre simulada (HttpTestingController); só dados sintéticos.
import { ApplicationRef, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Eu, FuncaoDoCatalogo, PerfilInstalacao, Status, UsuarioPainel } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { Avisos } from '../shared/avisos';
import { TEXTOS, textoDe } from '../shared/ajuda/textos';
import { UsuariosPage } from './usuarios.page';
import { UsuariosService } from './usuarios.service';

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

const AGORA = '2026-10-17T10:00:00';
const SENHA = 'Exemplo-Provisoria-123';
const LISTA = '/api/usuarios';

const FUNCOES: Record<PerfilInstalacao, FuncaoDoCatalogo[]> = {
  PESSOAL: [
    { funcao: 'numeros', rotulo: 'Números', niveis: ['ver', 'editar'] },
    { funcao: 'conversas', rotulo: 'Conversas', niveis: ['ver', 'editar'] },
    { funcao: 'agentes', rotulo: 'Agentes', niveis: ['ver', 'editar'] },
    { funcao: 'servicos', rotulo: 'Serviços', niveis: ['ver', 'editar'] },
    { funcao: 'custos', rotulo: 'Custos', niveis: ['ver'] },
    { funcao: 'admins_whatsapp', rotulo: 'Admins do WhatsApp', niveis: ['ver', 'editar'] },
  ],
  ATENDIMENTO: [
    { funcao: 'numeros', rotulo: 'Números', niveis: ['ver', 'editar'] },
    { funcao: 'atendimento_indicadores', rotulo: 'Indicadores', niveis: ['ver'] },
    { funcao: 'atendimento_conversas', rotulo: 'Conversas do atendimento', niveis: ['ver', 'editar'] },
    // D24: o rótulo vem do servidor e ainda diz "atendente" (a varredura ignora só este th)
    { funcao: 'atendimento_fila', rotulo: 'Aguardando atendente', niveis: ['ver'] },
    { funcao: 'atendimento_sombra', rotulo: 'Modo sombra', niveis: ['ver', 'editar'] },
    { funcao: 'atendimento_config', rotulo: 'Configuração do número', niveis: ['ver', 'editar'] },
    { funcao: 'atendimento_bloqueios', rotulo: 'Bloqueios', niveis: ['ver', 'editar'] },
    { funcao: 'atendimento_exclusao', rotulo: 'Exclusão de dados (LGPD)', niveis: ['editar'] },
    { funcao: 'atendimento_integracao', rotulo: 'Integração', niveis: ['ver', 'editar'] },
  ],
};

function usuario(extra: Partial<UsuarioPainel> = {}): UsuarioPainel {
  return {
    id: 4,
    login: 'ana.exemplo',
    nome: 'Ana Exemplo',
    ativo: true,
    trocar_senha: false,
    criado_em: AGORA,
    atualizado_em: AGORA,
    ultimo_login_em: '2026-10-16T09:05:00',
    permissoes: { numeros: 'ver' },
    ...extra,
  };
}
const ANA = usuario();
const BRUNO = usuario({ id: 5, login: 'bruno.teste', nome: 'Bruno Teste', ativo: false, ultimo_login_em: null, permissoes: {} });
const CARLA = usuario({ id: 6, login: 'carla.modelo', nome: 'Carla Modelo', permissoes: { numeros: 'editar' } });

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

let http: HttpTestingController;
let anexados: HTMLElement[] = [];
let originalShowModal: PropertyDescriptor | undefined;
let originalClose: PropertyDescriptor | undefined;

function eu(perfil: PerfilInstalacao, funcoes: FuncaoDoCatalogo[] = FUNCOES[perfil]): Eu {
  return { tipo: 'master', id: null, login: null, nome: 'Administrador', trocar_senha: false, perfil, permissoes: {}, funcoes };
}

// funcoes: null = sem /api/eu (a tela pede); lista = catálogo já carregado
function configurar(perfil: PerfilInstalacao = 'ATENDIMENTO', funcoes: FuncaoDoCatalogo[] | null = FUNCOES[perfil]): void {
  localStorage.clear();
  sessionStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  const falso = new StatusFalso();
  falso.status.set({
    evolution: { estado: 'open' },
    conversas: { total: 0, autorizadas: 0, pendentes: 0 },
    ultima_mensagem_em: null,
    perfil,
  } as Status);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: falso },
      { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  if (funcoes !== null) TestBed.inject(EuService).eu.set(eu(perfil, funcoes));
}

async function estabilizar(f: ComponentFixture<unknown>, voltas = 3): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    if (!f.componentRef.hostView.destroyed) f.detectChanges();
    app.tick();
    await new Promise((r) => setTimeout(r, 0));
  }
  if (!f.componentRef.hostView.destroyed) f.detectChanges();
}

function criar(): ComponentFixture<UsuariosPage> {
  const f = TestBed.createComponent(UsuariosPage);
  document.body.appendChild(f.nativeElement);
  anexados.push(f.nativeElement);
  f.detectChanges();
  return f;
}

async function abrir(lista: unknown = [ANA, BRUNO]): Promise<ComponentFixture<UsuariosPage>> {
  const f = criar();
  http.expectOne(LISTA).flush(lista as Qualquer);
  await estabilizar(f);
  return f;
}

function el(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function texto(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

function botao(onde: ParentNode, rotulo: string | RegExp): HTMLButtonElement | undefined {
  return Array.from(onde.querySelectorAll<HTMLButtonElement>('button')).find((b) =>
    typeof rotulo === 'string' ? texto(b) === rotulo : rotulo.test(texto(b)),
  );
}

// Como no navegador: o clique foca o botão antes (o diálogo devolve o foco a quem abriu).
async function clicar(f: ComponentFixture<unknown>, b: HTMLElement | null | undefined, nome = 'botão'): Promise<void> {
  expect(b, nome).toBeTruthy();
  b!.focus();
  b!.click();
  await estabilizar(f);
}

async function digitar(f: ComponentFixture<unknown>, sel: string, valor: string): Promise<void> {
  const i = el(f).querySelector<HTMLInputElement>(sel);
  expect(i, sel).not.toBeNull();
  i!.value = valor;
  i!.dispatchEvent(new Event('input'));
  await estabilizar(f, 1);
}

const salvar = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLButtonElement>('button[data-acao="salvar"]')!;
const redefinirB = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLButtonElement>('button[data-acao="redefinir"]');
const excluirB = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLButtonElement>('button[data-acao="excluir"]');
const form = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLFormElement>('form');

function grupo(f: ComponentFixture<unknown>, funcao: string): HTMLElement | null {
  return el(f).querySelector<HTMLElement>(`[role="group"][data-funcao="${funcao}"]`);
}

function nivelMarcado(f: ComponentFixture<unknown>, funcao: string): string[] {
  return Array.from(grupo(f, funcao)?.querySelectorAll('button[aria-pressed="true"]') ?? []).map(
    (b) => b.getAttribute('data-nivel')!,
  );
}

function nivel(f: ComponentFixture<unknown>, funcao: string, n: string): HTMLButtonElement {
  return grupo(f, funcao)!.querySelector<HTMLButtonElement>(`button[data-nivel="${n}"]`)!;
}

function dialogos(): HTMLElement[] {
  return Array.from(document.body.querySelectorAll<HTMLElement>('app-dialogo-confirmacao'));
}

function avisos(): string[] {
  return TestBed.inject(Avisos)
    .lista()
    .map((a) => `${a.tipo}|${a.mensagem}`);
}

async function abrirAna(perfil: PerfilInstalacao = 'ATENDIMENTO'): Promise<ComponentFixture<UsuariosPage>> {
  configurar(perfil);
  const f = await abrir([ANA, BRUNO]);
  await clicar(f, botao(el(f), 'Ana Exemplo'), 'Ana Exemplo');
  return f;
}

async function novoPreenchido(f: ComponentFixture<UsuariosPage>, login = 'Ana.Exemplo', nome = 'Ana Exemplo'): Promise<void> {
  await clicar(f, el(f).querySelector('#usuarios-novo'), 'Novo usuário');
  await digitar(f, '#usuario-login', login);
  await digitar(f, '#usuario-nome', nome);
}

// Spec 37 (D15): um usuário sem nenhuma função pede confirmação ao salvar; os testes que só querem
// salvar escolhem uma função (Custos, Ver) antes.
async function novoValido(f: ComponentFixture<UsuariosPage>, login: string, nome: string): Promise<void> {
  await novoPreenchido(f, login, nome);
  await clicar(f, nivel(f, 'numeros', 'ver'));
}

// Cria pela tela: a resposta traz a senha provisória e abre o cadastro.
async function criarComSenha(f: ComponentFixture<UsuariosPage>): Promise<void> {
  await novoValido(f, 'carla.modelo', 'Carla Modelo');
  await clicar(f, salvar(f), 'Salvar');
  http.expectOne((r) => r.method === 'POST' && r.url === LISTA).flush({ ...CARLA, senha_provisoria: SENHA });
  for (const r of http.match(LISTA)) r.flush([ANA, BRUNO, CARLA]);
  await estabilizar(f);
}

function responder(req: TestRequest, status: number, corpo: unknown = { detail: 'falhou' }): void {
  if (status === 0) req.error(new ProgressEvent('error'), { status: 0, statusText: 'Unknown Error' });
  else req.flush(corpo as Qualquer, { status, statusText: 'x' });
}

// ------------------------------------------------------------------------------------------
// Varreduras (CA23.1, CA23.24, CA23.25)

const AJUDA = 'app-ajuda, app-como-funciona, app-apoio';

function classesForaDoDesignSystem(raiz: HTMLElement): string[] {
  const ruins: string[] = [];
  if (raiz.tagName.toLowerCase() === 'app-usuarios-page' && raiz.classList.length) ruins.push(`host: ${raiz.className}`);
  for (const e of Array.from(raiz.querySelectorAll<HTMLElement>('*'))) {
    if (e.closest(AJUDA)) continue;
    const tag = e.tagName.toLowerCase();
    if (tag === 'ng-icon' || tag.startsWith('hlm-') || tag.startsWith('brn-')) ruins.push(tag);
    for (const a of Array.from(e.attributes)) if (/^(hlm|brn)/i.test(a.name)) ruins.push(`${tag}[${a.name}]`);
    for (const c of Array.from(e.classList)) {
      if (!/^(otz-|pi$|pi-|usuarios__|dialogo-confirmacao)/.test(c)) ruins.push(`${tag}.${c}`);
    }
  }
  return ruins;
}

// O \b do JavaScript só conhece ASCII: /\bbot\b/ casaria com "botões". Fronteira com letras Unicode.
const PROIBIDOS = [/assistente/i, /(?<![\p{L}\p{N}_])bot(?![\p{L}\p{N}_])/iu, /atendentes?/i, /evolution|manager/i, /[A-Z]+_[A-Z_]+/];

function vocabularioRuim(raiz: HTMLElement): string[] {
  const clone = raiz.cloneNode(true) as HTMLElement;
  // D24: o rótulo da função vem do catálogo do servidor
  clone.querySelectorAll('th[id^="rotulo-"]').forEach((e) => e.remove());
  const textos = [clone.textContent ?? ''];
  for (const e of Array.from(clone.querySelectorAll('*'))) {
    for (const a of ['title', 'aria-label', 'placeholder', 'alt']) {
      const v = e.getAttribute(a);
      if (v) textos.push(v);
    }
  }
  const ruins: string[] = [];
  for (const t of textos) {
    for (const re of PROIBIDOS) {
      const m = re.exec(t);
      if (m) ruins.push(`${re} em "…${t.slice(Math.max(0, m.index - 60), m.index + 60).replace(/\s+/g, ' ')}…"`);
    }
  }
  return ruins;
}

function problemasDeControles(raiz: HTMLElement): string[] {
  const ruins: string[] = [];
  for (const i of Array.from(raiz.querySelectorAll('i'))) {
    if (i.closest(AJUDA)) continue;
    if (!i.classList.contains('pi')) ruins.push(`i sem pi: ${i.outerHTML}`);
    if (i.getAttribute('aria-hidden') !== 'true') ruins.push(`ícone sem aria-hidden: ${i.outerHTML}`);
  }
  for (const c of Array.from(raiz.querySelectorAll<HTMLElement>('button, a'))) {
    const nome = (c.getAttribute('aria-label') ?? '').trim() || texto(c);
    if (!nome) ruins.push(`sem nome: ${c.outerHTML.slice(0, 120)}`);
    if (c.closest(AJUDA)) continue;
    if (c.hidden || c.style.opacity === '0' || c.style.display === 'none' || c.style.visibility === 'hidden') {
      ruins.push(`escondido: ${texto(c)}`);
    }
    for (const k of Array.from(c.classList)) if (/opacity-0|hidden|invisible|sr-only/.test(k)) ruins.push(`${k}: ${texto(c)}`);
  }
  return ruins;
}

// Abre os "Como funciona" (o conteúdo só existe aberto) para a varredura do texto.
async function abrirComoFunciona(f: ComponentFixture<unknown>): Promise<void> {
  for (const b of Array.from(document.body.querySelectorAll<HTMLButtonElement>('app-como-funciona button[aria-expanded="false"]'))) {
    b.click();
  }
  await estabilizar(f, 1);
}

interface Estado {
  nome: string;
  montar: (perfil: PerfilInstalacao) => Promise<ComponentFixture<UsuariosPage>>;
}

const ESTADOS: Estado[] = [
  {
    nome: 'carregando',
    montar: async (p) => {
      configurar(p);
      const f = criar();
      await estabilizar(f);
      return f;
    },
  },
  {
    nome: 'erro',
    montar: async (p) => {
      configurar(p);
      const f = criar();
      responder(http.expectOne(LISTA), 500, { detail: 'Banco de exemplo indisponível' });
      await estabilizar(f);
      return f;
    },
  },
  { nome: 'vazio', montar: async (p) => (configurar(p), abrir([])) },
  { nome: 'normal sem seleção', montar: async (p) => (configurar(p), abrir([ANA, BRUNO, CARLA])) },
  {
    nome: 'novo com login inválido',
    montar: async (p) => {
      configurar(p);
      const f = await abrir();
      await novoPreenchido(f, 'joão', 'João');
      return f;
    },
  },
  { nome: 'usuário aberto', montar: async (p) => abrirAna(p) },
  {
    nome: 'ocupado (PUT em voo)',
    montar: async (p) => {
      const f = await abrirAna(p);
      await clicar(f, salvar(f), 'Salvar');
      return f;
    },
  },
  {
    nome: 'senha provisória',
    montar: async (p) => {
      configurar(p);
      const f = await abrir();
      await criarComSenha(f);
      return f;
    },
  },
  {
    nome: 'catálogo em voo',
    montar: async (p) => {
      configurar(p, null);
      const f = criar();
      http.expectOne(LISTA).flush([ANA]);
      await estabilizar(f);
      await clicar(f, el(f).querySelector('#usuarios-novo'));
      return f;
    },
  },
  {
    nome: 'catálogo não carregou',
    montar: async (p) => {
      configurar(p, null);
      const f = criar();
      http.expectOne(LISTA).flush([ANA]);
      responder(http.expectOne('/api/eu'), 500);
      await estabilizar(f);
      await clicar(f, el(f).querySelector('#usuarios-novo'));
      return f;
    },
  },
  {
    nome: 'diálogo Excluir aberto',
    montar: async (p) => {
      const f = await abrirAna(p);
      await clicar(f, excluirB(f), 'Excluir');
      return f;
    },
  },
];

async function cadaEstado(visitar: (nome: string, f: ComponentFixture<UsuariosPage>) => Promise<void> | void): Promise<void> {
  for (const perfil of ['PESSOAL', 'ATENDIMENTO'] as PerfilInstalacao[]) {
    for (const e of ESTADOS) {
      TestBed.resetTestingModule();
      const f = await e.montar(perfil);
      await visitar(`${perfil} ${e.nome}`, f);
      f.destroy();
      for (const d of dialogos()) d.remove();
      for (const a of anexados) a.remove();
      anexados = [];
    }
  }
}

beforeEach(() => {
  originalShowModal = Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'showModal');
  originalClose = Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'close');
  Object.defineProperty(HTMLDialogElement.prototype, 'showModal', {
    configurable: true,
    writable: true,
    value: function (this: HTMLDialogElement) {
      this.setAttribute('open', '');
    },
  });
  Object.defineProperty(HTMLDialogElement.prototype, 'close', {
    configurable: true,
    writable: true,
    value: function (this: HTMLDialogElement) {
      this.removeAttribute('open');
    },
  });
});

afterEach(() => {
  for (const d of dialogos()) d.remove();
  for (const a of anexados) a.remove();
  anexados = [];
  localStorage.clear();
  sessionStorage.clear();
  vi.restoreAllMocks();
  if (originalShowModal) Object.defineProperty(HTMLDialogElement.prototype, 'showModal', originalShowModal);
  else delete (HTMLDialogElement.prototype as unknown as Record<string, unknown>)['showModal'];
  if (originalClose) Object.defineProperty(HTMLDialogElement.prototype, 'close', originalClose);
  else delete (HTMLDialogElement.prototype as unknown as Record<string, unknown>)['close'];
});

// ==========================================================================================
describe('CA23.1 Usuários: só o design system, em todos os estados', () => {
  it('test_ca23_1_classes_atributos_e_host_em_todos_os_estados_nos_dois_perfis', async () => {
    await cadaEstado((nome, f) => {
      expect(classesForaDoDesignSystem(el(f)), nome).toEqual([]);
      expect(el(f).classList.length, `${nome}: host`).toBe(0);
      const proibidos = Array.from(el(f).querySelectorAll('ng-icon, hlm-spinner')).filter((e) => !e.closest(AJUDA));
      expect(proibidos.map((e) => e.tagName), nome).toEqual([]);
      for (const d of dialogos()) expect(classesForaDoDesignSystem(d), `${nome}: diálogo`).toEqual([]);
    });
  }, 60_000);

  it('test_ca23_1_sem_classes_ng_do_forms_module_depois_de_digitar', async () => {
    configurar();
    const f = await abrir();
    await novoValido(f, 'ana.exemplo', 'Ana');
    for (const e of Array.from(el(f).querySelectorAll('form, input'))) {
      expect(Array.from(e.classList).filter((c) => c.startsWith('ng-')), e.outerHTML.slice(0, 80)).toEqual([]);
    }
  });
});

// ==========================================================================================
describe('CA23.3 Usuários, normal', () => {
  it('test_ca23_3_cabecalho_titulo_subtitulo_e_novo_usuario', async () => {
    configurar();
    const f = await abrir();
    expect(texto(el(f).querySelector('h1'))).toBe('Usuários');
    expect(texto(el(f).querySelector('.otz-cabecalho-pagina__subtitulo'))).toBe(
      'Cadastre quem usa este painel e escolha o que cada pessoa vê e edita.',
    );
    const novo = el(f).querySelector<HTMLButtonElement>('.otz-cabecalho-pagina__acoes #usuarios-novo')!;
    expect(novo).not.toBeNull();
    expect(novo.classList.contains('otz-botao')).toBe(true);
    expect(novo.querySelector('i.pi-plus[aria-hidden="true"]')).not.toBeNull();
    expect(texto(novo)).toBe('Novo usuário');
  });

  for (const [n, rotulo] of [
    [1, '1 usuário'],
    [2, '2 usuários'],
    [30, '30 usuários'],
  ] as [number, string][]) {
    it(`test_ca23_3_contagem_e_ordem_do_servidor_${n}_itens`, async () => {
      configurar();
      // Ordem do servidor proposital, não alfabética nem por id
      const lista = Array.from({ length: n }, (_, i) =>
        usuario({ id: 1000 - i * 7, login: `exemplo.${n - i}`, nome: `Pessoa ${String.fromCharCode(90 - (i % 26))}${i}` }),
      );
      const f = await abrir(lista);
      const h2 = el(f).querySelector('h2#titulo-usuarios')!;
      expect(texto(h2)).toBe('Usuários do painel');
      expect(h2.getAttribute('tabindex')).toBe('-1');
      const tag = el(f).querySelector('.otz-secao__contadores .otz-tag.otz-tag--neutra');
      expect(texto(tag)).toBe(rotulo);
      const linhas = Array.from(el(f).querySelectorAll('tbody tr[data-usuario]'));
      expect(linhas.map((l) => l.getAttribute('data-usuario'))).toEqual(lista.map((u) => String(u.id)));
    });
  }

  it('test_ca23_3_tabela_colunas_nome_login_situacao_ultimo_acesso', async () => {
    configurar();
    const f = await abrir([ANA, BRUNO]);
    const tabela = el(f).querySelector('table[aria-labelledby="titulo-usuarios"]')!;
    expect(tabela).not.toBeNull();
    expect(tabela.classList.contains('otz-tabela')).toBe(true);
    expect(tabela.closest('.otz-tabela-rolagem')).not.toBeNull();
    expect(Array.from(tabela.querySelectorAll('thead th[scope="col"]')).map(texto)).toEqual([
      'Nome',
      'Login',
      'Situação',
      'Último acesso',
    ]);
    const [ana, bruno] = Array.from(tabela.querySelectorAll('tbody tr'));
    expect(texto(ana.querySelector('button.usuarios__nome[type="button"]'))).toBe('Ana Exemplo');
    expect(texto(ana.querySelector('code'))).toBe('ana.exemplo');
    const tagAna = ana.querySelector('[data-ativo]')!;
    expect(tagAna.getAttribute('data-ativo')).toBe('true');
    expect(tagAna.classList.contains('otz-tag--concluido')).toBe(true);
    expect(tagAna.querySelector('i.pi-check-circle')).not.toBeNull();
    expect(texto(tagAna)).toBe('Ativo');
    const tagBruno = bruno.querySelector('[data-ativo]')!;
    expect(tagBruno.getAttribute('data-ativo')).toBe('false');
    expect(tagBruno.classList.contains('otz-tag--neutra')).toBe(true);
    expect(tagBruno.querySelector('i.pi-ban')).not.toBeNull();
    expect(texto(tagBruno)).toBe('Inativo');
    expect(texto(ana.querySelector('.otz-num'))).toBe('16/10/2026 09:05');
    expect(texto(bruno.querySelector('em'))).toBe('Nunca entrou');
  });

  it('test_ca23_3_aria_current_so_no_selecionado_e_troca_ao_abrir_outro', async () => {
    configurar();
    const f = await abrir([ANA, BRUNO, CARLA]);
    const atuais = () => Array.from(el(f).querySelectorAll('button.usuarios__nome[aria-current]')).map((b) => [texto(b), b.getAttribute('aria-current')]);
    expect(atuais()).toEqual([]);
    await clicar(f, botao(el(f), 'Bruno Teste'));
    expect(atuais()).toEqual([['Bruno Teste', 'true']]);
    await clicar(f, botao(el(f), 'Carla Modelo'));
    expect(atuais()).toEqual([['Carla Modelo', 'true']]);
    // Novo usuário: nenhum selecionado
    await clicar(f, el(f).querySelector('#usuarios-novo'));
    expect(atuais()).toEqual([]);
  });

  it('test_ca23_3_nome_de_100_com_html_emoji_e_rtl_e_login_de_60_como_texto', async () => {
    configurar();
    const nome = ('<b>x</b> 😀 ‮مرحبا‬ ' + 'Ã'.repeat(100)).slice(0, 100);
    const login = 'a'.repeat(60);
    const f = await abrir([usuario({ nome, login })]);
    const linha = el(f).querySelector('tbody tr')!;
    expect(linha.querySelector('b')).toBeNull();
    expect(linha.querySelector('button.usuarios__nome')!.textContent!.trim()).toBe(nome);
    expect(texto(linha.querySelector('code'))).toBe(login);
    await clicar(f, linha.querySelector('button.usuarios__nome'));
    // O título do cadastro também mostra como texto
    expect(el(f).querySelector('#titulo-usuario b')).toBeNull();
    expect(el(f).querySelector('#titulo-usuario')!.textContent!.trim()).toBe(nome);
  });
});

// ==========================================================================================
describe('CA23.4 Usuários, estados da lista', () => {
  it('test_ca23_4_carregando_so_com_a_lista_vazia', async () => {
    configurar();
    const f = criar();
    await estabilizar(f);
    const estado = el(f).querySelector('.otz-estado[aria-busy="true"]');
    expect(estado).not.toBeNull();
    expect(texto(estado)).toContain('Carregando os usuários');
    expect(estado!.querySelector('img.otz-estado__ilustracao[alt=""]')?.getAttribute('src')).toContain('wait.svg');
    expect(estado!.querySelectorAll('.otz-esqueleto').length).toBeGreaterThan(0);
    http.expectOne(LISTA).flush([ANA]);
    await estabilizar(f);
    // Recarregando com a lista já na tela: nada de "Carregando", a tabela fica
    TestBed.inject(UsuariosService).carregar();
    await estabilizar(f);
    expect(el(f).querySelector('[aria-busy="true"]')).toBeNull();
    expect(el(f).querySelector('tbody tr[data-usuario="4"]')).not.toBeNull();
    http.expectOne(LISTA).flush([ANA]);
    await estabilizar(f);
  });

  it('test_ca23_4_vazio_com_texto_e_novo_usuario_que_abre_o_cadastro', async () => {
    configurar();
    const f = await abrir([]);
    const estado = el(f).querySelector('.otz-card .otz-estado')!;
    expect(texto(estado)).toContain('Nenhum usuário ainda');
    expect(texto(estado)).toContain('Cadastre quem vai usar este painel além de você.');
    expect(estado.querySelector('img')?.getAttribute('src')).toContain('empty-state.svg');
    expect(el(f).querySelector('.otz-secao__contadores')).toBeNull();
    expect(texto(el(f))).not.toContain('Escolha um usuário na lista');
    const novo = botao(estado, 'Novo usuário');
    expect(novo?.querySelector('i.pi-plus')).not.toBeNull();
    await clicar(f, novo, 'Novo usuário do vazio');
    expect(form(f)).not.toBeNull();
    expect(document.activeElement?.id).toBe('usuario-login');
  });

  for (const [caso, status, corpo, esperado] of [
    ['detail da API', 500, { detail: 'Banco de exemplo indisponível' }, 'Banco de exemplo indisponível'],
    ['sem detail, padrão com o status', 503, '<html>x</html>', 'Não foi possível carregar os usuários. (HTTP 503)'],
    ['rede fora', 0, null, 'Sem conexão com o servidor.'],
    ['403', 403, { detail: 'Só o administrador' }, 'Só o administrador'],
  ] as [string, number, unknown, string][]) {
    it(`test_ca23_4_erro_${caso}_com_tentar_de_novo_que_repete_o_get`, async () => {
      configurar();
      const f = criar();
      responder(http.expectOne(LISTA), status, corpo);
      await estabilizar(f);
      const alerta = el(f).querySelector('.otz-estado[role="alert"]')!;
      expect(alerta).not.toBeNull();
      expect(texto(alerta)).toContain('Não conseguimos carregar os usuários');
      expect(texto(alerta.querySelector('.otz-estado__texto'))).toBe(esperado);
      expect(alerta.querySelector('img')?.getAttribute('src')).toContain('generic-system-error.svg');
      const tentar = botao(alerta, 'Tentar de novo')!;
      expect(tentar.classList.contains('otz-botao--secundario')).toBe(true);
      await clicar(f, tentar, 'Tentar de novo');
      http.expectOne(LISTA).flush([ANA]);
      await estabilizar(f);
      expect(el(f).querySelector('[role="alert"]')).toBeNull();
      expect(el(f).querySelector('tbody tr[data-usuario="4"]')).not.toBeNull();
    });
  }

  for (const corpo of [{ itens: [ANA] }, null, 'texto', 42]) {
    it(`test_ca23_4_resposta_que_nao_e_lista_vira_vazio ${JSON.stringify(corpo)}`, async () => {
      configurar();
      const f = await abrir(corpo);
      expect(texto(el(f))).toContain('Nenhum usuário ainda');
      expect(el(f).querySelector('[role="alert"]')).toBeNull();
    });
  }

  it('test_ca23_4_escolha_um_usuario_so_com_a_lista_nao_vazia_e_sem_cadastro', async () => {
    configurar();
    const f = await abrir([ANA]);
    expect(texto(el(f))).toContain('Escolha um usuário na lista ou cadastre um novo.');
    await clicar(f, botao(el(f), 'Ana Exemplo'));
    expect(texto(el(f))).not.toContain('Escolha um usuário na lista');
  });
});

// ==========================================================================================
describe('CA23.5 Usuários, cadastro', () => {
  it('test_ca23_5_campos_com_label_ligado_e_atributos', async () => {
    configurar();
    const f = await abrir();
    await clicar(f, el(f).querySelector('#usuarios-novo'));
    const login = el(f).querySelector<HTMLInputElement>('#usuario-login')!;
    const nome = el(f).querySelector<HTMLInputElement>('#usuario-nome')!;
    expect(texto(el(f).querySelector('label[for="usuario-login"]'))).toBe('Login');
    expect(texto(el(f).querySelector('label[for="usuario-nome"]'))).toBe('Nome');
    expect(login.getAttribute('maxlength')).toBe('60');
    expect(login.getAttribute('autocomplete')).toBe('off');
    expect(login.getAttribute('autocapitalize')).toBe('none');
    expect(login.getAttribute('spellcheck')).toBe('false');
    expect(login.getAttribute('name')).toBe('login');
    expect(login.hasAttribute('required')).toBe(true);
    expect(login.hasAttribute('pattern')).toBe(false);
    expect(nome.getAttribute('maxlength')).toBe('100');
    expect(nome.getAttribute('autocomplete')).toBe('off');
    expect(nome.getAttribute('name')).toBe('nome');
    expect(nome.hasAttribute('required')).toBe(true);
    const f2 = form(f)!;
    expect(f2.hasAttribute('novalidate')).toBe(true);
    expect(f2.getAttribute('aria-labelledby')).toBe('titulo-usuario');
  });

  it('test_ca23_5_login_invalido_como_erro_de_campo_sem_role_alert', async () => {
    configurar();
    const f = await abrir();
    await novoPreenchido(f, 'joão', 'João');
    const login = el(f).querySelector('#usuario-login')!;
    expect(login.closest('.otz-campo')!.classList.contains('otz-campo--invalido')).toBe(true);
    expect(login.getAttribute('aria-invalid')).toBe('true');
    expect(login.getAttribute('aria-describedby')).toBe('erro-login');
    const erro = el(f).querySelector('p#erro-login.otz-campo__erro')!;
    expect(erro).not.toBeNull();
    expect(erro.querySelector('i.pi-exclamation-circle[aria-hidden="true"]')).not.toBeNull();
    expect(texto(erro)).toBe(
      'De 3 a 60 caracteres: letras sem acento, dígitos e . _ @ - (maiúsculas viram minúsculas).',
    );
    expect(erro.getAttribute('role')).toBeNull();
    expect(erro.closest('[role="alert"]')).toBeNull();
    // Corrigido: tudo some
    await digitar(f, '#usuario-login', 'joao');
    expect(login.getAttribute('aria-invalid')).toBeNull();
    expect(login.getAttribute('aria-describedby')).toBeNull();
    expect(el(f).querySelector('#erro-login')).toBeNull();
    expect(login.closest('.otz-campo')!.classList.contains('otz-campo--invalido')).toBe(false);
    // Vazio: nada de erro
    await digitar(f, '#usuario-login', '');
    expect(login.getAttribute('aria-invalid')).toBeNull();
    expect(el(f).querySelector('#erro-login')).toBeNull();
  });

  for (const [login, valido] of [
    ['a'.repeat(60), true],
    ['  ' + 'b'.repeat(60) + '  ', true],
    ['açúcar', false],
    ['a'.repeat(61), false],
    ['ana exemplo', false],
    ['an', false],
    ['<b>ana</b>', false],
    ['ana\u0000', false],
    ['ana.exemplo@empresa', true],
  ] as [string, boolean][]) {
    it(`test_ca23_5_login_${JSON.stringify(login.slice(0, 15))}_${login.length}_${valido ? 'valido' : 'invalido'}`, async () => {
      configurar();
      const f = await abrir();
      await novoPreenchido(f, login, 'Nome');
      const campo = el(f).querySelector('#usuario-login')!;
      expect(campo.getAttribute('aria-invalid')).toBe(valido ? null : 'true');
      expect(!!el(f).querySelector('#erro-login')).toBe(!valido);
      expect(salvar(f).disabled).toBe(false); // Spec 37 (D1): o Salvar nunca desabilita por campo inválido
    });
  }

  for (const [login, nome, motivo] of [
    ['', 'Nome', 'login vazio'],
    ['joão', 'João', 'login inválido'],
    ['ana', '', 'nome vazio'],
    ['ana', '   \t  ', 'nome só com espaços'],
  ]) {
    it(`test_ca23_5_salvar_habilitado_e_submit_sem_pedido: ${motivo}`, async () => {
      configurar();
      const f = await abrir();
      await novoPreenchido(f, login, nome);
      expect(salvar(f).disabled).toBe(false); // Spec 37 (D1)
      form(f)!.dispatchEvent(new Event('submit', { cancelable: true }));
      await estabilizar(f);
      http.expectNone((r) => r.method !== 'GET');
      // Spec 37 (D1): o primeiro campo inválido fica marcado
      expect(el(f).querySelector('[aria-invalid="true"]')).not.toBeNull();
    });
  }

  it('test_ca23_5_post_com_login_aparado_e_minusculo_nome_aparado_ativo_e_grade_inteira', async () => {
    configurar('PESSOAL');
    const f = await abrir();
    await novoPreenchido(f, '  Ana.EXEMPLO  ', '  Ana Exemplo  ');
    await clicar(f, nivel(f, 'custos', 'ver'));
    await clicar(f, salvar(f), 'Salvar');
    const req = http.expectOne((r) => r.method === 'POST' && r.url === LISTA);
    expect(req.request.body).toEqual({
      login: 'ana.exemplo',
      nome: 'Ana Exemplo',
      ativo: true,
      permissoes: { numeros: 'nenhum', conversas: 'nenhum', agentes: 'nenhum', servicos: 'nenhum', custos: 'ver', admins_whatsapp: 'nenhum' },
    });
    req.flush({ ...ANA, senha_provisoria: SENHA });
    for (const r of http.match(LISTA)) r.flush([ANA]);
    await estabilizar(f);
  });

  it('test_ca23_5_put_com_o_corpo_de_hoje_e_ativo', async () => {
    const f = await abrirAna('ATENDIMENTO');
    await digitar(f, '#usuario-nome', '  Ana Exemplo Silva ');
    await clicar(f, salvar(f), 'Salvar');
    const req = http.expectOne((r) => r.method === 'PUT');
    expect(req.request.url).toBe('/api/usuarios/4');
    expect(req.request.body.login).toBe('ana.exemplo');
    expect(req.request.body.nome).toBe('Ana Exemplo Silva');
    expect(req.request.body.ativo).toBe(true);
    expect(Object.keys(req.request.body.permissoes).sort()).toEqual(FUNCOES.ATENDIMENTO.map((x) => x.funcao).sort());
    expect(req.request.body.permissoes.numeros).toBe('ver');
    expect(req.request.body.permissoes.atendimento_config).toBe('nenhum');
    req.flush({ ...ANA, nome: 'Ana Exemplo Silva' });
    for (const r of http.match(LISTA)) r.flush([ANA]);
    await estabilizar(f);
    expect(avisos()).toContain('sucesso|Usuário salvo. As permissões valem no próximo clique dele.');
  });

  it('test_ca23_5_duplo_envio_faz_um_pedido_so', async () => {
    configurar();
    const f = await abrir();
    await novoValido(f, 'ana.exemplo', 'Ana');
    salvar(f).click();
    salvar(f).click();
    form(f)!.dispatchEvent(new Event('submit', { cancelable: true }));
    form(f)!.dispatchEvent(new Event('submit', { cancelable: true }));
    await estabilizar(f);
    expect(http.match((r) => r.method === 'POST').length).toBe(1);
  });

  it('test_ca23_5_submit_do_form_previne_o_padrao', async () => {
    configurar();
    const f = await abrir();
    await novoValido(f, 'ana.exemplo', 'Ana');
    const evento = new Event('submit', { cancelable: true });
    form(f)!.dispatchEvent(evento);
    await estabilizar(f);
    expect(evento.defaultPrevented).toBe(true);
    expect(http.match((r) => r.method === 'POST').length).toBe(1);
  });

  for (const [caso, status] of [
    ['409', 409],
    ['500', 500],
    ['rede fora', 0],
  ] as [string, number][]) {
    it(`test_ca23_5_erro_ao_criar_${caso}_avisa_e_volta_sem_senha`, async () => {
      configurar();
      const f = await abrir();
      await novoValido(f, 'ana.exemplo', 'Ana');
      await clicar(f, salvar(f));
      responder(http.expectOne((r) => r.method === 'POST'), status, { detail: 'Já existe um usuário com esse login' });
      await estabilizar(f);
      expect(avisos().some((a) => a.startsWith('erro|'))).toBe(true);
      if (status === 409) expect(avisos()).toContain('erro|Já existe um usuário com esse login');
      if (status === 0) expect(avisos()).toContain('erro|Sem conexão com o servidor.');
      expect(el(f).querySelector('[data-senha-provisoria]')).toBeNull();
      expect(salvar(f).disabled).toBe(false);
      expect(form(f)!.getAttribute('aria-busy')).toBeNull();
      expect(document.activeElement).not.toBe(document.body);
    });
  }
});

// ==========================================================================================
describe('CA23.6 Usuários, Situação', () => {
  it('test_ca23_6_so_para_usuario_existente_com_grupo_ligado_ao_rotulo', async () => {
    const f = await abrirAna();
    const g = el(f).querySelector<HTMLElement>('div.otz-segmentado[role="group"][data-ativo]')!;
    expect(g).not.toBeNull();
    expect(g.getAttribute('aria-labelledby')).toBe('usuarios-rotulo-ativo');
    expect(texto(document.getElementById('usuarios-rotulo-ativo'))).toBe('Situação');
    const [ativo, inativo] = Array.from(g.querySelectorAll('button'));
    expect([texto(ativo), texto(inativo)]).toEqual(['Ativo', 'Inativo']);
    expect(ativo.getAttribute('aria-pressed')).toBe('true');
    expect(inativo.getAttribute('aria-pressed')).toBe('false');
    expect(g.parentElement!.querySelector('app-ajuda')?.getAttribute('data-ajuda')).toBe('usuarios.ativo');
    await clicar(f, el(f).querySelector('#usuarios-novo'));
    expect(el(f).querySelector('[data-ativo][role="group"]')).toBeNull();
  });

  it('test_ca23_6_inativo_com_aria_pressed_e_put_com_ativo_false_e_volta_true', async () => {
    configurar();
    const f = await abrir([ANA, BRUNO]);
    await clicar(f, botao(el(f), 'Bruno Teste'));
    const g = () => el(f).querySelector<HTMLElement>('[role="group"][data-ativo]')!;
    expect(botao(g(), 'Inativo')!.getAttribute('aria-pressed')).toBe('true');
    expect(g().getAttribute('data-ativo')).toBe('false');
    await clicar(f, botao(g(), 'Ativo'));
    expect(botao(g(), 'Ativo')!.getAttribute('aria-pressed')).toBe('true');
    await clicar(f, nivel(f, 'numeros', 'ver')); // Spec 37 (D15): sem nenhuma função o Salvar pede confirmação
    // O clique só muda o estado local: nenhum pedido
    http.expectNone((r) => r.method !== 'GET');
    // A lista continua dizendo Inativo até salvar
    expect(el(f).querySelector('tr[data-usuario="5"] [data-ativo]')!.getAttribute('data-ativo')).toBe('false');
    await clicar(f, salvar(f));
    expect(http.expectOne((r) => r.method === 'PUT').request.body.ativo).toBe(true);
  });

  it('test_ca23_6_desativar_manda_ativo_false', async () => {
    const f = await abrirAna();
    await clicar(f, botao(el(f).querySelector('[role="group"][data-ativo]')!, 'Inativo'));
    await clicar(f, salvar(f));
    expect(http.expectOne((r) => r.method === 'PUT').request.body.ativo).toBe(false);
  });
});

// ==========================================================================================
describe('CA23.7 Usuários, grade de permissões', () => {
  for (const perfil of ['PESSOAL', 'ATENDIMENTO'] as PerfilInstalacao[]) {
    it(`test_ca23_7_${perfil}_uma_linha_por_funcao_com_rotulo_descricao_e_tres_niveis`, async () => {
      configurar(perfil);
      const f = await abrir();
      await clicar(f, el(f).querySelector('#usuarios-novo'));
      const tabela = el(f).querySelector('table[aria-label="Grade de permissões"]')!;
      expect(tabela.closest('.otz-tabela-rolagem')).not.toBeNull();
      expect(Array.from(tabela.querySelectorAll('thead th')).map(texto)).toEqual(['Função', 'O que inclui', 'Nível']);
      const grupos = Array.from(tabela.querySelectorAll<HTMLElement>('[role="group"][data-funcao]'));
      expect(grupos.map((g) => g.getAttribute('data-funcao'))).toEqual(FUNCOES[perfil].map((x) => x.funcao));
      for (const fc of FUNCOES[perfil]) {
        const g = grupo(f, fc.funcao)!;
        const th = el(f).querySelector(`th[scope="row"]#rotulo-${fc.funcao}`)!;
        expect(texto(th)).toBe(fc.rotulo);
        expect(g.getAttribute('aria-labelledby')).toBe(`rotulo-${fc.funcao}`);
        expect(g.getAttribute('aria-describedby')).toBe(`descricao-${fc.funcao}`);
        const apoio = document.getElementById(`descricao-${fc.funcao}`)!;
        expect(apoio.tagName.toLowerCase()).toBe('app-apoio');
        expect(apoio.getAttribute('data-apoio')).toBe(`usuarios.funcao.${fc.funcao}`);
        expect(texto(apoio)).not.toBe('');
        const botoes = Array.from(g.querySelectorAll<HTMLButtonElement>('button'));
        expect(botoes.map((b) => [b.getAttribute('data-nivel'), texto(b), b.getAttribute('type')])).toEqual([
          ['nenhum', 'Nenhum', 'button'],
          ['ver', 'Ver', 'button'],
          ['editar', 'Editar', 'button'],
        ]);
        expect(nivelMarcado(f, fc.funcao)).toEqual(['nenhum']);
        for (const b of botoes) {
          const n = b.getAttribute('data-nivel')!;
          expect(b.disabled, `${fc.funcao} ${n}`).toBe(n !== 'nenhum' && !fc.niveis.includes(n as Qualquer));
        }
      }
      // Nenhuma função do outro perfil
      const outro = perfil === 'PESSOAL' ? 'ATENDIMENTO' : 'PESSOAL';
      for (const o of FUNCOES[outro].filter((x) => !FUNCOES[perfil].some((y) => y.funcao === x.funcao))) {
        expect(el(f).querySelector(`[data-funcao="${o.funcao}"]`), o.funcao).toBeNull();
      }
    });
  }

  it('test_ca23_7_niveis_ausentes_desabilitados_custos_indicadores_fila_exclusao', async () => {
    configurar('PESSOAL');
    let f = await abrir();
    await clicar(f, el(f).querySelector('#usuarios-novo'));
    expect(nivel(f, 'custos', 'editar').disabled).toBe(true);
    expect(nivel(f, 'custos', 'ver').disabled).toBe(false);
    f.destroy();
    TestBed.resetTestingModule();
    configurar('ATENDIMENTO');
    f = await abrir();
    await clicar(f, el(f).querySelector('#usuarios-novo'));
    expect(nivel(f, 'atendimento_indicadores', 'editar').disabled).toBe(true);
    expect(nivel(f, 'atendimento_fila', 'editar').disabled).toBe(true);
    expect(nivel(f, 'atendimento_exclusao', 'ver').disabled).toBe(true);
    expect(nivel(f, 'atendimento_exclusao', 'editar').disabled).toBe(false);
    // Clicar no desabilitado não muda nada
    nivel(f, 'atendimento_exclusao', 'ver').click();
    await estabilizar(f);
    expect(nivelMarcado(f, 'atendimento_exclusao')).toEqual(['nenhum']);
  });

  it('test_ca23_7_tudo_ver_e_tudo_editar_com_custos_e_exclusao', async () => {
    configurar('PESSOAL');
    let f = await abrir();
    await clicar(f, el(f).querySelector('#usuarios-novo'));
    await clicar(f, botao(el(f), 'Tudo editar'));
    expect(nivelMarcado(f, 'custos')).toEqual(['ver']);
    expect(nivelMarcado(f, 'numeros')).toEqual(['editar']);
    await clicar(f, botao(el(f), 'Tudo ver'));
    expect(nivelMarcado(f, 'custos')).toEqual(['ver']);
    expect(nivelMarcado(f, 'agentes')).toEqual(['ver']);
    f.destroy();
    TestBed.resetTestingModule();
    configurar('ATENDIMENTO');
    f = await abrir();
    await clicar(f, el(f).querySelector('#usuarios-novo'));
    await clicar(f, botao(el(f), 'Tudo ver'));
    expect(nivelMarcado(f, 'atendimento_exclusao')).toEqual(['nenhum']);
    expect(nivelMarcado(f, 'atendimento_fila')).toEqual(['ver']);
    await clicar(f, botao(el(f), 'Tudo editar'));
    expect(nivelMarcado(f, 'atendimento_exclusao')).toEqual(['editar']);
    expect(nivelMarcado(f, 'atendimento_fila')).toEqual(['ver']);
    expect(nivelMarcado(f, 'atendimento_indicadores')).toEqual(['ver']);
    // Os botões dos atalhos: secundários, com texto
    for (const r of ['Tudo ver', 'Tudo editar']) expect(botao(el(f), r)!.classList.contains('otz-botao--secundario'), r).toBe(true);
  });

  it('test_ca23_7_funcao_fora_do_mapa_com_rotulo_sem_apoio_e_sem_describedby', async () => {
    const estranhas = ['funcao_nova', 'constructor', 'toString', '__proto__', 'hasOwnProperty'];
    configurar('ATENDIMENTO', [
      ...FUNCOES.ATENDIMENTO.slice(0, 1),
      ...estranhas.map((funcao) => ({ funcao: funcao as Qualquer, rotulo: `Rótulo ${funcao}`, niveis: ['ver', 'editar'] as Qualquer })),
    ]);
    const f = await abrir();
    await clicar(f, el(f).querySelector('#usuarios-novo'));
    for (const funcao of estranhas) {
      const g = grupo(f, funcao);
      expect(g, funcao).not.toBeNull();
      expect(texto(document.getElementById(`rotulo-${funcao}`)), funcao).toBe(`Rótulo ${funcao}`);
      expect(g!.hasAttribute('aria-describedby'), funcao).toBe(false);
      expect(document.getElementById(`descricao-${funcao}`), funcao).toBeNull();
      const linha = g!.closest('tr')!;
      expect(linha.querySelector('app-apoio'), funcao).toBeNull();
      expect(linha.textContent, funcao).not.toMatch(/undefined|\[object Object\]|function|native code/);
    }
    // A função conhecida continua com a descrição
    expect(grupo(f, 'numeros')!.getAttribute('aria-describedby')).toBe('descricao-numeros');
  });

  // usuarios.page.ts, nivel(): this.grade()[funcao] ?? 'nenhum' lê o protótipo (constructor, toString,
  // hasOwnProperty viram funções), e entrada() grava permissoes[funcao] por atribuição (__proto__ some)
  it('test_ca23_27_funcao_do_prototipo_comeca_em_nenhum_e_vai_no_corpo', async () => {
    const estranhas = ['constructor', 'toString', 'hasOwnProperty', '__proto__'];
    configurar('ATENDIMENTO', [
      ...FUNCOES.ATENDIMENTO.slice(0, 1),
      ...estranhas.map((funcao) => ({ funcao: funcao as Qualquer, rotulo: `Rótulo ${funcao}`, niveis: ['ver', 'editar'] as Qualquer })),
    ]);
    const f = await abrir();
    await novoValido(f, 'ana.exemplo', 'Ana');
    for (const funcao of estranhas) expect(nivelMarcado(f, funcao), funcao).toEqual(['nenhum']);
    await clicar(f, nivel(f, 'toString', 'ver'));
    expect(nivelMarcado(f, 'toString')).toEqual(['ver']);
    await clicar(f, salvar(f));
    const req = http.expectOne((r) => r.method === 'POST');
    // Como o HttpClient manda: JSON
    const corpo = JSON.parse(JSON.stringify(req.request.body));
    expect(Object.keys(corpo.permissoes).sort()).toEqual(['numeros', ...estranhas].sort());
    expect(corpo.permissoes.toString).toBe('ver');
    expect(corpo.permissoes.constructor).toBe('nenhum');
    expect(corpo.permissoes.hasOwnProperty).toBe('nenhum');
  });

  it('test_ca23_7_catalogo_vazio_mostra_alerta_com_tentar_de_novo_que_pede_o_api_eu', async () => {
    configurar('ATENDIMENTO', []);
    const f = criar();
    http.expectOne(LISTA).flush([ANA]);
    // Catálogo vazio: a tela pede o /api/eu de novo
    const eu1 = http.expectOne('/api/eu');
    await estabilizar(f);
    await clicar(f, el(f).querySelector('#usuarios-novo'));
    // Em voo: carregando, sem botão
    let msg = el(f).querySelector('#usuarios-catalogo')!;
    expect(texto(msg)).toBe('Carregando as funções deste painel…');
    expect(msg.getAttribute('aria-busy')).toBe('true');
    expect(msg.querySelector('button')).toBeNull();
    expect(texto(el(f))).not.toContain('não carregaram');
    eu1.flush(eu('ATENDIMENTO', []));
    await estabilizar(f);
    msg = el(f).querySelector('#usuarios-catalogo')!;
    expect(msg.classList.contains('otz-mensagem--alerta')).toBe(true);
    expect(msg.getAttribute('role')).toBe('status');
    expect(msg.getAttribute('aria-busy')).toBeNull();
    expect(msg.querySelector('i.pi-exclamation-triangle')).not.toBeNull();
    expect(texto(msg)).toContain('As funções deste painel não carregaram.');
    const tentar = botao(msg, 'Tentar de novo')!;
    expect(tentar.classList.contains('otz-botao--secundario')).toBe(true);
    await clicar(f, tentar, 'Tentar de novo');
    // O foco não cai no body quando o botão some
    expect(document.activeElement).not.toBe(document.body);
    expect(document.activeElement?.id).toBe('usuarios-catalogo');
    http.expectOne('/api/eu').flush(eu('ATENDIMENTO'));
    await estabilizar(f);
    expect(el(f).querySelector('#usuarios-catalogo')).toBeNull();
    expect(el(f).querySelectorAll('[role="group"][data-funcao]').length).toBe(FUNCOES.ATENDIMENTO.length);
  });

  it('test_ca23_7_sem_api_eu_e_com_falha_de_rede_avisa_sem_travar', async () => {
    configurar('PESSOAL', null);
    const f = criar();
    http.expectOne(LISTA).flush([]);
    responder(http.expectOne('/api/eu'), 0);
    await estabilizar(f);
    await clicar(f, el(f).querySelector('#usuarios-novo'));
    expect(texto(el(f).querySelector('#usuarios-catalogo'))).toContain('As funções deste painel não carregaram.');
    expect(el(f).querySelectorAll('[role="group"][data-funcao]').length).toBe(0);
  });
});

// ==========================================================================================
describe('CA23.8 Usuários, ocupado', () => {
  function conferirOcupado(f: ComponentFixture<UsuariosPage>, acao: 'salvar' | 'redefinir' | 'excluir', espera: string): void {
    expect(form(f)!.getAttribute('aria-busy')).toBe('true');
    const b = el(f).querySelector<HTMLButtonElement>(`button[data-acao="${acao}"]`)!;
    expect(b.disabled, acao).toBe(true);
    expect(b.querySelector('i.pi-spinner[aria-hidden="true"]'), acao).not.toBeNull();
    expect(b.querySelector('i.pi-spin'), acao).not.toBeNull();
    expect(texto(b)).toBe(espera);
    for (const outro of ['salvar', 'redefinir', 'excluir'].filter((x) => x !== acao)) {
      expect(el(f).querySelector<HTMLButtonElement>(`button[data-acao="${outro}"]`)!.disabled, outro).toBe(true);
    }
    expect(el(f).querySelector('hlm-spinner, [aria-label="Aguarde"]')).toBeNull();
  }

  function conferirLivre(f: ComponentFixture<UsuariosPage>): void {
    expect(form(f)!.getAttribute('aria-busy')).toBeNull();
    expect(el(f).querySelector('i.pi-spinner')).toBeNull();
    expect(texto(salvar(f))).toBe('Salvar');
    expect(salvar(f).disabled).toBe(false);
    expect(texto(redefinirB(f))).toBe('Redefinir a senha');
    expect(redefinirB(f)!.disabled).toBe(false);
    expect(texto(excluirB(f))).toBe('Excluir');
    expect(excluirB(f)!.disabled).toBe(false);
  }

  for (const sucesso of [true, false]) {
    it(`test_ca23_8_salvar_em_voo_${sucesso ? 'sucesso' : 'erro'}`, async () => {
      const f = await abrirAna();
      conferirLivre(f);
      await clicar(f, salvar(f));
      conferirOcupado(f, 'salvar', 'Salvando…');
      const req = http.expectOne((r) => r.method === 'PUT');
      if (sucesso) req.flush(ANA);
      else responder(req, 500, { detail: 'Erro de exemplo' });
      for (const r of http.match(LISTA)) r.flush([ANA, BRUNO]);
      await estabilizar(f);
      conferirLivre(f);
      if (!sucesso) expect(avisos()).toContain('erro|Erro de exemplo');
    });

    it(`test_ca23_8_redefinir_em_voo_${sucesso ? 'sucesso' : 'erro'}`, async () => {
      const f = await abrirAna();
      await clicar(f, redefinirB(f));
      await clicar(f, document.querySelector<HTMLButtonElement>('app-dialogo-confirmacao [data-resposta="sim"]'), 'Redefinir do diálogo');
      conferirOcupado(f, 'redefinir', 'Redefinindo…');
      const req = http.expectOne((r) => r.method === 'POST');
      if (sucesso) req.flush({ senha_provisoria: SENHA });
      else responder(req, 0);
      for (const r of http.match(LISTA)) r.flush([ANA, BRUNO]);
      await estabilizar(f);
      conferirLivre(f);
      if (!sucesso) expect(avisos()).toContain('erro|Sem conexão com o servidor.');
    });

    it(`test_ca23_8_excluir_em_voo_${sucesso ? 'sucesso' : 'erro'}`, async () => {
      const f = await abrirAna();
      await clicar(f, excluirB(f));
      await clicar(f, document.querySelector<HTMLButtonElement>('app-dialogo-confirmacao [data-resposta="sim"]'), 'Excluir do diálogo');
      conferirOcupado(f, 'excluir', 'Excluindo…');
      const req = http.expectOne((r) => r.method === 'DELETE');
      if (sucesso) req.flush(null);
      else responder(req, 500);
      for (const r of http.match(LISTA)) r.flush([BRUNO]);
      await estabilizar(f);
      if (sucesso) expect(form(f)).toBeNull();
      else {
        conferirLivre(f);
        expect(avisos()).toContain('erro|falhou');
        expect(document.activeElement).toBe(excluirB(f));
      }
    });
  }
});

// ==========================================================================================
describe('CA23.9 Usuários, senha provisória', () => {
  function senhaNosAtributos(raiz: ParentNode = document.body): string[] {
    const achados: string[] = [];
    for (const e of Array.from(raiz.querySelectorAll('*'))) {
      for (const a of Array.from(e.attributes)) if (a.value.includes(SENHA)) achados.push(`${e.tagName.toLowerCase()}[${a.name}]`);
      if ((e as HTMLInputElement).value === SENHA) achados.push(`${e.tagName.toLowerCase()}.value`);
    }
    return achados;
  }

  function senhaNoStorage(): string[] {
    const r: string[] = [];
    for (const s of [localStorage, sessionStorage]) {
      for (let i = 0; i < s.length; i++) {
        const k = s.key(i)!;
        if (k.includes(SENHA) || (s.getItem(k) ?? '').includes(SENHA)) r.push(k);
      }
    }
    return r;
  }

  it('test_ca23_9_criar_mostra_o_cartao_e_leva_o_foco_ao_titulo', async () => {
    configurar();
    const f = await abrir();
    await criarComSenha(f);
    const cartao = el(f).querySelector('[data-senha-provisoria]')!;
    expect(cartao).not.toBeNull();
    expect(cartao.classList.contains('otz-mensagem--info')).toBe(true);
    expect(cartao.querySelector('i.pi-info-circle[aria-hidden="true"]')).not.toBeNull();
    const titulo = el(f).querySelector<HTMLElement>('#usuarios-senha-titulo')!;
    expect(texto(titulo)).toBe('Senha provisória de carla.modelo');
    expect(texto(titulo.querySelector('code'))).toBe('carla.modelo');
    expect(titulo.getAttribute('tabindex')).toBe('-1');
    const codigo = Array.from(cartao.querySelectorAll('code')).find((c) => texto(c) === SENHA)!;
    expect(codigo).toBeDefined();
    expect(codigo.getAttribute('aria-describedby')).toBe('apoio-provisoria');
    const apoio = document.getElementById('apoio-provisoria')!;
    expect(apoio.getAttribute('data-apoio')).toBe('usuarios.senhaProvisoria');
    expect(texto(apoio)).toContain('Mostrada só agora');
    expect(document.activeElement).toBe(titulo);
    expect(avisos()).toContain('sucesso|Usuário criado. Entregue a senha provisória a ele.');
    expect(senhaNosAtributos()).toEqual([]);
    expect(senhaNoStorage()).toEqual([]);
  });

  it('test_ca23_9_redefinir_mostra_o_cartao_com_o_login_e_foca_o_titulo', async () => {
    const f = await abrirAna();
    await clicar(f, redefinirB(f));
    await clicar(f, document.querySelector<HTMLButtonElement>('app-dialogo-confirmacao [data-resposta="sim"]'));
    http.expectOne((r) => r.method === 'POST' && r.url === '/api/usuarios/4/senha').flush({ senha_provisoria: SENHA });
    for (const r of http.match(LISTA)) r.flush([ANA, BRUNO]);
    await estabilizar(f);
    expect(texto(el(f).querySelector('#usuarios-senha-titulo'))).toBe('Senha provisória de ana.exemplo');
    expect(texto(el(f).querySelector('[data-senha-provisoria]'))).toContain(SENHA);
    expect(document.activeElement?.id).toBe('usuarios-senha-titulo');
    expect(senhaNosAtributos()).toEqual([]);
  });

  it('test_ca23_9_copiar_usa_a_area_de_transferencia_e_vira_copiada', async () => {
    const escrever = vi.fn(() => Promise.resolve());
    const nav = globalThis.navigator as Qualquer;
    const original = Object.getOwnPropertyDescriptor(nav, 'clipboard');
    Object.defineProperty(nav, 'clipboard', { configurable: true, value: { writeText: escrever } });
    try {
      configurar();
      const f = await abrir();
      await criarComSenha(f);
      const copiar = botao(el(f), 'Copiar')!;
      expect(copiar.classList.contains('otz-botao--secundario')).toBe(true);
      expect(copiar.querySelector('i.pi-copy')).not.toBeNull();
      await clicar(f, copiar);
      expect(escrever).toHaveBeenCalledWith(SENHA);
      const copiada = botao(el(f), 'Copiada')!;
      expect(copiada).toBeDefined();
      expect(copiada.querySelector('i.pi-check')).not.toBeNull();
      expect(senhaNosAtributos()).toEqual([]);
    } finally {
      if (original) Object.defineProperty(nav, 'clipboard', original);
      else delete nav.clipboard;
    }
  });

  for (const caso of ['ausente', 'rejeita'] as const) {
    it(`test_ca23_9_area_de_transferencia_${caso}_avisa`, async () => {
      const nav = globalThis.navigator as Qualquer;
      const original = Object.getOwnPropertyDescriptor(nav, 'clipboard');
      Object.defineProperty(nav, 'clipboard', {
        configurable: true,
        value: caso === 'ausente' ? undefined : { writeText: () => Promise.reject(new Error('negado')) },
      });
      try {
        configurar();
        const f = await abrir();
        await criarComSenha(f);
        await clicar(f, botao(el(f), 'Copiar'));
        await estabilizar(f);
        expect(avisos()).toContain(
          caso === 'ausente'
            ? 'erro|Este navegador não deixa copiar: selecione a senha e copie à mão.'
            : 'erro|negado',
        );
        expect(botao(el(f), 'Copiada')).toBeUndefined();
        // Nenhum aviso repete a senha
        expect(avisos().some((a) => a.includes(SENHA))).toBe(false);
      } finally {
        if (original) Object.defineProperty(nav, 'clipboard', original);
        else delete nav.clipboard;
      }
    });
  }

  it('test_ca23_9_ja_entreguei_esconde_e_foca_o_titulo_do_cadastro', async () => {
    configurar();
    const f = await abrir();
    await criarComSenha(f);
    const entreguei = botao(el(f), 'Já entreguei')!;
    expect(entreguei.classList.contains('otz-botao')).toBe(true);
    await clicar(f, entreguei);
    expect(el(f).querySelector('[data-senha-provisoria]')).toBeNull();
    expect(document.body.innerHTML).not.toContain(SENHA);
    const titulo = el(f).querySelector('h2#titulo-usuario')!;
    expect(titulo.getAttribute('tabindex')).toBe('-1');
    expect(document.activeElement).toBe(titulo);
    expect(senhaNoStorage()).toEqual([]);
  });

  it('test_ca23_9_some_ao_abrir_outro_e_nao_volta_ao_reabrir', async () => {
    configurar();
    const f = await abrir();
    await criarComSenha(f);
    await clicar(f, botao(el(f), 'Ana Exemplo'));
    // Spec 37 (D3): a senha fica na tela até a pessoa fechar o aviso ("Já entreguei")
    expect(document.body.innerHTML).toContain(SENHA);
    await clicar(f, botao(el(f), 'Já entreguei'));
    expect(document.body.innerHTML).not.toContain(SENHA);
    await clicar(f, botao(el(f), 'Carla Modelo'));
    expect(el(f).querySelector('[data-senha-provisoria]')).toBeNull();
    expect(document.body.innerHTML).not.toContain(SENHA);
    expect(senhaNoStorage()).toEqual([]);
  });

  it('test_ca23_9_some_em_novo_usuario', async () => {
    configurar();
    const f = await abrir();
    await criarComSenha(f);
    await clicar(f, el(f).querySelector('#usuarios-novo'));
    expect(document.body.innerHTML).toContain(SENHA); // Spec 37 (D3): fica até "Já entreguei"
    await clicar(f, botao(el(f), 'Já entreguei'));
    expect(document.body.innerHTML).not.toContain(SENHA);
    await clicar(f, botao(el(f), 'Carla Modelo'));
    expect(document.body.innerHTML).not.toContain(SENHA);
  });

  it('test_ca23_9_some_ao_excluir', async () => {
    configurar();
    const f = await abrir();
    await criarComSenha(f);
    await clicar(f, excluirB(f));
    await clicar(f, document.querySelector<HTMLButtonElement>('app-dialogo-confirmacao [data-resposta="sim"]'));
    http.expectOne((r) => r.method === 'DELETE' && r.url === '/api/usuarios/6').flush(null);
    for (const r of http.match(LISTA)) r.flush([ANA, BRUNO]);
    await estabilizar(f);
    expect(document.body.innerHTML).not.toContain(SENHA);
  });

  it('test_ca23_9_409_do_criar_avisa_e_nao_mostra_senha', async () => {
    configurar();
    const f = await abrir();
    await novoValido(f, 'ana.exemplo', 'Ana');
    await clicar(f, salvar(f));
    responder(http.expectOne((r) => r.method === 'POST'), 409, { detail: 'Já existe um usuário com esse login' });
    await estabilizar(f);
    expect(el(f).querySelector('[data-senha-provisoria]')).toBeNull();
    expect(avisos()).toContain('erro|Já existe um usuário com esse login');
  });
});

// ==========================================================================================
describe('CA23.10 Usuários, Redefinir e Excluir', () => {
  function dialogo(): HTMLDialogElement | null {
    return document.querySelector<HTMLDialogElement>('app-dialogo-confirmacao dialog');
  }

  it('test_ca23_10_dois_botoes_visiveis_sem_menu_com_icone_e_ajuda_ao_lado', async () => {
    const f = await abrirAna();
    const r = redefinirB(f)!;
    const e = excluirB(f)!;
    expect(r.closest('.otz-secao__acoes')).not.toBeNull();
    expect(r.classList.contains('otz-botao--secundario')).toBe(true);
    expect(e.classList.contains('otz-botao--secundario')).toBe(true);
    expect(e.classList.contains('otz-botao--perigo')).toBe(false);
    expect(r.querySelector('i.pi-key[aria-hidden="true"]')).not.toBeNull();
    expect(e.querySelector('i.pi-trash[aria-hidden="true"]')).not.toBeNull();
    expect(el(f).querySelector('[aria-haspopup]')).toBeNull();
    expect(el(f).querySelector('[aria-label="Mais ações"], [role="menu"]')).toBeNull();
    // A ajuda do Redefinir fica ao lado dele (mesmo contêiner), fora do botão
    const ajuda = r.parentElement!.querySelector('app-ajuda');
    expect(ajuda?.getAttribute('data-ajuda')).toBe('usuarios.redefinir');
    expect(r.contains(ajuda)).toBe(false);
  });

  it('test_ca23_10_redefinir_pergunta_com_os_textos_de_hoje_sem_perigo', async () => {
    const f = await abrirAna();
    await clicar(f, redefinirB(f));
    const d = dialogo()!;
    expect(d).not.toBeNull();
    expect(d.hasAttribute('open')).toBe(true);
    expect(d.getAttribute('role')).toBe('alertdialog');
    expect(texto(d.querySelector('h2'))).toBe('Redefinir a senha');
    expect(texto(d.querySelector('.dialogo-confirmacao__mensagem'))).toBe(
      'Ana Exemplo recebe uma senha provisória e as sessões abertas dele são encerradas.',
    );
    const sim = d.querySelector<HTMLButtonElement>('[data-resposta="sim"]')!;
    expect(texto(sim)).toBe('Redefinir');
    expect(sim.classList.contains('otz-botao--perigo')).toBe(false);
    expect(texto(d.querySelector('[data-resposta="nao"]'))).toBe('Cancelar');
    await clicar(f, sim);
    expect(http.expectOne((r) => r.method === 'POST').request.url).toBe('/api/usuarios/4/senha');
    expect(dialogos()).toEqual([]);
  });

  it('test_ca23_10_excluir_pergunta_com_perigo_faz_delete_fecha_e_foca_novo_usuario', async () => {
    const f = await abrirAna();
    await clicar(f, excluirB(f));
    const d = dialogo()!;
    expect(texto(d.querySelector('h2'))).toBe('Excluir usuário');
    expect(texto(d.querySelector('.dialogo-confirmacao__mensagem'))).toBe(
      'Ana Exemplo não entra mais neste painel. O que ele fez continua na auditoria.',
    );
    const sim = d.querySelector<HTMLButtonElement>('[data-resposta="sim"]')!;
    expect(texto(sim)).toBe('Excluir');
    expect(sim.classList.contains('otz-botao--perigo')).toBe(true);
    await clicar(f, sim);
    const req = http.expectOne((r) => r.method === 'DELETE');
    expect(req.request.url).toBe('/api/usuarios/4');
    req.flush(null);
    const recarga = http.match(LISTA);
    expect(recarga.length).toBe(1);
    recarga[0].flush([BRUNO]);
    await estabilizar(f);
    expect(form(f)).toBeNull();
    expect(avisos()).toContain('sucesso|Usuário excluído.');
    expect(document.activeElement?.id).toBe('usuarios-novo');
    expect(el(f).querySelector('tr[data-usuario="4"]')).toBeNull();
  });

  for (const [acao, como] of [
    ['redefinir', 'Cancelar'],
    ['redefinir', 'Esc'],
    ['excluir', 'Cancelar'],
    ['excluir', 'Esc'],
  ] as const) {
    it(`test_ca23_10_${acao}_${como}_nao_faz_pedido_e_devolve_o_foco`, async () => {
      const f = await abrirAna();
      const b = acao === 'redefinir' ? redefinirB(f)! : excluirB(f)!;
      await clicar(f, b);
      const d = dialogo()!;
      expect(d).not.toBeNull();
      if (como === 'Esc') d.dispatchEvent(new Event('cancel', { cancelable: true }));
      else d.querySelector<HTMLButtonElement>('[data-resposta="nao"]')!.click();
      await estabilizar(f);
      expect(dialogos()).toEqual([]);
      http.expectNone((r) => r.method !== 'GET');
      const atual = acao === 'redefinir' ? redefinirB(f) : excluirB(f);
      expect(document.activeElement).toBe(atual);
      // E dá para abrir de novo
      await clicar(f, atual);
      expect(dialogos().length).toBe(1);
    });
  }

  it('test_ca23_10_duplo_clique_abre_um_dialogo_so', async () => {
    const f = await abrirAna();
    const b = excluirB(f)!;
    b.focus();
    b.click();
    b.click();
    await estabilizar(f);
    redefinirB(f)!.click();
    await estabilizar(f);
    expect(dialogos().length).toBe(1);
  });

  it('test_ca23_10_redefinir_com_erro_avisa_e_devolve_o_foco_ao_botao', async () => {
    const f = await abrirAna();
    await clicar(f, redefinirB(f));
    await clicar(f, document.querySelector<HTMLButtonElement>('app-dialogo-confirmacao [data-resposta="sim"]'));
    responder(http.expectOne((r) => r.method === 'POST'), 404, { detail: 'Usuário não encontrado' });
    await estabilizar(f);
    expect(avisos()).toContain('erro|Usuário não encontrado');
    expect(el(f).querySelector('[data-senha-provisoria]')).toBeNull();
    expect(document.activeElement).toBe(redefinirB(f));
  });
});

// ==========================================================================================
describe('CA23.11 Usuários, Novo usuário', () => {
  it('test_ca23_11_abre_vazio_sem_situacao_redefinir_excluir_e_foca_o_login', async () => {
    const f = await abrirAna();
    await clicar(f, el(f).querySelector('#usuarios-novo'));
    expect(texto(el(f).querySelector('#titulo-usuario'))).toBe('Novo usuário');
    expect(el(f).querySelector<HTMLInputElement>('#usuario-login')!.value).toBe('');
    expect(el(f).querySelector<HTMLInputElement>('#usuario-nome')!.value).toBe('');
    expect(el(f).querySelector('[role="group"][data-ativo]')).toBeNull();
    expect(redefinirB(f)).toBeNull();
    expect(excluirB(f)).toBeNull();
    expect(botao(el(f), 'Redefinir a senha')).toBeUndefined();
    expect(document.activeElement?.id).toBe('usuario-login');
    for (const fc of FUNCOES.ATENDIMENTO) expect(nivelMarcado(f, fc.funcao)).toEqual(['nenhum']);
  });

  it('test_ca23_11_mantem_a_senha_provisoria_visivel_ate_ja_entreguei', async () => {
    configurar();
    const f = await abrir();
    await criarComSenha(f);
    expect(document.body.innerHTML).toContain(SENHA);
    await clicar(f, el(f).querySelector('#usuarios-novo'));
    expect(document.body.innerHTML).toContain(SENHA); // Spec 37 (D3)
    await clicar(f, botao(el(f), 'Já entreguei'));
    expect(document.body.innerHTML).not.toContain(SENHA);
    await clicar(f, el(f).querySelector('#usuarios-novo'));
    expect(document.activeElement?.id).toBe('usuario-login');
  });
});

// ==========================================================================================
describe('CA23.22 Usuários, sair da tela', () => {
  it('test_ca23_22_destruir_com_o_dialogo_aberto_fecha_e_tira_o_host_sem_pedido', async () => {
    const f = await abrirAna();
    await clicar(f, excluirB(f));
    expect(dialogos().length).toBe(1);
    f.destroy();
    await new Promise((r) => setTimeout(r, 0));
    expect(dialogos()).toEqual([]);
    expect(document.querySelector('dialog')).toBeNull();
    http.expectNone((r) => r.method !== 'GET');
  });

  for (const [metodo, sucesso] of [
    ['PUT', true],
    ['PUT', false],
    ['POST', true],
    ['POST', false],
    ['DELETE', true],
    ['DELETE', false],
  ] as [string, boolean][]) {
    it(`test_ca23_22_destruir_com_${metodo}_em_voo_nao_cancela_e_a_resposta_${sucesso ? 'ok' : 'erro'}_nao_quebra_nem_move_o_foco`, async () => {
      const erros = vi.spyOn(console, 'error');
      let f: ComponentFixture<UsuariosPage>;
      if (metodo === 'POST') {
        configurar();
        f = await abrir();
        await novoValido(f, 'carla.modelo', 'Carla');
        await clicar(f, salvar(f));
      } else {
        f = await abrirAna();
        if (metodo === 'PUT') await clicar(f, salvar(f));
        else {
          await clicar(f, excluirB(f));
          await clicar(f, document.querySelector<HTMLButtonElement>('app-dialogo-confirmacao [data-resposta="sim"]'));
        }
      }
      const req = http.expectOne((r) => r.method === metodo);
      const app = TestBed.inject(ApplicationRef);
      f.destroy();
      const fora = document.createElement('button');
      fora.textContent = 'fora';
      document.body.appendChild(fora);
      anexados.push(fora);
      fora.focus();
      expect(req.cancelled).toBe(false);
      if (sucesso) req.flush(metodo === 'DELETE' ? null : { ...CARLA, senha_provisoria: SENHA });
      else responder(req, 500);
      for (const r of http.match(LISTA)) r.flush([ANA]);
      app.tick();
      await new Promise((r) => setTimeout(r, 0));
      app.tick();
      await new Promise((r) => setTimeout(r, 0));
      expect(document.activeElement).toBe(fora);
      expect(erros.mock.calls.map((c) => String(c[0])).filter((m) => /NG0911|NG0|Error/.test(m))).toEqual([]);
      // A senha que chegou depois de sair não fica no DOM
      expect(document.body.innerHTML).not.toContain(SENHA);
    });
  }

  it('test_ca23_22_destruir_com_o_get_da_lista_em_voo_nao_quebra', async () => {
    const erros = vi.spyOn(console, 'error');
    configurar();
    const f = criar();
    await estabilizar(f);
    const req = http.expectOne(LISTA);
    f.destroy();
    // O UsuariosService é da raiz (decisão 8: não muda); a resposta só atualiza o sinal dele
    if (!req.cancelled) req.flush([ANA]);
    await new Promise((r) => setTimeout(r, 0));
    expect(erros).not.toHaveBeenCalled();
  });
});

// ==========================================================================================
describe('CA23.23 Usuários, foco', () => {
  it('test_ca23_23_tentar_de_novo_da_lista_foca_o_titulo_da_regiao', async () => {
    configurar();
    const f = criar();
    responder(http.expectOne(LISTA), 500);
    await estabilizar(f);
    await clicar(f, botao(el(f), 'Tentar de novo'));
    expect(document.activeElement).not.toBe(document.body);
    expect(document.activeElement?.id).toBe('titulo-usuarios');
    expect(document.activeElement?.getAttribute('tabindex')).toBe('-1');
    http.expectOne(LISTA).flush([ANA]);
    await estabilizar(f);
    // O título existe no estado seguinte
    expect(el(f).querySelector('#titulo-usuarios')).not.toBeNull();
    expect(document.activeElement?.id).toBe('titulo-usuarios');
  });

  it('test_ca23_23_tentar_de_novo_que_falha_de_novo_nao_deixa_o_foco_no_body', async () => {
    configurar();
    const f = criar();
    responder(http.expectOne(LISTA), 0);
    await estabilizar(f);
    await clicar(f, botao(el(f), 'Tentar de novo'));
    responder(http.expectOne(LISTA), 0);
    await estabilizar(f);
    expect(document.activeElement).not.toBe(document.body);
  });

  it('test_ca23_23_salvar_com_sucesso_nao_deixa_o_foco_no_body', async () => {
    const f = await abrirAna();
    await clicar(f, salvar(f));
    http.expectOne((r) => r.method === 'PUT').flush(ANA);
    for (const r of http.match(LISTA)) r.flush([ANA, BRUNO]);
    await estabilizar(f);
    expect(document.activeElement).not.toBe(document.body);
  });

  it('test_ca23_23_destinos_tem_tabindex_menos_um', async () => {
    configurar();
    const f = await abrir();
    await criarComSenha(f);
    for (const sel of ['#titulo-usuarios', '#titulo-usuario', '#usuarios-senha-titulo']) {
      expect(el(f).querySelector(sel)?.getAttribute('tabindex'), sel).toBe('-1');
    }
  });
});

// ==========================================================================================
describe('CA23.24 Usuários, vocabulário e segredos', () => {
  it('test_ca23_24_nenhum_termo_proibido_em_todos_os_estados_com_ajudas_abertas', async () => {
    await cadaEstado(async (nome, f) => {
      await abrirComoFunciona(f);
      expect(vocabularioRuim(el(f)), nome).toEqual([]);
      for (const d of dialogos()) expect(vocabularioRuim(d), `${nome}: diálogo`).toEqual([]);
      for (const a of avisos()) for (const re of PROIBIDOS) expect(re.test(a), `${nome}: aviso ${a}`).toBe(false);
    });
  }, 60_000);

  it('test_ca23_24_as_tres_chaves_com_os_textos_da_decisao_3', () => {
    const t = (c: string) => textoDe((TEXTOS as unknown as Record<string, { texto: never }>)[c].texto);
    expect(t('usuarios.funcao.atendimento_conversas')).toBe(
      'As conversas dos clientes, com o histórico e os eventos. Editar inclui devolver à IA, passar ao colaborador e silenciar.',
    );
    expect(t('usuarios.funcao.atendimento_fila')).toBe(
      'Os clientes que aguardam um colaborador, com o tempo de espera. Só tem o nível ver.',
    );
    expect(t('usuarios.funcao.admins_whatsapp')).toBe(
      'Quem pode usar os comandos nos grupos do WhatsApp. Por enquanto só pela API, sem tela no painel.',
    );
  });

  it('test_ca23_24_senha_e_token_nunca_em_atributo_storage_ou_aviso', async () => {
    configurar();
    const f = await abrir();
    await criarComSenha(f);
    for (const e of Array.from(document.body.querySelectorAll('*'))) {
      for (const a of Array.from(e.attributes)) expect(a.value.includes(SENHA), `${e.tagName}[${a.name}]`).toBe(false);
    }
    expect(avisos().some((a) => a.includes(SENHA))).toBe(false);
    for (const s of [localStorage, sessionStorage]) {
      for (let i = 0; i < s.length; i++) expect((s.getItem(s.key(i)!) ?? '').includes(SENHA)).toBe(false);
    }
  });
});

// ==========================================================================================
describe('CA23.25 Usuários, status, ícones e controles', () => {
  it('test_ca23_25_icones_aria_hidden_botoes_com_nome_nada_escondido_em_todos_os_estados', async () => {
    await cadaEstado((nome, f) => {
      expect(problemasDeControles(el(f)), nome).toEqual([]);
      for (const d of dialogos()) expect(problemasDeControles(d), `${nome}: diálogo`).toEqual([]);
    });
  }, 60_000);

  it('test_ca23_25_situacao_da_lista_e_tag_com_texto_nunca_so_cor', async () => {
    configurar();
    const f = await abrir([ANA, BRUNO]);
    for (const tag of Array.from(el(f).querySelectorAll('tbody [data-ativo]'))) {
      expect(tag.classList.contains('otz-tag')).toBe(true);
      expect(texto(tag)).toMatch(/^(Ativo|Inativo)$/);
    }
    // Sem bolinha colorida
    expect(el(f).querySelector('tbody .rounded-full, tbody [class*="bg-"]')).toBeNull();
  });
});

// ==========================================================================================
describe('CA23.27 Usuários, mapas com Object.hasOwn', () => {
  it('test_ca23_27_fonte_le_descricao_e_rotulo_nivel_so_com_hasOwn', async () => {
    const fs = (await import(/* @vite-ignore */ 'node:' + 'fs')) as { readFileSync(p: string, e: string): string; existsSync(p: string): boolean };
    const path = (await import(/* @vite-ignore */ 'node:' + 'path')) as { resolve(...p: string[]): string };
    const cwd = (globalThis as unknown as { process: { cwd(): string } }).process.cwd();
    const base = [cwd, path.resolve(cwd, 'frontend')].find((b) => fs.existsSync(path.resolve(b, 'src/app/usuarios/usuarios.page.ts')))!;
    const fonte = fs.readFileSync(path.resolve(base, 'src/app/usuarios/usuarios.page.ts'), 'utf8');
    for (const mapa of ['DESCRICAO', 'ROTULO_NIVEL']) {
      const leituras = fonte.split('\n').filter((l) => l.includes(`${mapa}[`));
      expect(leituras.length, mapa).toBeGreaterThan(0);
      for (const l of leituras) expect(l, mapa).toContain(`Object.hasOwn(${mapa},`);
    }
  });
});
