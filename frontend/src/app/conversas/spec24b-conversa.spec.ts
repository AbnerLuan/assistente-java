// QA da spec 24b (painel), detalhe da Conversa, só o que mudou: cartões, segmentados que revertem,
// Limpar e Apagar pela Confirmacao (CA24b.5), guard com perguntarDescarte (CA24b.6),
// troca de conversa e saída com respostas atrasadas (CA24b.7) e o 409 ao autorizar (CA24b.10).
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
import { Agente, Conversa, Opcoes, Servico } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { routes } from '../app.routes';
import { Avisos } from '../shared/avisos';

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

const OPCOES: Opcoes = {
  modelos: [{ id: 'modelo-exemplo-a', nome: 'Modelo Exemplo A' }],
  ferramentas: [],
  tipos_destino: ['AGENTE', 'SERVICO'],
};
const AGENTES: Agente[] = [
  {
    id: 1,
    nome: 'Secretária Exemplo',
    system_prompt: 'p',
    modelo: 'modelo-exemplo-a',
    ferramentas: [],
    ativo: true,
    criado_em: '',
    atualizado_em: '',
  },
];
const SERVICOS: Servico[] = [
  { id: 1, nome: 'CRM Exemplo', webhook_url: 'http://crm.example.com', headers: {}, ativo: true, criado_em: '' },
];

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
    limite_diario_usd: null,
    custo_hoje: 0.0123,
    custo_mes: 12.5,
    ...extra,
  };
}

let http: HttpTestingController;
let rotaConversas: Route;
let banco: { conversas: Conversa[]; segurar: Set<string> };

beforeAll(async () => {
  const pai = routes.find((r) => r.path === '' && r.children)!;
  rotaConversas = await semLazy(pai.children!.find((r) => r.path === 'conversas')!);
});

function servir(r: TestRequest): void {
  const u = r.request.url;
  if (u === '/api/status') return r.flush({ perfil: 'PESSOAL' });
  if (u === '/api/opcoes') return r.flush(OPCOES);
  if (u === '/api/agentes') return r.flush(AGENTES);
  if (u === '/api/servicos') return r.flush(SERVICOS);
  if (u === '/api/conversas') return r.flush(banco.conversas);
  const m = /^\/api\/conversas\/(\d+)$/.exec(u);
  const achada = m ? banco.conversas.find((c) => c.id === Number(m[1])) : undefined;
  if (achada) return r.flush(achada);
  r.flush({ detail: 'Conversa não encontrado' }, { status: 404, statusText: 'x' });
}

