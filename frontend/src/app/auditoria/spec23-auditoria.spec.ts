// QA da spec 23 (painel): Auditoria no design system do Otimiza.
// CA23.1 (só otz-/pi/auditoria__ em todos os estados, host sem classe, sem ng-* do FormsModule),
// CA23.12 (cabeçalho, filtros, tabela), CA23.13 (resultado como tag: verde só no 2xx), CA23.14
// (filtros: opções, seleção que sobrevive à lista que chega depois, parâmetros, Filtrar/Enter, campos
// sem Filtrar), CA23.15 (paginação com o filtro aplicado, erro da página seguinte, resposta velha),
// CA23.16 (estados), CA23.22 (sair com GET em voo cancela), CA23.23 (foco), CA23.24 (vocabulário),
// CA23.25 (status, ícones, controles).
// Ataques: itens que não são lista, proximo não numérico, status 302 e 0, rota desconhecida e
// "constructor", alvo nulo e com formato errado, HTML/RTL no login e no alvo, erro só na segunda
// página, troca de filtro com a página a caminho, campos mudados sem Filtrar seguidos de "Mostrar
// mais antigas", data inválida (422), duplo clique no "Mostrar mais antigas".
// API sempre simulada (HttpTestingController); só dados sintéticos.
import { ApplicationRef, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpRequest, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Eu, LinhaAuditoria, Status, UsuarioPainel } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { UsuariosService } from '../usuarios/usuarios.service';
import { AuditoriaPage, tagDoResultado } from './auditoria.page';

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

const URL = '/api/auditoria';
const AGORA = '2026-10-17T10:00:00';

function usuario(id: number, login: string, nome: string): UsuarioPainel {
  return {
    id,
    login,
    nome,
    ativo: true,
    trocar_senha: false,
    criado_em: AGORA,
    atualizado_em: AGORA,
    ultimo_login_em: null,
    permissoes: {},
  };
}
const ANA = usuario(4, 'ana.exemplo', 'Ana Exemplo');
const BRUNO = usuario(5, 'bruno.teste', 'Bruno Teste');
const CARLA = usuario(6, 'carla.modelo', 'Carla Modelo');

function linha(extra: Partial<LinhaAuditoria> = {}): LinhaAuditoria {
  return {
    id: 100,
    usuario_id: 4,
    login: 'ana.exemplo',
    metodo: 'PUT',
    rota: '/api/usuarios/{id}',
    alvo: { id: 5 },
    status: 200,
    criado_em: '2026-10-17T10:00:05',
    ...extra,
  };
}

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

let http: HttpTestingController;
let anexados: HTMLElement[] = [];

function configurar(): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: new StatusFalso() },
      { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).eu.set({
    tipo: 'master',
    id: null,
    login: null,
    nome: 'Administrador',
    trocar_senha: false,
    perfil: 'ATENDIMENTO',
    permissoes: {},
  } as Eu);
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

function criar(): ComponentFixture<AuditoriaPage> {
  const f = TestBed.createComponent(AuditoriaPage);
  document.body.appendChild(f.nativeElement);
  anexados.push(f.nativeElement);
  f.detectChanges();
  return f;
}

function pedidos(): TestRequest[] {
  return http.match((r: HttpRequest<unknown>) => r.url === URL);
}

function umPedido(): TestRequest {
  const p = pedidos();
  expect(p.length, 'um GET /api/auditoria').toBe(1);
  return p[0];
}

function params(r: TestRequest): Record<string, string> {
  const p = r.request.params;
  return Object.fromEntries(p.keys().map((k) => [k, p.get(k)!]));
}

async function abrir(pagina: unknown = { itens: [linha()], proximo: null }, usuarios: unknown = [ANA, BRUNO]): Promise<ComponentFixture<AuditoriaPage>> {
  const f = criar();
  http.expectOne('/api/usuarios').flush(usuarios as Qualquer);
  umPedido().flush(pagina as Qualquer);
  await estabilizar(f);
  return f;
}

function responder(req: TestRequest, status: number, corpo: unknown = { detail: 'falhou' }): void {
  if (status === 0) req.error(new ProgressEvent('error'), { status: 0, statusText: 'Unknown Error' });
  else req.flush(corpo as Qualquer, { status, statusText: 'x' });
}

