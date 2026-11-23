// QA da spec 24a (painel), editor de Serviço, só o que mudou: Apagar com perigo e foco (CA24a.15),
// duplo envio (CA24a.16), ocupado (CA24a.17), guard com a Confirmacao (CA24a.19), troca de
// item e saída com respostas atrasadas (CA24a.20/25), headers mascarados e segredo fora do DOM e do
// storage, __proto__/constructor como chave própria (CA24a.22/23) e Testar (CA24a.24).
// Só dados sintéticos; HttpTestingController; nenhuma rede.
import { ApplicationRef, Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { Route, Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { ResultadoTeste, Servico } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { routes } from '../app.routes';
import { Avisos } from '../shared/avisos';
import { tempoDoTeste } from './servico-editor.page';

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

const SEGREDO = 'valor-header-exemplo';
const SEGREDO2 = 'valor-header-exemplo-dois';

function servico(extra: Partial<Servico> = {}): Servico {
  return {
    id: 1,
    nome: 'Pedidos Loja Modelo',
    webhook_url: 'https://pedidos.exemplo.invalid/webhook',
    headers: { 'X-Chave-Exemplo': SEGREDO, 'X-Outra-Exemplo': SEGREDO2 },
    ativo: true,
    criado_em: '2026-09-01T10:00:00',
    ...extra,
  };
}

let http: HttpTestingController;
let rotaServicos: Route;
let banco: { servicos: Servico[]; segurar: Set<string> };

beforeAll(async () => {
  const pai = routes.find((r) => r.path === '' && r.children)!;
  rotaServicos = await semLazy(pai.children!.find((r) => r.path === 'servicos')!);
});

function servir(r: TestRequest): void {
  const u = r.request.url;
  if (u === '/api/servicos') return r.flush(banco.servicos);
  const m = /^\/api\/servicos\/(\d+)$/.exec(u);
  const achado = m ? banco.servicos.find((s) => s.id === Number(m[1])) : undefined;
  if (achado) return r.flush(achado);
  r.flush({ detail: 'Não encontrado' }, { status: 404, statusText: 'x' });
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
  // Anexado ao body: os CAs de foco conferem document.activeElement.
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

function botao(onde: ParentNode, rotulo: string): HTMLButtonElement | undefined {
  return Array.from(onde.querySelectorAll<HTMLButtonElement>('button')).find(
    (b) => texto(b) === rotulo,
  );
}

async function digitar(h: RouterTestingHarness, el: HTMLInputElement, valor: string): Promise<void> {
  el.value = valor;
  el.dispatchEvent(new Event('input'));
  el.dispatchEvent(new Event('blur'));
  await bombear(h, 2);
}

async function sujar(h: RouterTestingHarness): Promise<void> {
  await digitar(h, q<HTMLInputElement>(h, '#servico-nome')!, 'Pedidos Loja Modelo 2');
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

const avisos = (): { tipo: string; mensagem: string }[] => TestBed.inject(Avisos).lista();

function escritas(): TestRequest[] {
  return http.match((r) => r.method !== 'GET');
}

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
  sessionStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  banco = {
    servicos: [
      servico(),
      servico({
        id: 2,
        nome: 'Agenda Externa',
        webhook_url: 'http://agenda.exemplo.invalid/mensagens',
        headers: {},
        ativo: false,
      }),
    ],
    segurar: new Set(),
  };
  TestBed.configureTestingModule({
    providers: [
      provideRouter(
        [
          { path: 'login', component: Fora },
          { path: 'agentes', component: Fora },
          rotaServicos,
        ],
        withComponentInputBinding(),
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
  document.querySelectorAll('app-dialogo-confirmacao').forEach((d) => d.remove());
  const proto = HTMLDialogElement.prototype as unknown as Record<string, unknown>;
  if (showModalOriginal) Object.defineProperty(HTMLDialogElement.prototype, 'showModal', showModalOriginal);
  else delete proto['showModal'];
  if (closeOriginal) Object.defineProperty(HTMLDialogElement.prototype, 'close', closeOriginal);
  else delete proto['close'];
  localStorage.clear();
  sessionStorage.clear();
  vi.restoreAllMocks();
});

// ---------------------------------------------------------------------------------------------
describe('CA24a.15 Apagar serviço', () => {
  it('test_ca24a_15_dialogo_com_perigo_nome_como_texto_e_esc_devolve_o_foco', async () => {
    banco.servicos[0].nome = '<b>x</b> Pedidos';
    const h = await abrir('/servicos/1');
    const apagar = q<HTMLButtonElement>(h, '#servico-apagar')!;
    apagar.focus();
    apagar.click();
    await bombear(h);
    const d = dialogos();
    expect(d.length).toBe(1);
    expect(texto(d[0].querySelector('h2'))).toBe('Apagar serviço');
    expect(texto(d[0])).toContain('Apagar o serviço "<b>x</b> Pedidos"? Esta ação não pode ser desfeita.');
    expect(d[0].querySelector('b')).toBeNull();
    expect(botao(d[0], 'Apagar')!.classList).toContain('otz-botao--perigo');
    // Esc
    d[0].dispatchEvent(new Event('cancel', { cancelable: true }));
    await bombear(h);
    expect(dialogos().length).toBe(0);
    expect(escritas().length).toBe(0);
    expect(document.activeElement).toBe(q(h, '#servico-apagar'));
  });

  it('test_ca24a_15_apagar_faz_delete_volta_sem_guard_e_foca_novo_servico', async () => {
    const h = await abrir('/servicos/1');
    await sujar(h);
    q<HTMLButtonElement>(h, '#servico-apagar')!.click();
    await bombear(h);
    await responder(h, 'Apagar');
    const del = http.expectOne((r) => r.method === 'DELETE' && r.url === '/api/servicos/1');
    del.flush(null);
    await bombear(h);
    expect(url()).toBe('/servicos');
    // O guard não perguntou (o form sujo foi esquecido)
    expect(dialogos().length).toBe(0);
    expect(avisos().at(-1)?.mensagem).toBe('Serviço apagado.');
    expect(document.activeElement?.id).toBe('servicos-novo');
  });

  it('test_ca24a_15_409_vira_aviso_e_o_editor_continua', async () => {
    const h = await abrir('/servicos/1');
    q<HTMLButtonElement>(h, '#servico-apagar')!.click();
    await bombear(h);
    await responder(h, 'Apagar');
    http
      .expectOne((r) => r.method === 'DELETE')
      .flush({ detail: 'Serviço em uso por 1 conversa.' }, { status: 409, statusText: 'x' });
    await bombear(h);
    expect(url()).toBe('/servicos/1');
    expect(avisos().at(-1)?.mensagem).toBe('Serviço em uso por 1 conversa.');
    const apagar = q<HTMLButtonElement>(h, '#servico-apagar')!;
    expect(apagar.disabled).toBe(false);
    expect(texto(apagar)).toBe('Apagar');
  });
});

describe('CA24a.16/17 Salvar: um pedido só e ocupado', () => {
  it('test_ca24a_16_duplo_clique_no_salvar_faz_um_put_so', async () => {
    const h = await abrir('/servicos/1');
    await sujar(h);
    const salvar = q<HTMLButtonElement>(h, '#servico-salvar')!;
    salvar.click();
    salvar.click();
    q<HTMLFormElement>(h, 'form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    await bombear(h);
    const puts = http.match((r) => r.method === 'PUT');
    expect(puts.length).toBe(1);
    expect(puts[0].request.body).toEqual({
      nome: 'Pedidos Loja Modelo 2',
      webhook_url: 'https://pedidos.exemplo.invalid/webhook',
      headers: { 'X-Chave-Exemplo': SEGREDO, 'X-Outra-Exemplo': SEGREDO2 },
      ativo: true,
    });
  });

  it('test_ca24a_16_duplo_envio_no_novo_faz_um_post_so', async () => {
    const h = await abrir('/servicos/novo');
    await digitar(h, q<HTMLInputElement>(h, '#servico-nome')!, 'Agenda Externa');
    await digitar(h, q<HTMLInputElement>(h, '#servico-url')!, 'http://agenda.exemplo.invalid/mensagens');
    const form = q<HTMLFormElement>(h, 'form')!;
    form.dispatchEvent(new Event('submit', { cancelable: true }));
    form.dispatchEvent(new Event('submit', { cancelable: true }));
    await bombear(h);
    expect(http.match((r) => r.method === 'POST').length).toBe(1);
  });

  it('test_ca24a_17_put_em_voo_deixa_tudo_ocupado_e_volta_no_erro', async () => {
    const h = await abrir('/servicos/1');
    await sujar(h);
    q<HTMLButtonElement>(h, '#servico-salvar')!.click();
    await bombear(h);
    const form = q<HTMLFormElement>(h, 'form')!;
    expect(form.getAttribute('aria-busy')).toBe('true');
    const salvar = q<HTMLButtonElement>(h, '#servico-salvar')!;
    expect(salvar.disabled).toBe(true);
    expect(texto(salvar)).toBe('Salvando…');
    expect(salvar.querySelector('i.pi-spinner')?.getAttribute('aria-hidden')).toBe('true');
    expect(q<HTMLButtonElement>(h, '#servico-descartar')!.disabled).toBe(true);
    expect(q<HTMLButtonElement>(h, '#servico-apagar')!.disabled).toBe(true);
    expect(q<HTMLButtonElement>(h, '#servico-testar')!.disabled).toBe(true);
    http
      .expectOne((r) => r.method === 'PUT')
      .flush({ detail: 'Já existe um serviço com esse nome.' }, { status: 409, statusText: 'x' });
    await bombear(h);
    expect(q(h, 'form')!.hasAttribute('aria-busy')).toBe(false);
    expect(texto(q(h, '#servico-salvar'))).toBe('Salvar');
    expect(q<HTMLButtonElement>(h, '#servico-salvar')!.disabled).toBe(false);
    expect(q<HTMLButtonElement>(h, '#servico-apagar')!.disabled).toBe(false);
    expect(avisos().at(-1)?.mensagem).toBe('Já existe um serviço com esse nome.');
  });

  it('test_ca24a_17_delete_em_voo_mostra_apagando_e_bloqueia_salvar', async () => {
    const h = await abrir('/servicos/1');
    q<HTMLButtonElement>(h, '#servico-apagar')!.click();
    await bombear(h);
    await responder(h, 'Apagar');
    const apagar = q<HTMLButtonElement>(h, '#servico-apagar')!;
    expect(texto(apagar)).toBe('Apagando…');
    expect(apagar.disabled).toBe(true);
    expect(q<HTMLButtonElement>(h, '#servico-salvar')!.disabled).toBe(true);
    expect(q<HTMLButtonElement>(h, '#servico-testar')!.disabled).toBe(true);
    expect(q(h, 'form')!.getAttribute('aria-busy')).toBe('true');
    http.expectOne((r) => r.method === 'DELETE').flush(null, { status: 500, statusText: 'x' });
    await bombear(h);
    expect(texto(q(h, '#servico-apagar'))).toBe('Apagar');
  });
});

describe('CA24a.19 guard de saída com a Confirmacao', () => {
  it('test_ca24a_19_continuar_mantem_dados_e_foco_no_link_descartar_navega', async () => {
    const h = await abrir('/servicos/1');
    await sujar(h);
    const voltar = Array.from(raiz(h).querySelectorAll<HTMLAnchorElement>('a')).find(
      (a) => texto(a) === 'Voltar para Serviços',
    )!;
    voltar.focus();
    voltar.click();
    await bombear(h);
    const d = dialogos();
    expect(d.length).toBe(1);
    expect(d[0].hasAttribute('open')).toBe(true);
    expect(texto(d[0].querySelector('h2'))).toBe('Descartar alterações?');
    expect(texto(d[0])).toContain('Há alterações que ainda não foram salvas.');
    const descartar = botao(d[0], 'Descartar e sair')!;
    expect(descartar.classList).not.toContain('otz-botao--perigo');
    expect(botao(d[0], 'Continuar editando')).toBeDefined();
    await responder(h, 'Continuar editando');
    expect(url()).toBe('/servicos/1');
    expect(q<HTMLInputElement>(h, '#servico-nome')!.value).toBe('Pedidos Loja Modelo 2');
    expect(document.activeElement).toBe(voltar);
    expect(dialogos().length).toBe(0);
    voltar.click();
    await bombear(h);
    await responder(h, 'Descartar e sair');
    expect(url()).toBe('/servicos');
  });

  it('test_ca24a_19_trocar_de_item_pela_lista_pergunta', async () => {
    const h = await abrir('/servicos/1');
    await sujar(h);
    q<HTMLAnchorElement>(h, 'tbody tr[data-servico="2"] a')!.click();
    await bombear(h);
    expect(dialogos().length).toBe(1);
    await responder(h, 'Descartar e sair');
    expect(url()).toBe('/servicos/2');
    expect(texto(q(h, '#titulo-servico'))).toBe('Agenda Externa');
  });
});

describe('CA24a.20/25 respostas atrasadas, leituras canceladas e escritas não', () => {
  it('test_ca24a_20_put_do_1_que_chega_no_2_so_avisa_com_o_nome', async () => {
    const h = await abrir('/servicos/1');
    await sujar(h);
    q<HTMLButtonElement>(h, '#servico-salvar')!.click();
    await bombear(h);
    const put = http.expectOne((r) => r.method === 'PUT');
    void TestBed.inject(Router).navigateByUrl('/servicos/2');
    await bombear(h);
    await responder(h, 'Descartar e sair');
    expect(url()).toBe('/servicos/2');
    // O 2 não fica ocupado pelo PUT do 1
    expect(q(h, 'form')!.hasAttribute('aria-busy')).toBe(false);
    const nome = q<HTMLInputElement>(h, '#servico-nome')!;
    nome.focus();
    put.flush(servico({ nome: 'Pedidos Loja Modelo 2' }));
    await bombear(h);
    expect(url()).toBe('/servicos/2');
    expect(texto(q(h, '#titulo-servico'))).toBe('Agenda Externa');
    expect(q<HTMLInputElement>(h, '#servico-nome')!.value).toBe('Agenda Externa');
    expect(avisos().at(-1)?.mensagem).toBe('Pedidos Loja Modelo 2: Serviço salvo.');
    expect(document.activeElement).toBe(nome);
  });

  it('test_ca24a_20_teste_do_1_que_chega_no_2_nao_aparece', async () => {
    const h = await abrir('/servicos/1');
    q<HTMLButtonElement>(h, '#servico-testar')!.click();
    await bombear(h);
    const teste = http.expectOne('/api/servicos/testar');
    await ir(h, '/servicos/2');
    // O 2 não começa "Testando…"
    expect(texto(q(h, '#servico-testar'))).toBe('Testar');
    teste.flush({ ok: true, status: 200, tempo_ms: 5, corpo: 'x', erro: null } satisfies ResultadoTeste);
    await bombear(h);
    expect(q(h, '#servico-resultado')).toBeNull();
  });

  it('test_ca24a_25_sair_com_o_get_em_voo_cancela_o_pedido', async () => {
    banco.segurar.add('/api/servicos/1');
    const h = await abrir('/servicos/1');
    const get = http.expectOne('/api/servicos/1');
    await ir(h, '/agentes');
    expect(get.cancelled).toBe(true);
  });

  it('test_ca24a_25_sair_com_put_e_teste_em_voo_nao_cancela_e_resposta_nao_lanca', async () => {
    const erros = vi.spyOn(console, 'error');
    const h = await abrir('/servicos/1');
    q<HTMLButtonElement>(h, '#servico-testar')!.click();
    await bombear(h);
    const teste = http.expectOne('/api/servicos/testar');
    await ir(h, '/agentes');
    expect(teste.cancelled).toBe(false);
    teste.flush({ ok: false, status: 500, tempo_ms: 10, corpo: null, erro: 'x' } satisfies ResultadoTeste);
    await bombear(h);
    expect(url()).toBe('/agentes');

    await ir(h, '/servicos/1');
    await sujar(h);
    q<HTMLButtonElement>(h, '#servico-salvar')!.click();
    await bombear(h);
    const put = http.expectOne((r) => r.method === 'PUT');
    void TestBed.inject(Router).navigateByUrl('/agentes');
    await bombear(h);
    await responder(h, 'Descartar e sair');
    expect(url()).toBe('/agentes');
    expect(put.cancelled).toBe(false);
    put.flush(null, { status: 500, statusText: 'x' });
    await bombear(h);
    expect(url()).toBe('/agentes');
    expect(avisos().at(-1)?.mensagem).toBe(
      'Pedidos Loja Modelo 2: Não foi possível salvar o serviço. (HTTP 500)',
    );
    expect(erros.mock.calls.map((c) => String(c[0])).join('\n')).not.toMatch(/NG0911/);
  });

  it('test_ca24a_25_sair_com_o_dialogo_aberto_tira_o_host_do_body_sem_pedido', async () => {
    const h = await abrir('/servicos/1');
    q<HTMLButtonElement>(h, '#servico-apagar')!.click();
    await bombear(h);
    expect(document.querySelectorAll('app-dialogo-confirmacao').length).toBe(1);
    await ir(h, '/agentes');
    expect(url()).toBe('/agentes');
    expect(document.querySelectorAll('app-dialogo-confirmacao').length).toBe(0);
    expect(escritas().length).toBe(0);
  });
});

describe('CA24a.22/23 headers mascarados e segredo', () => {
  it('test_ca24a_22_valor_mascarado_e_mostrar_alterna_so_a_linha', async () => {
    const h = await abrir('/servicos/1');
    const valores = Array.from(raiz(h).querySelectorAll<HTMLInputElement>('input.servico__valor'));
    expect(valores.length).toBe(2);
    for (const [i, v] of valores.entries()) {
      expect(v.type).toBe('text');
      expect(v.classList).toContain('servico__valor-oculto');
      expect(v.getAttribute('autocomplete')).toBe('off');
      expect(v.hasAttribute('data-1p-ignore')).toBe(true);
      expect(v.getAttribute('data-lpignore')).toBe('true');
      expect(v.getAttribute('aria-label')).toBe(`Valor do header ${i + 1} (oculto)`);
    }
    const mostrar = raiz(h).querySelectorAll<HTMLButtonElement>('button[aria-label="Mostrar valor"]');
    expect(mostrar.length).toBe(2);
    mostrar[0].click();
    await bombear(h, 2);
    const depois = Array.from(raiz(h).querySelectorAll<HTMLInputElement>('input.servico__valor'));
    expect(depois[0].classList).not.toContain('servico__valor-oculto');
    expect(depois[0].getAttribute('aria-label')).toBe('Valor do header 1');
    expect(depois[1].classList).toContain('servico__valor-oculto');
    expect(raiz(h).querySelectorAll('button[aria-label="Ocultar valor"]').length).toBe(1);
  });

  it('test_ca24a_23_valor_nunca_em_atributo_storage_aviso_nem_console', async () => {
    const espioes = (['log', 'info', 'warn', 'error', 'debug'] as const).map((m) =>
      vi.spyOn(console, m),
    );
    const h = await abrir('/servicos/1');
    const valores = Array.from(raiz(h).querySelectorAll<HTMLInputElement>('input.servico__valor'));
    expect(valores.map((v) => v.value)).toEqual([SEGREDO, SEGREDO2]);
    raiz(h).querySelector<HTMLButtonElement>('button[aria-label="Mostrar valor"]')!.click();
    await bombear(h, 2);
    await sujar(h);
    q<HTMLButtonElement>(h, '#servico-salvar')!.click();
    await bombear(h);
    http.expectOne((r) => r.method === 'PUT').flush(null, { status: 500, statusText: 'x' });
    await bombear(h);
    for (const el of Array.from(document.querySelectorAll('*'))) {
      for (const a of Array.from(el.attributes)) {
        expect(a.value, `${el.tagName} ${a.name}`).not.toContain(SEGREDO);
      }
    }
    expect(document.documentElement.outerHTML).not.toContain(SEGREDO);
    expect(texto(q(h, 'tbody tr[data-servico="1"]'))).not.toContain(SEGREDO);
    const storage = [localStorage, sessionStorage]
      .flatMap((s) => Object.keys(s).map((k) => `${k}=${s.getItem(k)}`))
      .join('\n');
    expect(storage).not.toContain(SEGREDO);
    expect(avisos().map((a) => a.mensagem).join('\n')).not.toContain(SEGREDO);
    for (const e of espioes) {
      expect(JSON.stringify(e.mock.calls.map((c) => c.map(String)))).not.toContain(SEGREDO);
    }
  });

  it('test_ca24a_23_proto_constructor_tostring_vao_como_chave_propria', async () => {
    banco.servicos[0].headers = JSON.parse(
      '{"__proto__":"valor-proto","constructor":"valor-construtor","toString":"valor-tostring"}',
    ) as Record<string, string>;
    const h = await abrir('/servicos/1');
    const chaves = Array.from(raiz(h).querySelectorAll<HTMLInputElement>('input.servico__chave')).map(
      (c) => c.value,
    );
    expect(chaves).toEqual(['__proto__', 'constructor', 'toString']);
    await sujar(h);
    q<HTMLButtonElement>(h, '#servico-salvar')!.click();
    await bombear(h);
    const put = http.expectOne((r) => r.method === 'PUT');
    const headers = (put.request.body as { headers: Record<string, string> }).headers;
    expect(Object.getPrototypeOf(headers)).toBe(Object.prototype);
    expect(Object.keys(headers)).toEqual(['__proto__', 'constructor', 'toString']);
    expect(Object.getOwnPropertyDescriptor(headers, '__proto__')?.value).toBe('valor-proto');
    expect(headers['constructor']).toBe('valor-construtor');
    expect(headers['toString']).toBe('valor-tostring');
    expect(JSON.stringify(put.request.body)).toContain('"__proto__":"valor-proto"');
    expect(({} as Record<string, unknown>)['valor-proto']).toBeUndefined();
    expect(typeof ({} as { toString: unknown }).toString).toBe('function');
  });

  it('test_ca24a_23_header_proto_digitado_no_novo_vai_no_post', async () => {
    banco.servicos[1].headers = {};
    const h = await abrir('/servicos/novo');
    await digitar(h, q<HTMLInputElement>(h, '#servico-nome')!, 'Agenda Externa');
    await digitar(h, q<HTMLInputElement>(h, '#servico-url')!, 'http://agenda.exemplo.invalid/mensagens');
    q<HTMLButtonElement>(h, '#servico-adicionar-header')!.click();
    await bombear(h, 2);
    await digitar(h, q<HTMLInputElement>(h, '#servico-header-nome-1')!, '  __proto__  ');
    await digitar(h, q<HTMLInputElement>(h, 'input.servico__valor')!, '  valor-header-exemplo  ');
    q<HTMLFormElement>(h, 'form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    await bombear(h);
    const post = http.expectOne((r) => r.method === 'POST');
    const headers = (post.request.body as { headers: Record<string, string> }).headers;
    expect(Object.hasOwn(headers, '__proto__')).toBe(true);
    expect(Object.getOwnPropertyDescriptor(headers, '__proto__')?.value).toBe(SEGREDO);
    expect(Object.getPrototypeOf(headers)).toBe(Object.prototype);
  });
});

describe('CA24a.24 Testar envio', () => {
  it('test_ca24a_24_em_voo_um_post_so_e_sucesso_com_milhar_e_foco', async () => {
    const h = await abrir('/servicos/1');
    const testar = q<HTMLButtonElement>(h, '#servico-testar')!;
    testar.focus();
    testar.click();
    testar.click();
    await bombear(h);
    const pedidos = http.match((r) => r.method === 'POST' && r.url === '/api/servicos/testar');
    expect(pedidos.length).toBe(1);
    const emVoo = q<HTMLButtonElement>(h, '#servico-testar')!;
    expect(emVoo.disabled).toBe(true);
    expect(emVoo.getAttribute('aria-busy')).toBe('true');
    expect(texto(emVoo)).toBe('Testando…');
    const status = Array.from(raiz(h).querySelectorAll('[role="status"]')).map((s) => texto(s));
    expect(status).toContain('Testando envio…');
    pedidos[0].flush({
      ok: true,
      status: 200,
      tempo_ms: 5000,
      corpo: '{"reply": "Pedido 1042 recebido."}',
      erro: null,
    } satisfies ResultadoTeste);
    await bombear(h);
    const msg = q(h, '#servico-resultado .otz-mensagem--sucesso')!;
    expect(msg.getAttribute('role')).toBe('status');
    expect(texto(msg)).toBe('Respondeu 200 (OK) em 5.000 ms');
    expect(texto(q(h, 'pre.servico__corpo'))).toBe('{"reply": "Pedido 1042 recebido."}');
    expect(document.activeElement?.id).toBe('servico-resultado');
    expect(texto(q(h, '#servico-testar'))).toBe('Testar');
    botao(raiz(h), 'Fechar resultado')!.click();
    await bombear(h);
    expect(q(h, '#servico-resultado')).toBeNull();
    expect(document.activeElement?.id).toBe('servico-testar');
  });

  it('test_ca24a_24_ok_falso_status_nulo_e_falha_da_chamada', async () => {
    const h = await abrir('/servicos/1');
    q<HTMLButtonElement>(h, '#servico-testar')!.click();
    await bombear(h);
    http.expectOne('/api/servicos/testar').flush({
      ok: false,
      status: null,
      tempo_ms: 10002,
      corpo: null,
      erro: 'Tempo esgotado',
    } satisfies ResultadoTeste);
    await bombear(h);
    const msg = q(h, '#servico-resultado .otz-mensagem--erro')!;
    expect(msg.getAttribute('role')).toBe('status');
    expect(texto(msg)).toBe('Não houve resposta em 10.002 ms');
    expect(texto(q(h, '.servico__erro-teste'))).toBe('Tempo esgotado');

    q<HTMLButtonElement>(h, '#servico-testar')!.click();
    await bombear(h);
    http.expectOne('/api/servicos/testar').flush(null, { status: 500, statusText: 'x' });
    await bombear(h);
    expect(q(h, '#servico-resultado')).toBeNull();
    expect(avisos().at(-1)?.mensagem).toBe('Não foi possível executar o teste. (HTTP 500)');
    expect(q<HTMLButtonElement>(h, '#servico-testar')!.disabled).toBe(false);
  });

  it('test_ca24a_24_sujo_testa_o_formulario_sem_salvar_e_sem_dica', async () => {
    // Spec 40, D7: o teste vai com o que está no formulário; sujo não bloqueia mais
    const h = await abrir('/servicos/1');
    await sujar(h);
    const testar = q<HTMLButtonElement>(h, '#servico-testar')!;
    expect(testar.disabled).toBe(false);
    expect(testar.getAttribute('aria-describedby')).toBeNull();
    expect(q(h, '#servico-teste-apoio')).toBeNull();
    testar.click();
    await bombear(h);
    const pedidos = http.match((r) => r.url.endsWith('/testar'));
    expect(pedidos.length).toBe(1);
    expect(pedidos[0].request.body.nome).toBe('Pedidos Loja Modelo 2');
    expect(http.match((r) => r.method === 'PUT').length).toBe(0);
  });

  it('test_ca24a_24_tempo_do_teste_com_milhar_pt_br', () => {
    expect(tempoDoTeste(5000)).toBe('5.000');
    expect(tempoDoTeste(10002)).toBe('10.002');
    expect(tempoDoTeste(0)).toBe('0');
  });
});
