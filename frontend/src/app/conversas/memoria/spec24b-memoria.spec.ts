// QA da spec 24b (painel), Memória, só o que mudou: abas tablist/tab com setas, Home e End,
// Mensagens com BolhaMensagem, Fatos em tabela, Perfil em markdown e Resumo em texto puro com
// contador (CA24b.8), guard com perguntarDescarte em Perfil e Resumo (CA24b.6) e respostas
// atrasadas na troca de conversa e na saída (CA24b.7).
// Só dados sintéticos; HttpTestingController; nenhuma rede.
import { ApplicationRef, Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { Route, Router, provideRouter, withComponentInputBinding, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideMarkdown } from 'ngx-markdown';
import { Conversa, Fato, Mensagem, PaginaMensagens, Perfil, Resumo } from '../../core/api';
import { authInterceptor } from '../../core/auth.interceptor';
import { routes } from '../../app.routes';
import { Avisos } from '../../shared/avisos';

@Component({ template: '<p>fora</p>' })
class Fora {}

async function semLazy(r: Route): Promise<Route> {
  const copia: Route = { ...r };
  if (r.loadComponent) {
    const c = await r.loadComponent();
    delete copia.loadComponent;
    copia.component = ((c as { default?: unknown }).default ?? c) as Route['component'];
  }
  if (r.children) copia.children = await Promise.all(r.children.map(semLazy));
  return copia;
}

function conversa(extra: Partial<Conversa> = {}): Conversa {
  return {
    id: 1,
    numero_id: 1,
    numero_apelido: 'Principal',
    jid: 'jid-sintetico-1',
    apelido: 'Ana Exemplo',
    tipo_jid: 'individual',
    destino_tipo: 'AGENTE',
    destino_id: 1,
    destino_nome: 'Secretária Exemplo',
    autorizada: true,
    responder_sempre: false,
    criada_em: '2026-09-01T10:00:00',
    ultima_mensagem_em: null,
    ...extra,
  };
}

function msg(id: number, papel: string, criado_em: string, texto: string): Mensagem {
  return {
    id,
    jid: 'jid-sintetico-1',
    papel: papel as Mensagem['papel'],
    autor_jid: null,
    autor_nome: null,
    conteudo: texto,
    criado_em,
    tipo: 'texto',
    autor: null,
    texto,
  };
}

let http: HttpTestingController;
let rotaConversas: Route;
let banco: {
  conversas: Conversa[];
  paginas: Record<string, PaginaMensagens>;
  fatos: Record<number, Fato[]>;
  perfil: Record<number, Perfil>;
  resumo: Record<number, Resumo>;
  segurar: Set<string>;
};

beforeAll(async () => {
  const pai = routes.find((r) => r.path === '' && r.children)!;
  rotaConversas = await semLazy(pai.children!.find((r) => r.path === 'conversas')!);
});

function servir(r: TestRequest): void {
  const u = r.request.url;
  if (u === '/api/status') return r.flush({ perfil: 'PESSOAL' });
  if (u === '/api/conversas') return r.flush(banco.conversas);
  const m = /^\/api\/conversas\/(\d+)(\/[a-z]+)?$/.exec(u);
  const id = m ? Number(m[1]) : NaN;
  if (m && m[2] === '/mensagens') {
    const antes = r.request.params.get('antes_de');
    return r.flush(banco.paginas[`${id}:${antes ?? ''}`] ?? { mensagens: [], proximo: null });
  }
  if (m && m[2] === '/fatos') return r.flush(banco.fatos[id] ?? []);
  if (m && m[2] === '/perfil') return r.flush(banco.perfil[id] ?? { conteudo_md: '', atualizado_em: null });
  if (m && m[2] === '/resumo') return r.flush(banco.resumo[id] ?? { resumo: '', atualizado_em: null });
  const achada = m && !m[2] ? banco.conversas.find((c) => c.id === id) : undefined;
  if (achada) return r.flush(achada);
  r.flush({ detail: 'Conversa não encontrado' }, { status: 404, statusText: 'x' });
}

function servirGets(): void {
  for (const r of http.match((x) => x.method === 'GET' && !banco.segurar.has(x.url))) {
    if (r.cancelled) continue;
    servir(r);
  }
}

async function bombear(h?: RouterTestingHarness, voltas = 8): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    h?.detectChanges();
    app.tick();
    servirGets();
    await new Promise((r) => setTimeout(r, 0));
  }
  h?.detectChanges();
  app.tick();
}