function el(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function texto(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

function botao(onde: ParentNode, rotulo: string): HTMLButtonElement | undefined {
  return Array.from(onde.querySelectorAll<HTMLButtonElement>('button')).find((b) => texto(b) === rotulo);
}

async function clicar(f: ComponentFixture<unknown>, b: HTMLElement | null | undefined, nome = 'botão'): Promise<void> {
  expect(b, nome).toBeTruthy();
  b!.focus();
  b!.click();
  await estabilizar(f);
}

async function mudar(f: ComponentFixture<unknown>, sel: string, valor: string, evento: 'input' | 'change' = 'change'): Promise<void> {
  const c = el(f).querySelector<HTMLInputElement | HTMLSelectElement>(sel)!;
  expect(c, sel).not.toBeNull();
  c.value = valor;
  c.dispatchEvent(new Event(evento));
  await estabilizar(f, 1);
}

const filtrarB = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLButtonElement>('form button[type="submit"]')!;
const maisB = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLButtonElement>('button[data-acao="mais"]');
const linhas = (f: ComponentFixture<unknown>) => Array.from(el(f).querySelectorAll<HTMLTableRowElement>('tbody tr'));
const resultado = (f: ComponentFixture<unknown>) => el(f).querySelector('section[aria-labelledby="auditoria-titulo-resultado"]')!;

function enviarForm(f: ComponentFixture<unknown>): Event {
  const e = new Event('submit', { cancelable: true });
  el(f).querySelector('form')!.dispatchEvent(e);
  return e;
}

const AJUDA = 'app-ajuda, app-como-funciona, app-apoio';

function classesForaDoDesignSystem(raiz: HTMLElement): string[] {
  const ruins: string[] = [];
  if (raiz.classList.length) ruins.push(`host: ${raiz.className}`);
  for (const e of Array.from(raiz.querySelectorAll<HTMLElement>('*'))) {
    if (e.closest(AJUDA)) continue;
    const tag = e.tagName.toLowerCase();
    if (tag === 'ng-icon' || tag.startsWith('hlm-') || tag.startsWith('brn-')) ruins.push(tag);
    for (const a of Array.from(e.attributes)) if (/^(hlm|brn)/i.test(a.name)) ruins.push(`${tag}[${a.name}]`);
    for (const c of Array.from(e.classList)) if (!/^(otz-|pi$|pi-|auditoria__)/.test(c)) ruins.push(`${tag}.${c}`);
  }
  return ruins;
}

// O \b do JavaScript só conhece ASCII: /\bbot\b/ casaria com "botões". Fronteira com letras Unicode.
const PROIBIDOS = [/assistente/i, /(?<![\p{L}\p{N}_])bot(?![\p{L}\p{N}_])/iu, /atendentes?/i, /evolution|manager/i, /[A-Z]+_[A-Z_]+/];

function vocabularioRuim(raiz: HTMLElement): string[] {
  const textos = [raiz.textContent ?? ''];
  for (const e of Array.from(raiz.querySelectorAll('*'))) {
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
    if (c.hidden || c.style.opacity === '0' || c.style.display === 'none') ruins.push(`escondido: ${texto(c)}`);
    for (const k of Array.from(c.classList)) if (/opacity-0|hidden|invisible|sr-only/.test(k)) ruins.push(`${k}: ${texto(c)}`);
  }
  return ruins;
}

interface Estado {
  nome: string;
  montar: () => Promise<ComponentFixture<AuditoriaPage>>;
}

const ESTADOS: Estado[] = [
  {
    nome: 'carregando',
    montar: async () => {
      const f = criar();
      await estabilizar(f);
      return f;
    },
  },
  {
    nome: 'erro',
    montar: async () => {
      const f = criar();
      responder(umPedido(), 500, { detail: 'Banco de exemplo indisponível' });
      await estabilizar(f);
      return f;
    },
  },
  { nome: 'vazio sem filtro', montar: () => abrir({ itens: [], proximo: null }) },
  {
    nome: 'vazio com filtro',
    montar: async () => {
      const f = await abrir({ itens: [], proximo: null });
      await mudar(f, '#auditoria-usuario', 'master'); // Spec 40, D10: filtra na hora
      umPedido().flush({ itens: [], proximo: null });
      await estabilizar(f);
      return f;
    },
  },
  {
    nome: 'normal com mais',
    montar: () =>
      abrir({
        itens: [
          linha(),
          linha({ id: 99, usuario_id: null, login: '', status: 403, metodo: 'DELETE', rota: '/api/rota/desconhecida', alvo: null }),
          linha({ id: 98, status: 302 }),
        ],
        proximo: 98,
      }),
  },
  {
    nome: 'carregando mais',
    montar: async () => {
      const f = await abrir({ itens: [linha()], proximo: 100 });
      await clicar(f, maisB(f));
      return f;
    },
  },
  {
    nome: 'erro do carregar mais',
    montar: async () => {
      const f = await abrir({ itens: [linha()], proximo: 100 });
      await clicar(f, maisB(f));
      responder(umPedido(), 500, { detail: 'Página de exemplo falhou' });
      await estabilizar(f);
      return f;
    },
  },
];

async function cadaEstado(visitar: (nome: string, f: ComponentFixture<AuditoriaPage>) => Promise<void> | void): Promise<void> {
  for (const e of ESTADOS) {
    TestBed.resetTestingModule();
    configurar();
    const f = await e.montar();
    await visitar(e.nome, f);
    f.destroy();
    for (const a of anexados) a.remove();
    anexados = [];
  }
}

beforeEach(() => configurar());

afterEach(() => {
  for (const a of anexados) a.remove();
  anexados = [];
  localStorage.clear();
  vi.restoreAllMocks();
});

// ==========================================================================================
describe('CA23.1 Auditoria: só o design system, em todos os estados', () => {
  it('test_ca23_1_classes_atributos_e_host_em_todos_os_estados', async () => {
    await cadaEstado((nome, f) => {
      expect(classesForaDoDesignSystem(el(f)), nome).toEqual([]);
      const proibidos = Array.from(el(f).querySelectorAll('ng-icon, hlm-spinner, hlm-native-select')).filter((e) => !e.closest(AJUDA));
      expect(proibidos.map((e) => e.tagName), nome).toEqual([]);
    });
  });

  it('test_ca23_1_sem_classes_ng_do_forms_module_depois_de_mexer_nos_filtros', async () => {
    const f = await abrir();
    await mudar(f, '#auditoria-usuario', '4');
    await mudar(f, '#auditoria-desde', '2026-10-01', 'input');
    for (const e of Array.from(el(f).querySelectorAll('form, select, input'))) {
      expect(Array.from(e.classList).filter((c) => c.startsWith('ng-')), e.outerHTML.slice(0, 80)).toEqual([]);
    }
  });
});

// ==========================================================================================
describe('CA23.12 Auditoria, normal', () => {
  it('test_ca23_12_cabecalho_ajuda_e_filtros_com_label', async () => {
    const f = await abrir();
    expect(texto(el(f).querySelector('h1'))).toBe('Auditoria');
    expect(texto(el(f).querySelector('.otz-cabecalho-pagina__subtitulo'))).toBe(
      'Cada alteração feita no painel: quem, quando, o que e como terminou.',
    );
    expect(el(f).querySelector('.otz-card app-como-funciona')?.getAttribute('data-como-funciona')).toBe('auditoria.comoFunciona');
    const filtros = el(f).querySelector('section.otz-card[aria-label="Filtros"] form.otz-filtros[aria-label="Filtros da auditoria"]')!;
    expect(filtros).not.toBeNull();
    expect(filtros.hasAttribute('novalidate')).toBe(true);
    for (const [id, rotulo] of [
      ['auditoria-usuario', 'Quem'],
      ['auditoria-desde', 'De'],
      ['auditoria-ate', 'Até'],
    ]) {
      expect(texto(filtros.querySelector(`label[for="${id}"]`)), id).toBe(rotulo);
      expect(filtros.querySelector(`#${id}.otz-campo__controle`), id).not.toBeNull();
    }
    expect(el(f).querySelector<HTMLInputElement>('#auditoria-desde')!.type).toBe('date');
    expect(el(f).querySelector<HTMLInputElement>('#auditoria-ate')!.type).toBe('date');
    expect(el(f).querySelector('#auditoria-usuario')!.tagName).toBe('SELECT');
    // Spec 40, D10: os filtros valem na hora, sem botão Filtrar
    expect(filtrarB(f)).toBeNull();
    expect(texto(el(f).querySelector('form'))).not.toContain('Filtrar');
  });

  it('test_ca23_12_titulo_tag_e_tabela_com_as_cinco_colunas', async () => {
    const f = await abrir();
    const h2 = el(f).querySelector('h2#auditoria-titulo-resultado')!;
    expect(texto(h2)).toBe('Alterações');
    expect(h2.getAttribute('tabindex')).toBe('-1');
    expect(texto(resultado(f).querySelector('.otz-secao__contadores .otz-tag--neutra'))).toBe('Mais novas primeiro');
    const tabela = resultado(f).querySelector('table.otz-tabela[aria-labelledby="auditoria-titulo-resultado"]')!;
    expect(tabela.closest('.otz-tabela-rolagem')).not.toBeNull();
    expect(Array.from(tabela.querySelectorAll('thead th[scope="col"]')).map(texto)).toEqual(['Quando', 'Quem', 'Ação', 'Alvo', 'Resultado']);
  });

  it('test_ca23_12_celulas_quando_quem_acao_alvo_resultado', async () => {
    const f = await abrir({
      itens: [
        linha(),
        linha({ id: 99, usuario_id: null, login: '', metodo: 'POST', rota: '/api/rota/nova', alvo: null, status: 500, criado_em: '2026-01-02T03:04:05' }),
        linha({ id: 98, metodo: 'POST', rota: 'constructor', alvo: { constructor: 3, __proto__: 4 } as Qualquer }),
        linha({ id: 97, metodo: 'DELETE', rota: 'toString', alvo: 'formato errado' as Qualquer }),
        linha({ id: 96, rota: '__proto__', alvo: [7, 8] as Qualquer }),
      ],
      proximo: null,
    });
    const [a, b, c, d, e] = linhas(f);
    expect(a.getAttribute('data-status')).toBe('200');
    expect(texto(a.cells[0])).toBe('17/10/2026 10:00:05');
    expect(a.cells[0].classList.contains('otz-num')).toBe(true);
    expect(texto(a.cells[1].querySelector('code'))).toBe('ana.exemplo');
    expect(texto(a.cells[2])).toBe('Alterou um usuário');
    expect(a.cells[2].querySelector('code')).toBeNull();
    expect(texto(a.cells[3])).toBe('nº 5');
    expect(texto(b.cells[0])).toBe('02/01/2026 03:04:05');
    expect(texto(b.cells[1])).toBe('Administrador');
    expect(b.cells[1].querySelector('code')).toBeNull();
    expect(texto(b.cells[2].querySelector('code'))).toBe('POST /api/rota/nova');
    expect(texto(b.cells[3].querySelector('em'))).toBe('nenhum');
    expect(texto(c.cells[2].querySelector('code'))).toBe('POST constructor');
    expect(texto(d.cells[2].querySelector('code'))).toBe('DELETE toString');
    expect(texto(e.cells[2].querySelector('code'))).toBe('PUT __proto__');
    // Alvo com formato errado: texto ou "nenhum", nunca [object Object] nem função
    expect(texto(d.cells[3].querySelector('em'))).toBe('nenhum');
    for (const l of [c, d, e]) expect(l.textContent).not.toMatch(/\[object Object\]|function|native code|undefined/);
    expect(texto(c.cells[3])).toContain('constructor 3');
    // Resultado: tag + o código em <code>
    expect(texto(a.cells[4].querySelector('.otz-tag'))).toBe('Feito');
    expect(texto(a.cells[4].querySelector('code'))).toBe('200');
    expect(texto(b.cells[4].querySelector('code'))).toBe('500');
  });

  it('test_ca23_12_login_e_alvo_hostis_aparecem_como_texto', async () => {
    const f = await abrir({
      itens: [linha({ login: '<img src=x onerror=alert(1)>‮ana', alvo: { '<b>x</b>': 1 } as Qualquer })],
      proximo: null,
    });
    expect(resultado(f).querySelector('tbody img, tbody b')).toBeNull();
    expect(texto(linhas(f)[0].cells[1])).toContain('<img src=x onerror=alert(1)>');
    expect(texto(linhas(f)[0].cells[3])).toContain('<b>x</b> 1');
  });
});

// ==========================================================================================
describe('CA23.13 Auditoria, resultado', () => {
  const CASOS: [number, 'concluido' | 'erro', string][] = [
    [200, 'concluido', 'Feito'],
    [201, 'concluido', 'Feito'],
    [204, 'concluido', 'Feito'],
    [299, 'concluido', 'Feito'],
    [199, 'erro', 'Falhou (HTTP 199)'],
    [300, 'erro', 'Falhou (HTTP 300)'],
    [302, 'erro', 'Falhou (HTTP 302)'],
    [401, 'erro', 'Recusado: sessão encerrada'],
    [403, 'erro', 'Recusado: sem permissão'],
    [404, 'erro', 'Não encontrado'],
    [409, 'erro', 'Recusado pelo servidor'],
    [422, 'erro', 'Recusado pelo servidor'],
    [500, 'erro', 'Falhou (HTTP 500)'],
    [0, 'erro', 'Falhou (HTTP 0)'],
  ];

  it('test_ca23_13_tag_do_resultado_verde_so_no_2xx', () => {
    for (const [status, tag] of CASOS) expect(tagDoResultado(status), String(status)).toBe(tag);
    expect(tagDoResultado(Number.NaN)).toBe('erro');
    expect(tagDoResultado(-200)).toBe('erro');
  });

  it('test_ca23_13_cada_status_com_tag_icone_texto_e_data_resultado', async () => {
    const f = await abrir({ itens: CASOS.map(([status], i) => linha({ id: 500 - i, status })), proximo: null });
    const ls = linhas(f);
    expect(ls.length).toBe(CASOS.length);
    CASOS.forEach(([status, tag, rotulo], i) => {
      const celula = ls[i].cells[4];
      expect(ls[i].getAttribute('data-status')).toBe(String(status));
      const marca = celula.querySelector('[data-resultado]')!;
      expect(marca.getAttribute('data-resultado'), String(status)).toBe(tag);
      const t = celula.querySelector('.otz-tag')!;
      expect(t.classList.contains(tag === 'concluido' ? 'otz-tag--concluido' : 'otz-tag--erro'), String(status)).toBe(true);
      expect(t.classList.contains(tag === 'concluido' ? 'otz-tag--erro' : 'otz-tag--concluido'), String(status)).toBe(false);
      expect(t.querySelector(tag === 'concluido' ? 'i.pi-check-circle' : 'i.pi-times-circle'), String(status)).not.toBeNull();
      expect(texto(t), String(status)).toBe(rotulo);
      expect(texto(celula.querySelector('code')), String(status)).toBe(String(status));
      // O texto da célula continua com o rótulo e o código (spec 13)
      expect(texto(celula)).toContain(rotulo);
    });
  });
});

// ==========================================================================================
describe('CA23.14 Auditoria, filtros', () => {
  it('test_ca23_14_quem_lista_todos_administrador_e_nome_login', async () => {
    const f = await abrir(undefined, [ANA, { ...BRUNO, nome: '<b>Bruno</b> 😀' }]);
    const opcoes = Array.from(el(f).querySelectorAll<HTMLOptionElement>('#auditoria-usuario option'));
    expect(opcoes.map((o) => [o.value, texto(o)])).toEqual([
      ['', 'Todos'],
      ['master', 'Administrador'],
      ['4', 'Ana Exemplo (ana.exemplo)'],
      ['5', '<b>Bruno</b> 😀 (bruno.teste)'],
    ]);
    expect(el(f).querySelector('#auditoria-usuario b')).toBeNull();
  });

  it('test_ca23_14_lista_de_usuarios_que_nao_e_lista_ou_falha_nao_quebra_os_filtros', async () => {
    const f = criar();
    responder(http.expectOne('/api/usuarios'), 500);
    umPedido().flush({ itens: [linha()], proximo: null });
    await estabilizar(f);
    expect(Array.from(el(f).querySelectorAll('#auditoria-usuario option')).map(texto)).toEqual(['Todos', 'Administrador']);
    expect(linhas(f).length).toBe(1);
  });

  it('test_ca23_14_opcao_escolhida_sobrevive_a_lista_que_chega_depois', async () => {
    // A lista de usuários já está no serviço (de outra tela) e chega de novo, em outra ordem, depois
    // da escolha
    TestBed.inject(UsuariosService).lista.set([ANA, BRUNO]);
    const f = criar();
    const recarga = http.expectOne('/api/usuarios');
    umPedido().flush({ itens: [], proximo: null });
    await estabilizar(f);
    await mudar(f, '#auditoria-usuario', '5');
    expect(params(umPedido())).toEqual({ usuario: '5' });
    recarga.flush([CARLA, { ...BRUNO }, { ...ANA }]);
    await estabilizar(f);
    const select = el(f).querySelector<HTMLSelectElement>('#auditoria-usuario')!;
    expect(select.value).toBe('5');
    expect(texto(select.selectedOptions[0])).toBe('Bruno Teste (bruno.teste)');
  });

  it('test_ca23_14_opcao_administrador_mantida_quando_a_lista_chega_depois', async () => {
    const f = criar();
    const recarga = http.expectOne('/api/usuarios');
    umPedido().flush({ itens: [], proximo: null });
    await estabilizar(f);
    await mudar(f, '#auditoria-usuario', 'master');
    recarga.flush([ANA, BRUNO, CARLA]);
    await estabilizar(f);
    expect(el(f).querySelector<HTMLSelectElement>('#auditoria-usuario')!.value).toBe('master');
  });

  it('test_ca23_14_parametros_iguais_aos_de_hoje_e_vazios_omitidos', async () => {
    const f = criar();
    http.expectOne('/api/usuarios').flush([ANA]);
    expect(params(umPedido())).toEqual({});
    await estabilizar(f);
    // Spec 40, D10: cada mudança filtra na hora
    await mudar(f, '#auditoria-usuario', '4');
    expect(params(umPedido())).toEqual({ usuario: '4' });
    await mudar(f, '#auditoria-desde', '2026-10-01', 'input');
    expect(params(umPedido())).toEqual({ usuario: '4', desde: '2026-10-01' });
    await mudar(f, '#auditoria-ate', '2026-10-17');
    const r = umPedido();
    expect(params(r)).toEqual({ usuario: '4', desde: '2026-10-01', ate: '2026-10-17' });
    expect(r.request.method).toBe('GET');
    r.flush({ itens: [], proximo: null });
    await estabilizar(f);
    // Limpar os campos: os vazios saem dos parâmetros
    await mudar(f, '#auditoria-usuario', '');
    expect(params(umPedido())).toEqual({ desde: '2026-10-01', ate: '2026-10-17' });
    await mudar(f, '#auditoria-desde', '', 'input');
    expect(params(umPedido())).toEqual({ ate: '2026-10-17' });
  });

  it('test_ca23_14_mudar_o_filtro_limpa_a_tabela_e_busca_na_hora_e_enter_nao_repete', async () => {
    const f = await abrir({ itens: [linha(), linha({ id: 99 })], proximo: 99 });
    expect(linhas(f).length).toBe(2);
    await mudar(f, '#auditoria-usuario', 'master');
    // A tabela some na hora (carregando sem linhas)
    expect(linhas(f).length).toBe(0);
    expect(texto(resultado(f))).toContain('Carregando a auditoria');
    expect(maisB(f)).toBeNull();
    umPedido().flush({ itens: [linha({ id: 1, usuario_id: null })], proximo: null });
    await estabilizar(f);
    expect(linhas(f).length).toBe(1);
    // Enter no formulário: o submit só previne o padrão (a página não recarrega) e não repete a busca
    const e = enviarForm(f);
    await estabilizar(f);
    expect(e.defaultPrevented).toBe(true);
    expect(pedidos()).toEqual([]);
  });

  it('test_ca23_14_mudar_os_campos_busca_na_hora_um_pedido_por_mudanca', async () => {
    const f = await abrir();
    await mudar(f, '#auditoria-usuario', '4');
    await mudar(f, '#auditoria-desde', '2026-10-01', 'input');
    await mudar(f, '#auditoria-ate', '2026-10-02');
    const todos = pedidos();
    expect(todos.length).toBe(3);
    expect(params(todos[2])).toEqual({ usuario: '4', desde: '2026-10-01', ate: '2026-10-02' });
    // O mesmo valor em input e change não busca duas vezes
    await mudar(f, '#auditoria-ate', '2026-10-02', 'input');
    expect(pedidos()).toEqual([]);
  });
});

// ==========================================================================================
describe('CA23.15 Auditoria, paginação', () => {
  it('test_ca23_15_mostrar_mais_so_com_proximo_numerico', async () => {
    for (const proximo of ['50', null, undefined, {}, [50], true]) {
      TestBed.resetTestingModule();
      configurar();
      const f = await abrir({ itens: [linha()], proximo });
      expect(maisB(f), JSON.stringify(proximo)).toBeNull();
      f.destroy();
    }
    TestBed.resetTestingModule();
    configurar();
    const f = await abrir({ itens: [linha()], proximo: 0 });
    // 0 é número: o botão aparece (o servidor decide o que é a próxima página)
    expect(maisB(f)).not.toBeNull();
  });

  it('test_ca23_15_mais_pede_antes_de_e_acrescenta_no_fim', async () => {
    const f = await abrir({ itens: [linha({ id: 100 }), linha({ id: 99 })], proximo: 99 });
    const mais = maisB(f)!;
    expect(texto(mais)).toBe('Mostrar mais antigas');
    expect(mais.classList.contains('otz-botao--secundario')).toBe(true);
    expect(mais.querySelector('i.pi-angle-down')).not.toBeNull();
    await clicar(f, mais);
    const r = umPedido();
    expect(params(r)).toEqual({ antes_de: '99' });
    // Em voo: desabilitado com aria-busy e spinner; as linhas ficam
    expect(maisB(f)!.disabled).toBe(true);
    expect(maisB(f)!.getAttribute('aria-busy')).toBe('true');
    expect(maisB(f)!.querySelector('i.pi-spinner.pi-spin')).not.toBeNull();
    expect(linhas(f).length).toBe(2);
    expect(resultado(f).querySelector('.otz-estado[aria-busy]')).toBeNull();
    // Duplo clique no meio: nenhum pedido a mais
    maisB(f)!.click();
    await estabilizar(f);
    expect(pedidos()).toEqual([]);
    r.flush({ itens: [linha({ id: 98 }), linha({ id: 97 })], proximo: 97 });
    await estabilizar(f);
    expect(linhas(f).map((l) => l.cells.length)).toEqual([5, 5, 5, 5]);
    expect(maisB(f)!.disabled).toBe(false);
    expect(maisB(f)!.getAttribute('aria-busy')).toBeNull();
    expect(document.activeElement).toBe(maisB(f));
  });

  it('test_ca23_15_mais_usa_o_filtro_atual_que_vale_na_hora', async () => {
    const f = criar();
    http.expectOne('/api/usuarios').flush([ANA, BRUNO]);
    umPedido().flush({ itens: [], proximo: null });
    await estabilizar(f);
    await mudar(f, '#auditoria-usuario', '4');
    umPedido().flush({ itens: [], proximo: null });
    await estabilizar(f);
    await mudar(f, '#auditoria-desde', '2026-10-01', 'input');
    umPedido().flush({ itens: [linha({ id: 100 })], proximo: 100 });
    await estabilizar(f);
    await clicar(f, maisB(f));
    expect(params(umPedido())).toEqual({ usuario: '4', desde: '2026-10-01', antes_de: '100' });
  });

  it('test_ca23_15_ultima_pagina_tira_o_botao_e_foca_o_titulo', async () => {
    const f = await abrir({ itens: [linha({ id: 100 })], proximo: 100 });
    await clicar(f, maisB(f));
    umPedido().flush({ itens: [linha({ id: 50 })], proximo: null });
    await estabilizar(f);
    expect(maisB(f)).toBeNull();
    expect(linhas(f).length).toBe(2);
    const h2 = el(f).querySelector('#auditoria-titulo-resultado');
    expect(document.activeElement).toBe(h2);
  });

  it('test_ca23_15_erro_na_pagina_seguinte_mantem_as_linhas_e_tenta_o_mesmo_antes_de', async () => {
    const f = await abrir({ itens: [linha({ id: 100 }), linha({ id: 99 })], proximo: 99 });
    await clicar(f, maisB(f));
    responder(umPedido(), 500, { detail: 'Página de exemplo falhou' });
    await estabilizar(f);
    expect(linhas(f).length).toBe(2);
    const msg = resultado(f).querySelector('.otz-mensagem.otz-mensagem--erro[role="alert"]')!;
    expect(msg).not.toBeNull();
    expect(texto(msg)).toContain('Página de exemplo falhou');
    expect(msg.querySelector('i.pi[aria-hidden="true"]')).not.toBeNull();
    // Abaixo da tabela
    const tabela = resultado(f).querySelector('.otz-tabela-rolagem')!;
    expect(tabela.compareDocumentPosition(msg) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    // O estado de erro da primeira página não aparece
    expect(resultado(f).querySelector('.otz-estado')).toBeNull();
    expect(maisB(f)).toBeNull();
    const tentar = botao(msg, 'Tentar de novo')!;
    expect(tentar.classList.contains('otz-botao--secundario')).toBe(true);
    expect(document.activeElement).toBe(tentar);
    await clicar(f, tentar);
    expect(document.activeElement).not.toBe(document.body);
    expect(params(umPedido())).toEqual({ antes_de: '99' });
  });

  it('test_ca23_15_erro_na_pagina_seguinte_e_depois_sucesso', async () => {
    const f = await abrir({ itens: [linha({ id: 100 })], proximo: 100 });
    await clicar(f, maisB(f));
    responder(umPedido(), 0);
    await estabilizar(f);
    expect(texto(resultado(f).querySelector('[role="alert"]'))).toContain('Sem conexão com o servidor.');
    await clicar(f, botao(resultado(f), 'Tentar de novo'));
    umPedido().flush({ itens: [linha({ id: 60 })], proximo: null });
    await estabilizar(f);
    expect(linhas(f).length).toBe(2);
    expect(resultado(f).querySelector('[role="alert"]')).toBeNull();
    expect(document.activeElement).not.toBe(document.body);
  });

  it('test_ca23_15_troca_de_filtro_com_a_pagina_a_caminho_descarta_a_resposta_velha', async () => {
    const f = await abrir({ itens: [linha({ id: 100, login: 'antiga' })], proximo: 100 });
    await clicar(f, maisB(f));
    const velha = umPedido();
    await mudar(f, '#auditoria-usuario', 'master');
    const nova = umPedido();
    expect(params(nova)).toEqual({ usuario: 'master' });
    // A velha chega depois
    if (!velha.cancelled) velha.flush({ itens: [linha({ id: 99, login: 'pagina.velha' })], proximo: 99 });
    await estabilizar(f);
    expect(texto(resultado(f))).not.toContain('pagina.velha');
    expect(texto(resultado(f))).toContain('Carregando a auditoria');
    nova.flush({ itens: [linha({ id: 7, usuario_id: null })], proximo: null });
    await estabilizar(f);
    expect(linhas(f).length).toBe(1);
    expect(texto(resultado(f))).not.toContain('antiga');
    expect(texto(resultado(f))).not.toContain('pagina.velha');
  });

  it('test_ca23_15_erro_velho_depois_da_troca_de_filtro_nao_aparece', async () => {
    const f = await abrir({ itens: [linha({ id: 100 })], proximo: 100 });
    await clicar(f, maisB(f));
    const velha = umPedido();
    await mudar(f, '#auditoria-usuario', 'master');
    const nova = umPedido();
    if (!velha.cancelled) responder(velha, 500, { detail: 'erro velho' });
    await estabilizar(f);
    expect(texto(resultado(f))).not.toContain('erro velho');
    nova.flush({ itens: [], proximo: null });
    await estabilizar(f);
    expect(texto(resultado(f))).toContain('Nenhuma alteração registrada');
  });
});

// ==========================================================================================
describe('CA23.16 Auditoria, estados', () => {
  it('test_ca23_16_carregando_so_sem_linhas', async () => {
    const f = criar();
    await estabilizar(f);
    const estado = resultado(f).querySelector('.otz-estado[aria-busy="true"]')!;
    expect(texto(estado)).toContain('Carregando a auditoria');
    expect(estado.querySelector('img[alt=""]')?.getAttribute('src')).toContain('wait.svg');
    expect(estado.querySelectorAll('.otz-esqueleto').length).toBeGreaterThan(0);
    expect(el(f).querySelector('h2#auditoria-titulo-resultado')).not.toBeNull();
    umPedido().flush({ itens: [linha()], proximo: 100 });
    await estabilizar(f);
    await clicar(f, maisB(f));
    expect(resultado(f).querySelector('.otz-estado')).toBeNull();
  });

  it('test_ca23_16_vazio_sem_filtro_aplicado', async () => {
    const f = await abrir({ itens: [], proximo: null });
    const estado = resultado(f).querySelector('.otz-estado')!;
    expect(estado.querySelector('img[alt=""]')?.getAttribute('src')).toContain('empty-state.svg');
    expect(texto(estado.querySelector('.otz-estado__titulo'))).toBe('Nenhuma alteração registrada');
    expect(texto(estado.querySelector('.otz-estado__texto'))).toBe('Quando alguém alterar algo no painel, a alteração aparece aqui.');
    expect(resultado(f).querySelector('table')).toBeNull();
    expect(resultado(f).querySelector('.otz-secao__contadores')).toBeNull();
    expect(el(f).querySelector('h2#auditoria-titulo-resultado')).not.toBeNull();
  });

  for (const [campo, valor] of [
    ['#auditoria-usuario', 'master'],
    ['#auditoria-desde', '2026-10-01'],
    ['#auditoria-ate', '2026-10-01'],
  ]) {
    it(`test_ca23_16_vazio_com_filtro_aplicado ${campo}`, async () => {
      const f = await abrir({ itens: [], proximo: null });
      await mudar(f, campo, valor); // Spec 40, D10: filtra na hora
      umPedido().flush({ itens: [], proximo: null });
      await estabilizar(f);
      const estado = resultado(f).querySelector('.otz-estado')!;
      expect(estado.querySelector('img[alt=""]')?.getAttribute('src')).toContain('search.svg');
      expect(texto(estado.querySelector('.otz-estado__titulo'))).toBe('Nenhuma alteração registrada');
      expect(texto(estado.querySelector('.otz-estado__texto'))).toBe(
        'Não há alteração com esses filtros. Mude a pessoa ou o período.',
      );
      // Limpa o campo: busca de novo sem filtro e o vazio volta a ser o "sem filtro"
      await mudar(f, campo, '');
      umPedido().flush({ itens: [], proximo: null });
      await estabilizar(f);
      expect(resultado(f).querySelector('img')?.getAttribute('src')).toContain('empty-state.svg');
    });
  }

  for (const corpo of [{ itens: 'x', proximo: null }, { itens: null }, null, [linha()], 'texto', {}]) {
    it(`test_ca23_16_itens_que_nao_sao_lista_viram_vazio ${JSON.stringify(corpo).slice(0, 40)}`, async () => {
      const f = await abrir(corpo);
      expect(texto(resultado(f))).toContain('Nenhuma alteração registrada');
      expect(resultado(f).querySelector('[role="alert"]')).toBeNull();
      expect(maisB(f)).toBeNull();
    });
  }

  for (const [caso, status, corpo, esperado] of [
    ['detail', 500, { detail: 'Banco de exemplo indisponível' }, 'Banco de exemplo indisponível'],
    ['422 de data inválida', 422, { detail: [{ loc: ['query', 'desde'], msg: 'data inválida' }] }, 'desde: data inválida'],
    ['sem detail', 502, '<html>x</html>', 'Não foi possível carregar a auditoria. (HTTP 502)'],
    ['rede fora', 0, null, 'Sem conexão com o servidor.'],
    ['detail com HTML', 500, { detail: '<img src=x onerror=alert(1)>falhou' }, '<img src=x onerror=alert(1)>falhou'],
  ] as [string, number, unknown, string][]) {
    it(`test_ca23_16_erro_da_primeira_pagina_${caso}`, async () => {
      const f = criar();
      http.expectOne('/api/usuarios').flush([]);
      responder(umPedido(), status, corpo);
      await estabilizar(f);
      const alerta = resultado(f).querySelector('.otz-estado[role="alert"]')!;
      expect(alerta).not.toBeNull();
      expect(texto(alerta)).toContain('Não conseguimos carregar a auditoria');
      expect(texto(alerta.querySelector('.otz-estado__texto'))).toBe(esperado);
      expect(alerta.querySelector('img:not(.otz-estado__ilustracao)')).toBeNull();
      expect(alerta.querySelector('img.otz-estado__ilustracao[alt=""]')?.getAttribute('src')).toContain('generic-system-error.svg');
      expect(el(f).querySelector('h2#auditoria-titulo-resultado')).not.toBeNull();
      const tentar = botao(alerta, 'Tentar de novo')!;
      expect(tentar.classList.contains('otz-botao--secundario')).toBe(true);
      await clicar(f, tentar);
      // Refaz a busca do zero (sem antes_de)
      const r = umPedido();
      expect(params(r)).toEqual({});
      expect(document.activeElement?.id).toBe('auditoria-titulo-resultado');
      r.flush({ itens: [linha()], proximo: null });
      await estabilizar(f);
      expect(linhas(f).length).toBe(1);
      expect(document.activeElement?.id).toBe('auditoria-titulo-resultado');
    });
  }

  it('test_ca23_16_tentar_de_novo_usa_o_filtro_atual', async () => {
    const f = criar();
    http.expectOne('/api/usuarios').flush([ANA]);
    responder(umPedido(), 500);
    await estabilizar(f);
    await mudar(f, '#auditoria-usuario', '4');
    responder(umPedido(), 500); // o filtro já buscou na hora e falhou de novo
    await estabilizar(f);
    await clicar(f, botao(resultado(f), 'Tentar de novo'));
    expect(params(umPedido())).toEqual({ usuario: '4' });
  });
});

// ==========================================================================================
describe('CA23.22 Auditoria, sair da tela', () => {
  it('test_ca23_22_destruir_com_a_primeira_pagina_em_voo_cancela_o_pedido', async () => {
    const erros = vi.spyOn(console, 'error');
    const f = criar();
    await estabilizar(f);
    const r = umPedido();
    f.destroy();
    expect(r.cancelled).toBe(true);
    await new Promise((x) => setTimeout(x, 0));
    expect(erros).not.toHaveBeenCalled();
  });

  it('test_ca23_22_destruir_com_a_pagina_seguinte_em_voo_cancela_o_pedido', async () => {
    const f = await abrir({ itens: [linha()], proximo: 100 });
    await clicar(f, maisB(f));
    const r = umPedido();
    f.destroy();
    expect(r.cancelled).toBe(true);
  });
});

// ==========================================================================================
describe('CA23.23 Auditoria, foco', () => {
  it('test_ca23_23_destino_existe_com_tabindex_em_todos_os_estados', async () => {
    await cadaEstado((nome, f) => {
      expect(el(f).querySelector('h2#auditoria-titulo-resultado')?.getAttribute('tabindex'), nome).toBe('-1');
    });
  });

  it('test_ca23_23_mostrar_mais_na_ultima_pagina_nunca_deixa_o_foco_no_body', async () => {
    const f = await abrir({ itens: [linha({ id: 100 })], proximo: 100 });
    await clicar(f, maisB(f));
    umPedido().flush({ itens: [], proximo: null });
    await estabilizar(f);
    expect(document.activeElement).not.toBe(document.body);
    expect(document.activeElement?.id).toBe('auditoria-titulo-resultado');
  });
});

// ==========================================================================================
describe('CA23.24 e CA23.25 Auditoria, vocabulário, status, ícones e controles', () => {
  it('test_ca23_24_nenhum_termo_proibido_em_todos_os_estados_com_a_ajuda_aberta', async () => {
    await cadaEstado(async (nome, f) => {
      for (const b of Array.from(el(f).querySelectorAll<HTMLButtonElement>('app-como-funciona button[aria-expanded="false"]'))) b.click();
      await estabilizar(f, 1);
      expect(vocabularioRuim(el(f)), nome).toEqual([]);
    });
  });

  it('test_ca23_25_icones_botoes_e_nada_escondido_em_todos_os_estados', async () => {
    await cadaEstado((nome, f) => {
      expect(problemasDeControles(el(f)), nome).toEqual([]);
      // Todo resultado é tag com texto
      for (const c of Array.from(el(f).querySelectorAll('[data-resultado]'))) {
        expect(c.querySelector('.otz-tag'), nome).not.toBeNull();
        expect(texto(c.querySelector('.otz-tag')), nome).not.toBe('');
      }
    });
  });
});