function servirGets(): void {
  for (const r of http.match((x) => x.method === 'GET' && !banco.segurar.has(x.urlWithParams))) {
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
const escritas = (): TestRequest[] => http.match((r) => r.method !== 'GET');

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

const pressionado = (h: RouterTestingHarness, id: string): string | null =>
  q(h, `#${id}`)?.getAttribute('aria-pressed') ?? null;

async function clicar(h: RouterTestingHarness, sel: string, voltas = 2): Promise<void> {
  const b = q<HTMLButtonElement>(h, sel)!;
  b.focus();
  b.click();
  await bombear(h, voltas);
}

async function sujarApelido(h: RouterTestingHarness, valor = 'Ana Editada'): Promise<void> {
  const el = q<HTMLInputElement>(h, '#conversa-apelido')!;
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
    conversas: [
      conversa(),
      conversa({
        id: 2,
        jid: 'jid-sintetico-2',
        apelido: null,
        autorizada: false,
        destino_tipo: null,
        destino_id: null,
        destino_nome: null,
      }),
      conversa({ id: 3, jid: 'grupo-sintetico-3', apelido: 'Grupo Teste', tipo_jid: 'grupo', responder_sempre: true }),
    ],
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
describe('CA24b.5 cartões e ações', () => {
  it('test_ca24b_5_cartoes_na_ordem_e_mais_acoes_com_botoes_visiveis', async () => {
    const h = await abrir('/conversas/1');
    const detalhe = q(h, 'app-conversa-page')!;
    const titulos = Array.from(detalhe.querySelectorAll('section.otz-card h3, section.otz-card summary')).map((t) => texto(t));
    expect(titulos).toEqual(['Apelido', 'Destino', 'Acesso', 'Uso e limite', 'Ações técnicas']);
    const limpar = q<HTMLButtonElement>(h, '#conversa-limpar')!;
    const apagar = q<HTMLButtonElement>(h, '#conversa-apagar')!;
    expect(texto(limpar)).toBe('Recomeçar conversa');
    expect(texto(apagar)).toBe('Apagar');
    // Perigo só no diálogo de exclusão, não no botão da tela
    expect(apagar.classList).not.toContain('otz-botao--perigo');
    // Uso: valores em US$ pt-BR
    expect(texto(detalhe)).toContain('US$ 0,0123');
    expect(texto(detalhe)).toContain('US$ 12,50');
  });

  it('test_ca24b_5_segmentado_recusado_volta_ao_estado_real', async () => {
    const h = await abrir('/conversas/1');
    expect(pressionado(h, 'conversa-autorizada-sim')).toBe('true');
    await clicar(h, '#conversa-autorizada-nao');
    await responder(h, 'Revogar'); // Spec 37 (D4): revogar pede confirmação
    const put = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/conversas/1');
    expect(put.request.body).toEqual({ autorizada: false });
    expect(pressionado(h, 'conversa-autorizada-nao')).toBe('true');
    expect(q<HTMLButtonElement>(h, '#conversa-autorizada-sim')!.disabled).toBe(true);
    put.flush({ detail: 'Falha sintética.' }, { status: 500, statusText: 'x' });
    await bombear(h);
    expect(pressionado(h, 'conversa-autorizada-sim')).toBe('true');
    expect(pressionado(h, 'conversa-autorizada-nao')).toBe('false');
    expect(avisos().at(-1)?.tipo).toBe('erro');
    expect(document.activeElement).not.toBe(document.body);

    // Com sucesso, fica e avisa como hoje
    await clicar(h, '#conversa-responder-sim');
    const pref = http.expectOne((r) => r.method === 'PUT');
    expect(pref.request.body).toEqual({ responder_sempre: true });
    pref.flush(conversa({ responder_sempre: true }));
    await bombear(h);
    expect(pressionado(h, 'conversa-responder-sim')).toBe('true');
    expect(avisos().at(-1)?.mensagem).toBe('Preferência salva.');
  });

  it('test_ca24b_5_limpar_pela_confirmacao_sem_perigo_e_cancelar_devolve_o_foco', async () => {
    const h = await abrir('/conversas/1');
    await clicar(h, '#conversa-limpar', 8);
    let d = dialogos();
    expect(d.length).toBe(1);
    expect(texto(d[0].querySelector('h2'))).toBe('Recomeçar conversa');
    expect(botao(d[0], 'Recomeçar conversa')!.classList).not.toContain('otz-botao--perigo');
    await responder(h, 'Cancelar');
    expect(escritas().length).toBe(0);
    expect(document.activeElement?.id).toBe('conversa-limpar');
    await clicar(h, '#conversa-limpar', 8);
    d = dialogos();
    await responder(h, 'Recomeçar conversa');
    const post = http.expectOne((r) => r.method === 'POST' && r.url === '/api/conversas/1/limpar');
    expect(post.request.body).toEqual({});
    post.flush(conversa());
    await bombear(h);
    expect(avisos().at(-1)?.mensagem).toBe('Contexto limpo: a próxima resposta começa do zero.');
  });

  it('test_ca24b_5_apagar_com_perigo_volta_a_lista_e_foca_o_titulo', async () => {
    const h = await abrir('/conversas/1');
    await sujarApelido(h);
    await clicar(h, '#conversa-apagar', 8);
    const d = dialogos();
    expect(d.length).toBe(1);
    expect(texto(d[0].querySelector('h2'))).toBe('Apagar conversa');
    expect(texto(d[0])).toContain('Apagar a conversa Ana Exemplo?');
    expect(botao(d[0], 'Apagar')!.classList).toContain('otz-botao--perigo');
    await responder(h, 'Apagar');
    http.expectOne((r) => r.method === 'DELETE' && r.url === '/api/conversas/1').flush(null);
    banco.conversas = banco.conversas.filter((c) => c.id !== 1);
    await bombear(h);
    // Sem perguntar do apelido sujo: a conversa não existe mais
    expect(dialogos().length).toBe(0);
    expect(url()).toBe('/conversas');
    expect(avisos().at(-1)?.mensagem).toBe('Conversa apagada.');
    expect(document.activeElement?.id).toBe('conversas-titulo-lista');
    expect(q(h, 'li[data-conversa="1"]')).toBeNull();
  });
});

describe('CA24b.10 409 ao autorizar sem destino (detalhe)', () => {
  it('test_ca24b_10_detalhe_409_mostra_defina_o_destino_e_reverte', async () => {
    const h = await abrir('/conversas/2');
    expect(pressionado(h, 'conversa-autorizada-nao')).toBe('true');
    await clicar(h, '#conversa-autorizada-sim');
    const put = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/conversas/2');
    expect(put.request.body).toEqual({ autorizada: true });
    put.flush(
      { detail: 'Conversa sem destino: defina com PUT /api/conversas/2/destino' },
      { status: 409, statusText: 'Conflict' },
    );
    await bombear(h);
    const ultimo = avisos().at(-1)!;
    expect(ultimo.tipo).toBe('erro');
    expect(ultimo.mensagem).toBe('Defina o destino da conversa antes de autorizar.');
    expect(pressionado(h, 'conversa-autorizada-nao')).toBe('true');
    expect(pressionado(h, 'conversa-autorizada-sim')).toBe('false');
  });

  it('test_ca24b_10_409_em_outra_alteracao_mantem_o_detail_do_servidor', async () => {
    const h = await abrir('/conversas/1');
    await clicar(h, '#conversa-responder-sim');
    http
      .expectOne((r) => r.method === 'PUT')
      .flush({ detail: 'Conflito sintético.' }, { status: 409, statusText: 'Conflict' });
    await bombear(h);
    expect(avisos().at(-1)?.mensagem).toBe('Conflito sintético.');
  });
});

describe('CA24b.6 guard de saída na Conversa', () => {
  it('test_ca24b_6_trocar_de_conversa_e_sair_perguntam_com_a_confirmacao_atendimento', async () => {
    const h = await abrir('/conversas/1');
    await sujarApelido(h);
    const link = q<HTMLAnchorElement>(h, 'li[data-conversa="3"] a')!;
    link.focus();
    link.click();
    await bombear(h);
    const d = dialogos();
    expect(d.length).toBe(1);
    expect(texto(d[0].querySelector('h2'))).toBe('Descartar alterações?');
    expect(botao(d[0], 'Descartar e sair')!.classList).not.toContain('otz-botao--perigo');
    await responder(h, 'Continuar editando');
    expect(url()).toBe('/conversas/1');
    expect(q<HTMLInputElement>(h, '#conversa-apelido')!.value).toBe('Ana Editada');
    expect(document.activeElement).toBe(link);
    void TestBed.inject(Router).navigateByUrl('/fora');
    await bombear(h);
    await responder(h, 'Descartar e sair');
    expect(url()).toBe('/fora');
  });
});

describe('CA24b.7 respostas atrasadas', () => {
  it('test_ca24b_7_carga_da_1_atrasada_e_cancelada_ao_ir_para_a_3', async () => {
    banco.segurar.add('/api/conversas/1');
    const h = await abrir('/conversas/1');
    const get1 = http.expectOne('/api/conversas/1');
    await ir(h, '/conversas/3');
    expect(get1.cancelled).toBe(true);
    expect(texto(q(h, '#titulo-conversa'))).toBe('Grupo Teste');
    expect(texto(q(h, 'app-conversa-page'))).not.toContain('Ana Exemplo');
  });

  it('test_ca24b_7_put_da_1_que_chega_na_3_nao_mexe_na_tela_nem_e_cancelado', async () => {
    const erros = vi.spyOn(console, 'error');
    const h = await abrir('/conversas/1');
    await clicar(h, '#conversa-responder-sim');
    const put = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/conversas/1');
    await ir(h, '/conversas/3');
    expect(put.cancelled).toBe(false);
    // A 3 não fica travada pela ação da 1
    expect(q<HTMLButtonElement>(h, '#conversa-responder-nao')!.disabled).toBe(false);
    const apelido = q<HTMLInputElement>(h, '#conversa-apelido')!;
    apelido.focus();
    put.flush(conversa({ responder_sempre: true, apelido: 'Ana Exemplo' }));
    await bombear(h);
    expect(url()).toBe('/conversas/3');
    expect(texto(q(h, '#titulo-conversa'))).toBe('Grupo Teste');
    expect(q<HTMLInputElement>(h, '#conversa-apelido')!.value).toBe('Grupo Teste');
    expect(avisos().at(-1)?.mensagem).toBe('Ana Exemplo: Preferência salva.');
    expect(document.activeElement).toBe(apelido);
    semNg0911(erros);
  });

  it('test_ca24b_7_sair_cancela_leituras_e_mantem_escritas_sem_ng0911', async () => {
    const erros = vi.spyOn(console, 'error');
    banco.segurar.add('/api/opcoes');
    const h = await abrir('/conversas/1');
    const opcoes = http.expectOne('/api/opcoes');
    await clicar(h, '#conversa-limpar', 8);
    await responder(h, 'Recomeçar conversa');
    const post = http.expectOne((r) => r.method === 'POST' && r.url === '/api/conversas/1/limpar');
    await ir(h, '/fora');
    expect(url()).toBe('/fora');
    expect(opcoes.cancelled).toBe(true);
    expect(post.cancelled).toBe(false);
    post.flush(conversa());
    await bombear(h);
    expect(avisos().at(-1)?.mensagem).toBe('Ana Exemplo: Contexto limpo: a próxima resposta começa do zero.');
    semNg0911(erros);

    // A carga do detalhe em voo ao sair também é cancelada
    banco.segurar.clear();
    banco.segurar.add('/api/conversas/3');
    await ir(h, '/conversas/3');
    const get3 = http.expectOne('/api/conversas/3');
    await ir(h, '/fora');
    expect(get3.cancelled).toBe(true);
    semNg0911(erros);
  });

  it('test_ca24b_7_dialogo_de_apagar_aberto_sai_junto_ao_trocar_de_conversa', async () => {
    const h = await abrir('/conversas/1');
    await clicar(h, '#conversa-apagar', 8);
    expect(dialogos().length).toBe(1);
    await ir(h, '/conversas/3');
    expect(dialogos().length).toBe(0);
    expect(escritas().length).toBe(0);
    expect(texto(q(h, '#titulo-conversa'))).toBe('Grupo Teste');
  });
});