let harness: RouterTestingHarness | undefined;

async function abrir(u: string): Promise<RouterTestingHarness> {
  const h = await RouterTestingHarness.create();
  harness = h;
  document.body.appendChild(h.fixture.nativeElement as HTMLElement);
  void TestBed.inject(Router).navigateByUrl(u);
  await bombear(h);
  return h;
}

async function ir(h: RouterTestingHarness, u: string): Promise<void> {
  void TestBed.inject(Router).navigateByUrl(u);
  await bombear(h);
}

const raiz = (h: RouterTestingHarness): HTMLElement => h.fixture.nativeElement as HTMLElement;
const url = (): string => TestBed.inject(Router).url;
const texto = (el: Element | null | undefined): string =>
  (el?.textContent ?? '').replace(/\s+/g, ' ').trim();
const q = <T extends HTMLElement>(h: RouterTestingHarness, sel: string): T | null =>
  raiz(h).querySelector<T>(sel);
const avisos = (): { tipo: string; mensagem: string }[] => TestBed.inject(Avisos).lista();

function botao(onde: ParentNode, rotulo: string): HTMLButtonElement | undefined {
  return Array.from(onde.querySelectorAll<HTMLButtonElement>('button')).find(
    (b) => texto(b) === rotulo,
  );
}

function dialogos(): HTMLDialogElement[] {
  return Array.from(document.querySelectorAll<HTMLDialogElement>('dialog[role="alertdialog"]'));
}

async function responder(h: RouterTestingHarness, rotulo: string): Promise<void> {
  const d = dialogos().at(-1);
  if (!d) throw new Error('diálogo não aberto');
  const b = botao(d, rotulo);
  if (!b) throw new Error(`botão ${rotulo} não está no diálogo`);
  b.click();
  await bombear(h);
}

const aba = (h: RouterTestingHarness, nome: string): HTMLButtonElement =>
  q<HTMLButtonElement>(h, `#memoria-aba-${nome}`)!;

async function tecla(h: RouterTestingHarness, key: string): Promise<void> {
  const ativa = document.activeElement as HTMLElement;
  ativa.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));
  await bombear(h);
}

async function editar(h: RouterTestingHarness, botaoSel: string, campoSel: string, valor: string) {
  q<HTMLButtonElement>(h, botaoSel)!.click();
  await bombear(h, 2);
  const el = q<HTMLTextAreaElement>(h, campoSel)!;
  el.value = valor;
  el.dispatchEvent(new Event('input'));
  await bombear(h, 2);
}

const semNg0911 = (erros: { mock: { calls: unknown[][] } }) =>
  expect(erros.mock.calls.map((c) => String(c[0])).join('\n')).not.toMatch(/NG0911/);

let showModalOriginal: PropertyDescriptor | undefined;
let closeOriginal: PropertyDescriptor | undefined;

beforeEach(() => {
  showModalOriginal = Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'showModal');
  closeOriginal = Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'close');
  Object.defineProperty(HTMLDialogElement.prototype, 'showModal', {
    configurable: true,
    writable: true,
    value(this: HTMLDialogElement) {
      this.setAttribute('open', '');
    },
  });
  Object.defineProperty(HTMLDialogElement.prototype, 'close', {
    configurable: true,
    writable: true,
    value(this: HTMLDialogElement) {
      this.removeAttribute('open');
    },
  });
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  banco = {
    conversas: [conversa(), conversa({ id: 3, jid: 'jid-sintetico-3', apelido: 'Bia Teste' })],
    paginas: {},
    fatos: {},
    perfil: {},
    resumo: {},
    segurar: new Set(),
  };
  TestBed.configureTestingModule({
    providers: [
      provideMarkdown(),
      provideRouter(
        [{ path: 'login', component: Fora }, { path: 'fora', component: Fora }, rotaConversas],
        withComponentInputBinding(),
        withRouterConfig({ paramsInheritanceStrategy: 'always' }),
      ),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  (harness?.fixture.nativeElement as HTMLElement | undefined)?.remove();
  harness = undefined;
  document.querySelectorAll('app-janela-modal, app-dialogo-confirmacao').forEach((d) => d.remove());
  const proto = HTMLDialogElement.prototype as unknown as Record<string, unknown>;
  if (showModalOriginal) Object.defineProperty(HTMLDialogElement.prototype, 'showModal', showModalOriginal);
  else delete proto['showModal'];
  if (closeOriginal) Object.defineProperty(HTMLDialogElement.prototype, 'close', closeOriginal);
  else delete proto['close'];
  localStorage.clear();
  vi.restoreAllMocks();
});

// ---------------------------------------------------------------------------------------------
describe('CA24b.8 abas da Memória', () => {
  it('test_ca24b_8_tablist_com_tabs_aria_selected_tabindex_e_tabpanel', async () => {
    const h = await abrir('/conversas/1/memoria');
    expect(url()).toBe('/conversas/1/memoria/mensagens');
    const lista = q(h, '[role="tablist"]')!;
    expect(lista.getAttribute('aria-label')).toBe('Abas da memória');
    const tabs = Array.from(lista.querySelectorAll<HTMLButtonElement>('[role="tab"]'));
    expect(tabs.map((t) => texto(t))).toEqual(['Mensagens', 'Fatos', 'Sobre a pessoa', 'Resumo']);
    expect(tabs.map((t) => t.getAttribute('aria-selected'))).toEqual(['true', 'false', 'false', 'false']);
    expect(tabs.map((t) => t.getAttribute('tabindex'))).toEqual(['0', '-1', '-1', '-1']);
    expect(tabs[0].getAttribute('aria-controls')).toBe('memoria-painel');
    const painel = q(h, '#memoria-painel')!;
    expect(painel.getAttribute('role')).toBe('tabpanel');
    expect(painel.getAttribute('aria-labelledby')).toBe('memoria-aba-mensagens');
    tabs[2].click();
    await bombear(h);
    expect(url()).toBe('/conversas/1/memoria/perfil');
    expect(aba(h, 'perfil').getAttribute('aria-selected')).toBe('true');
    expect(aba(h, 'mensagens').getAttribute('aria-selected')).toBe('false');
    expect(q(h, '#memoria-painel')!.getAttribute('aria-labelledby')).toBe('memoria-aba-perfil');
  });

  it('test_ca24b_8_setas_home_e_end_trocam_de_aba_e_levam_o_foco', async () => {
    const h = await abrir('/conversas/1/memoria/mensagens');
    aba(h, 'mensagens').focus();
    await tecla(h, 'ArrowRight');
    expect(url()).toBe('/conversas/1/memoria/fatos');
    expect(document.activeElement).toBe(aba(h, 'fatos'));
    await tecla(h, 'End');
    expect(url()).toBe('/conversas/1/memoria/resumo');
    expect(document.activeElement).toBe(aba(h, 'resumo'));
    await tecla(h, 'ArrowRight');
    expect(url()).toBe('/conversas/1/memoria/mensagens');
    await tecla(h, 'ArrowLeft');
    expect(url()).toBe('/conversas/1/memoria/resumo');
    await tecla(h, 'Home');
    expect(url()).toBe('/conversas/1/memoria/mensagens');
    expect(document.activeElement).toBe(aba(h, 'mensagens'));
    expect(aba(h, 'mensagens').getAttribute('tabindex')).toBe('0');
  });
});

describe('CA24b.8 conteúdo das abas', () => {
  it('test_ca24b_8_mensagens_com_bolha_rotulos_do_pessoal_dia_hora_e_carregar_mais', async () => {
    banco.paginas['1:'] = {
      mensagens: [
        msg(12, 'atendente', '2026-10-02T11:00:00', 'Resposta da pessoa'),
        msg(11, 'assistant', '2026-10-02T10:05:00', 'Resposta do assistente'),
        msg(10, 'user', '2026-10-02T10:00:00', 'Olá, tudo bem? 😀'),
      ],
      proximo: 10,
    };
    banco.paginas['1:10'] = {
      mensagens: [msg(5, 'user', '2026-10-01T09:00:00', 'Mensagem antiga')],
      proximo: null,
    };
    const h = await abrir('/conversas/1/memoria/mensagens');
    const bolhas = Array.from(raiz(h).querySelectorAll('app-bolha-mensagem'));
    expect(bolhas.length).toBe(3);
    const autores = bolhas.map((b) => texto(b.querySelector('[data-autor]')));
    expect(autores).toEqual(['Usuário', 'Assistente', 'Atendente']);
    expect(texto(bolhas[0].querySelector('.bolha-mensagem__conteudo'))).toBe('Olá, tudo bem? 😀');
    expect(bolhas[0].querySelector('time')?.textContent?.trim()).toBe('10:00');
    expect(raiz(h).querySelectorAll('.mensagens__dia').length).toBe(1);
    expect(texto(q(h, '.mensagens__dia'))).toBe('02/10/2026');

    const mais = q<HTMLButtonElement>(h, '#mensagens-carregar-mais')!;
    expect(texto(mais)).toBe('Carregar mais');
    mais.focus();
    mais.click();
    await bombear(h);
    const pedidos = http.match(() => true);
    expect(pedidos.length).toBe(0);
    expect(raiz(h).querySelectorAll('app-bolha-mensagem').length).toBe(4);
    expect(raiz(h).querySelectorAll('.mensagens__dia').length).toBe(2);
    expect(q(h, '#mensagens-carregar-mais')).toBeNull();
    expect(texto(q(h, '.mensagens__topo'))).toContain('Início da conversa.');
    expect(document.activeElement).not.toBe(document.body);
  });

  it('test_ca24b_8_fatos_em_tabela_com_apagar_visivel_e_rotulado', async () => {
    banco.fatos[1] = [
      { id: 4, jid: 'jid-sintetico-1', texto: 'Prefere respostas curtas', origem: 'manual', criado_em: '2026-10-01T08:00:00' },
      { id: 5, jid: 'jid-sintetico-1', texto: 'Mora em Cidade Exemplo', origem: 'auto', criado_em: '2026-10-02T08:00:00' },
    ];
    const h = await abrir('/conversas/1/memoria/fatos');
    const tabela = q(h, '.otz-tabela-rolagem table.otz-tabela')!;
    expect(Array.from(tabela.querySelectorAll('thead th')).map((t) => texto(t))).toEqual([
      'Fato',
      'Origem',
      'Criado em',
      'Ações',
    ]);
    const linhas = Array.from(tabela.querySelectorAll('tbody tr'));
    expect(linhas.length).toBe(2);
    expect(texto(linhas[1])).toContain('Automático');
    expect(texto(linhas[0])).toContain('Manual');
    const apagar = linhas[0].querySelector<HTMLButtonElement>('button')!;
    expect(apagar.getAttribute('aria-label')).toBe('Apagar fato: Prefere respostas curtas');
    expect(apagar.closest('[hidden], .otz-sr-only')).toBeNull();
  });

  it('test_ca24b_8_perfil_em_markdown_sanitizado_e_edicao_com_contador', async () => {
    banco.perfil[1] = {
      conteudo_md: '# Perfil\n\n**Importante** aqui\n\n<script>window.__pwn24b = 1</script>\n<img src="x" onerror="window.__pwn24b = 2">',
      atualizado_em: '2026-10-02T08:00:00',
    };
    const h = await abrir('/conversas/1/memoria/perfil');
    await bombear(h);
    const md = q(h, 'app-docs-markdown')!;
    expect(md.querySelector('strong')?.textContent).toBe('Importante');
    expect(md.querySelector('script')).toBeNull();
    expect(md.querySelector('[onerror]')).toBeNull();
    expect((window as unknown as { __pwn24b?: number }).__pwn24b).toBeUndefined();

    await editar(h, '#perfil-editar', '#perfil-md', 'Olá 😀');
    const campo = q<HTMLTextAreaElement>(h, '#perfil-md')!;
    expect(campo.getAttribute('aria-describedby')).toBe('perfil-contador');
    expect(texto(q(h, '#perfil-contador'))).toMatch(/^\d+ caracteres$/);
    await editar(h, '#perfil-md', '#perfil-md', 'x');
    expect(texto(q(h, '#perfil-contador'))).toBe('1 caractere');
  });

  it('test_ca24b_8_resumo_em_texto_puro_com_contador_n_de_8000', async () => {
    banco.resumo[1] = { resumo: '**não é negrito** <b>nem isto</b>', atualizado_em: '2026-10-02T08:00:00' };
    const h = await abrir('/conversas/1/memoria/resumo');
    const art = q(h, 'article.resumo__texto')!;
    expect(art.textContent).toBe('**não é negrito** <b>nem isto</b>');
    expect(art.querySelector('strong, b')).toBeNull();

    await editar(h, '#resumo-editar', '#resumo-texto', '  Resumo 😀  ');
    expect(texto(q(h, '#resumo-contador'))).toBe('8 de 8.000 caracteres');
    expect(q(h, '#resumo-texto')!.getAttribute('aria-describedby')).toBe('resumo-contador');
  });
});

describe('CA24b.6 guard em Perfil e Resumo', () => {
  it('test_ca24b_6_perfil_trocar_de_aba_pergunta_e_continuar_devolve_o_foco_a_aba', async () => {
    banco.perfil[1] = { conteudo_md: 'Texto antigo', atualizado_em: null };
    const h = await abrir('/conversas/1/memoria/perfil');
    await editar(h, '#perfil-editar', '#perfil-md', 'Texto novo');
    aba(h, 'perfil').focus();
    await tecla(h, 'ArrowRight');
    const d = dialogos();
    expect(d.length).toBe(1);
    expect(texto(d[0].querySelector('h2'))).toBe('Descartar alterações?');
    await responder(h, 'Continuar editando');
    expect(url()).toBe('/conversas/1/memoria/perfil');
    expect(q<HTMLTextAreaElement>(h, '#perfil-md')!.value).toBe('Texto novo');
    expect(aba(h, 'perfil').getAttribute('aria-selected')).toBe('true');
    expect(document.activeElement).toBe(aba(h, 'perfil'));
    aba(h, 'fatos').click();
    await bombear(h);
    await responder(h, 'Descartar e sair');
    expect(url()).toBe('/conversas/1/memoria/fatos');
  });

  it('test_ca24b_6_resumo_trocar_de_conversa_pergunta_com_o_dialogo_da_tela', async () => {
    banco.resumo[3] = { resumo: 'Resumo da Bia', atualizado_em: null };
    const h = await abrir('/conversas/1/memoria/resumo');
    await editar(h, '#resumo-editar', '#resumo-texto', 'Rascunho do resumo');
    await ir(h, '/conversas/3/memoria/resumo');
    expect(dialogos().length).toBe(1);
    expect(botao(dialogos()[0], 'Descartar e sair')!.classList).not.toContain('otz-botao--perigo');
    await responder(h, 'Continuar editando');
    expect(url()).toBe('/conversas/1/memoria/resumo');
    expect(q<HTMLTextAreaElement>(h, '#resumo-texto')!.value).toBe('Rascunho do resumo');
    await ir(h, '/conversas/3/memoria/resumo');
    await responder(h, 'Descartar e sair');
    expect(url()).toBe('/conversas/3/memoria/resumo');
    expect(texto(q(h, 'article.resumo__texto'))).toBe('Resumo da Bia');
  });
});

describe('CA24b.7 respostas atrasadas na Memória', () => {
  it('test_ca24b_7_leituras_da_1_canceladas_ao_ir_para_a_3', async () => {
    banco.segurar.add('/api/conversas/1/perfil');
    banco.segurar.add('/api/conversas/1');
    const h = await abrir('/conversas/1/memoria/perfil');
    const perfil1 = http.expectOne('/api/conversas/1/perfil');
    const titulo1 = http.match('/api/conversas/1');
    banco.perfil[3] = { conteudo_md: 'Perfil da Bia', atualizado_em: null };
    await ir(h, '/conversas/3/memoria/perfil');
    expect(perfil1.cancelled).toBe(true);
    expect(titulo1.every((r) => r.cancelled)).toBe(true);
    expect(texto(q(h, '#titulo-memoria'))).toContain('Bia Teste');
    expect(texto(q(h, 'app-docs-markdown'))).toContain('Perfil da Bia');
  });

  it('test_ca24b_7_put_do_perfil_da_1_chega_na_3_sem_mexer_e_sem_ng0911', async () => {
    const erros = vi.spyOn(console, 'error');
    banco.perfil[3] = { conteudo_md: 'Perfil da Bia', atualizado_em: null };
    const h = await abrir('/conversas/1/memoria/perfil');
    await editar(h, '#perfil-editar', '#perfil-md', 'Novo perfil da Ana');
    q<HTMLButtonElement>(h, '#perfil-salvar')!.click();
    await bombear(h, 2);
    const put = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/conversas/1/perfil');
    expect(put.request.body).toEqual({ conteudo_md: 'Novo perfil da Ana' });
    await ir(h, '/conversas/3/memoria/perfil');
    if (dialogos().length) await responder(h, 'Descartar e sair');
    expect(url()).toBe('/conversas/3/memoria/perfil');
    expect(put.cancelled).toBe(false);
    put.flush({ conteudo_md: 'Novo perfil da Ana', atualizado_em: '2026-10-02T09:00:00' });
    await bombear(h);
    expect(texto(q(h, 'app-docs-markdown'))).toContain('Perfil da Bia');
    expect(q(h, '#perfil-md')).toBeNull();
    expect(avisos().at(-1)?.mensagem).toBe('Ana Exemplo: Perfil salvo.');
    semNg0911(erros);
  });

  it('test_ca24b_7_sair_com_resumo_em_voo_mantem_a_escrita_e_nao_lanca', async () => {
    const erros = vi.spyOn(console, 'error');
    const h = await abrir('/conversas/1/memoria/resumo');
    await editar(h, '#resumo-editar', '#resumo-texto', 'Resumo novo');
    q<HTMLButtonElement>(h, '#resumo-salvar')!.click();
    await bombear(h, 2);
    const put = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/conversas/1/resumo');
    banco.segurar.add('/api/conversas/1/mensagens');
    await ir(h, '/fora');
    if (dialogos().length) await responder(h, 'Descartar e sair');
    expect(url()).toBe('/fora');
    expect(put.cancelled).toBe(false);
    put.flush({ resumo: 'Resumo novo', atualizado_em: null });
    await bombear(h);
    expect(avisos().at(-1)?.mensagem).toBe('Ana Exemplo: Resumo salvo.');
    semNg0911(erros);
  });
});
