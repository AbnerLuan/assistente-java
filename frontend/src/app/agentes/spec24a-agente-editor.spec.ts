// QA da spec 24a (painel), editor de Agente (e a lista que o hospeda), só o que mudou: Apagar com
// perigo e foco (CA24a.15), duplo envio (CA24a.16), Duplicando… (CA24a.17), guard com a
// Confirmacao (CA24a.19), respostas atrasadas e leituras canceladas, inclusive o
// opcoes() com refCount (CA24a.20/25), e Object.hasOwn nos mapas de ferramentas (CA24a.31).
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
import { Agente, Conversa, Opcoes } from '../core/api';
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
  modelos: [
    { id: 'modelo-exemplo-a', nome: 'Modelo Exemplo A' },
    { id: 'modelo-exemplo-b', nome: 'Modelo Exemplo B' },
  ],
  ferramentas: ['web_search', 'lembretes', 'historico', 'central', 'ferramenta_exemplo'],
  tipos_destino: ['agente', 'servico'],
};

function agente(extra: Partial<Agente> = {}): Agente {
  return {
    id: 1,
    nome: 'Secretária Exemplo',
    system_prompt: 'Você é uma secretária de exemplo.',
    modelo: 'modelo-exemplo-a',
    ferramentas: ['web_search'],
    ativo: true,
    criado_em: '2026-09-01T10:00:00',
    atualizado_em: '2026-09-01T10:00:00',
    ...extra,
  };
}

function conversa(extra: Partial<Conversa> = {}): Conversa {
  return {
    id: 1,
    numero_id: 1,
    numero_apelido: null,
    jid: 'jid-sintetico-1',
    apelido: 'Ana Exemplo',
    tipo_jid: 'individual',
    destino_tipo: 'agente',
    destino_id: 1,
    destino_nome: 'Secretária Exemplo',
    autorizada: true,
    responder_sempre: false,
    criada_em: '2026-09-01T10:00:00',
    ultima_mensagem_em: null,
    ...extra,
  } as Conversa;
}

let http: HttpTestingController;
let rotaAgentes: Route;
let banco: {
  agentes: Agente[];
  opcoes: Opcoes;
  conversas: Record<number, Conversa[]>;
  segurar: Set<string>;
};

beforeAll(async () => {
  const pai = routes.find((r) => r.path === '' && r.children)!;
  rotaAgentes = await semLazy(pai.children!.find((r) => r.path === 'agentes')!);
});

function servir(r: TestRequest): void {
  const u = r.request.url;
  if (u === '/api/opcoes') return r.flush(banco.opcoes);
  if (u === '/api/agentes') return r.flush(banco.agentes);
  const m = /^\/api\/agentes\/(\d+)(\/conversas)?$/.exec(u);
  if (m && m[2]) return r.flush(banco.conversas[Number(m[1])] ?? []);
  const achado = m ? banco.agentes.find((a) => a.id === Number(m[1])) : undefined;
  if (achado) return r.flush(achado);
  r.flush({ detail: 'Agente não encontrado' }, { status: 404, statusText: 'x' });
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

function botao(onde: ParentNode, rotulo: string): HTMLButtonElement | undefined {
  return Array.from(onde.querySelectorAll<HTMLButtonElement>('button')).find(
    (b) => texto(b) === rotulo,
  );
}

async function sujar(h: RouterTestingHarness): Promise<void> {
  const nome = q<HTMLInputElement>(h, '#agente-nome')!;
  nome.value = 'Secretária Exemplo 2';
  nome.dispatchEvent(new Event('input'));
  nome.dispatchEvent(new Event('blur'));
  await bombear(h, 2);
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
const escritas = (): TestRequest[] => http.match((r) => r.method !== 'GET');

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
    agentes: [
      agente(),
      agente({ id: 2, nome: 'Pesquisa Teste', ativo: false, ferramentas: [] }),
      agente({ id: 3, nome: 'Agenda Modelo', modelo: 'modelo-exemplo-antigo' }),
    ],
    opcoes: OPCOES,
    conversas: { 1: [conversa()] },
    segurar: new Set(),
  };
  TestBed.configureTestingModule({
    providers: [
      provideRouter(
        [
          { path: 'login', component: Fora },
          { path: 'servicos', component: Fora },
          { path: 'conversas/:id', component: Fora },
          rotaAgentes,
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
  vi.restoreAllMocks();
});

// ---------------------------------------------------------------------------------------------
describe('CA24a.15 Apagar agente', () => {
  it('test_ca24a_15_cancelar_nao_faz_pedido_e_devolve_o_foco', async () => {
    const h = await abrir('/agentes/2');
    const apagar = q<HTMLButtonElement>(h, '#agente-apagar')!;
    apagar.focus();
    apagar.click();
    await bombear(h);
    const d = dialogos();
    expect(d.length).toBe(1);
    expect(texto(d[0].querySelector('h2'))).toBe('Apagar agente');
    expect(texto(d[0])).toContain('Apagar o agente "Pesquisa Teste"? Esta ação não pode ser desfeita.');
    expect(botao(d[0], 'Apagar')!.classList).toContain('otz-botao--perigo');
    await responder(h, 'Cancelar');
    expect(dialogos().length).toBe(0);
    expect(escritas().length).toBe(0);
    expect(document.activeElement).toBe(q(h, '#agente-apagar'));
  });

  it('test_ca24a_15_apagar_volta_para_a_lista_e_foca_novo_agente', async () => {
    const h = await abrir('/agentes/2');
    await sujar(h);
    q<HTMLButtonElement>(h, '#agente-apagar')!.click();
    await bombear(h);
    await responder(h, 'Apagar');
    http.expectOne((r) => r.method === 'DELETE' && r.url === '/api/agentes/2').flush(null);
    await bombear(h);
    expect(url()).toBe('/agentes');
    expect(dialogos().length).toBe(0);
    expect(avisos().at(-1)?.mensagem).toBe('Agente apagado.');
    expect(document.activeElement?.id).toBe('agentes-novo');
  });
});

describe('CA24a.16/17 salvar e duplicar', () => {
  it('test_ca24a_16_duplo_envio_faz_um_put_so_com_o_corpo_de_hoje', async () => {
    const h = await abrir('/agentes/2');
    await sujar(h);
    const salvar = q<HTMLButtonElement>(h, '#agente-salvar')!;
    salvar.click();
    q<HTMLFormElement>(h, 'form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    await bombear(h);
    const puts = http.match((r) => r.method === 'PUT');
    expect(puts.length).toBe(1);
    expect(puts[0].request.body).toEqual({
      nome: 'Secretária Exemplo 2',
      modelo: 'modelo-exemplo-a',
      system_prompt: 'Você é uma secretária de exemplo.',
      ferramentas: [],
      ativo: false,
    });
  });

  it('test_ca24a_17_duplicar_em_voo_mostra_duplicando_e_um_post_so', async () => {
    const h = await abrir('/agentes/2');
    const duplicar = q<HTMLButtonElement>(h, '#agente-duplicar')!;
    duplicar.click();
    duplicar.click();
    await bombear(h);
    const posts = http.match((r) => r.method === 'POST' && r.url === '/api/agentes/2/duplicar');
    expect(posts.length).toBe(1);
    const emVoo = q<HTMLButtonElement>(h, '#agente-duplicar')!;
    expect(texto(emVoo)).toBe('Duplicando…');
    expect(emVoo.disabled).toBe(true);
    expect(emVoo.querySelector('i.pi-spinner')?.getAttribute('aria-hidden')).toBe('true');
    expect(q<HTMLButtonElement>(h, '#agente-apagar')!.disabled).toBe(true);
    expect(q<HTMLButtonElement>(h, '#agente-salvar')!.disabled).toBe(true);
    expect(q(h, 'form')!.getAttribute('aria-busy')).toBe('true');
    posts[0].flush(null, { status: 500, statusText: 'x' });
    await bombear(h);
    expect(texto(q(h, '#agente-duplicar'))).toBe('Duplicar');
    expect(q<HTMLButtonElement>(h, '#agente-duplicar')!.disabled).toBe(false);
    expect(q(h, 'form')!.hasAttribute('aria-busy')).toBe(false);
  });
});

describe('CA24a.19 guard no editor de Agente', () => {
  it('test_ca24a_19_link_da_lista_e_outra_tela_perguntam_com_a_confirmacao_atendimento', async () => {
    const h = await abrir('/agentes/2');
    await sujar(h);
    const link = q<HTMLAnchorElement>(h, 'tbody tr[data-agente="1"] a')!;
    link.focus();
    link.click();
    await bombear(h);
    const d = dialogos();
    expect(d.length).toBe(1);
    expect(texto(d[0].querySelector('h2'))).toBe('Descartar alterações?');
    expect(botao(d[0], 'Descartar e sair')!.classList).not.toContain('otz-botao--perigo');
    await responder(h, 'Continuar editando');
    expect(url()).toBe('/agentes/2');
    expect(q<HTMLInputElement>(h, '#agente-nome')!.value).toBe('Secretária Exemplo 2');
    expect(document.activeElement).toBe(link);
    // Sair para outra tela (como o menu da casca)
    void TestBed.inject(Router).navigateByUrl('/servicos');
    await bombear(h);
    await responder(h, 'Descartar e sair');
    expect(url()).toBe('/servicos');
  });
});

describe('CA24a.20/25 respostas atrasadas e leituras canceladas', () => {
  it('test_ca24a_20_duplicar_do_1_que_chega_no_2_nao_navega', async () => {
    const h = await abrir('/agentes/1');
    q<HTMLButtonElement>(h, '#agente-duplicar')!.click();
    await bombear(h);
    const post = http.expectOne('/api/agentes/1/duplicar');
    await ir(h, '/agentes/2');
    expect(texto(q(h, '#agente-duplicar'))).toBe('Duplicar');
    const nome = q<HTMLInputElement>(h, '#agente-nome')!;
    nome.focus();
    post.flush(agente({ id: 9, nome: 'Secretária Exemplo (cópia)' }));
    await bombear(h);
    expect(url()).toBe('/agentes/2');
    expect(texto(q(h, '#titulo-agente'))).toBe('Pesquisa Teste');
    expect(avisos().at(-1)?.mensagem).toBe('Cópia criada: Secretária Exemplo (cópia)');
    expect(document.activeElement).toBe(nome);
  });

  it('test_ca24a_20_carga_e_conversas_do_1_atrasadas_nao_mexem_no_2', async () => {
    banco.segurar.add('/api/agentes/1');
    const h = await abrir('/agentes/1');
    const get1 = http.expectOne('/api/agentes/1');
    await ir(h, '/agentes/2');
    expect(get1.cancelled).toBe(true);
    expect(texto(q(h, '#titulo-agente'))).toBe('Pesquisa Teste');
    // Conversas: 2 → 1 com a lista de conversas do 1 em voo, e volta para o 2
    banco.segurar.delete('/api/agentes/1');
    banco.segurar.add('/api/agentes/1/conversas');
    await ir(h, '/agentes/1');
    const conv1 = http.expectOne('/api/agentes/1/conversas');
    await ir(h, '/agentes/2');
    expect(conv1.cancelled).toBe(true);
    expect(texto(q(h, '#titulo-agente'))).toBe('Pesquisa Teste');
    expect(raiz(h).textContent).not.toContain('Ana Exemplo');
  });

  it('test_ca24a_25_sair_com_opcoes_obter_e_conversas_em_voo_cancela_os_tres', async () => {
    banco.segurar.add('/api/opcoes');
    banco.segurar.add('/api/agentes/1');
    const h = await abrir('/agentes/1');
    const opcoes = http.match('/api/opcoes');
    // A lista e o editor dividem a mesma consulta (shareReplay)
    expect(opcoes.length).toBe(1);
    const obter = http.match('/api/agentes/1');
    expect(obter.length).toBe(1);
    await ir(h, '/servicos');
    expect(url()).toBe('/servicos');
    expect(opcoes[0].cancelled).toBe(true);
    expect(obter[0].cancelled).toBe(true);
    // A consulta cancelada não fica presa no cache: voltar refaz e a tela carrega
    banco.segurar.clear();
    await ir(h, '/agentes/1');
    expect(texto(q(h, '#titulo-agente'))).toBe('Secretária Exemplo');
    expect(q<HTMLSelectElement>(h, '#agente-modelo')!.value).toBe('modelo-exemplo-a');

    banco.segurar.add('/api/agentes/1/conversas');
    await ir(h, '/agentes/2');
    await ir(h, '/agentes/1');
    const conv = http.expectOne('/api/agentes/1/conversas');
    await ir(h, '/servicos');
    expect(conv.cancelled).toBe(true);
  });

  it('test_ca24a_25_sair_do_editor_com_a_lista_montada_nao_cancela_opcoes', async () => {
    banco.segurar.add('/api/opcoes');
    const h = await abrir('/agentes/1');
    const opcoes = http.match('/api/opcoes');
    expect(opcoes.length).toBe(1);
    // Sai só do editor; a lista continua inscrita
    await ir(h, '/agentes');
    expect(opcoes[0].cancelled).toBe(false);
    opcoes[0].flush(OPCOES);
    await bombear(h);
    expect(texto(q(h, 'tbody tr[data-agente="1"]'))).toContain('Modelo Exemplo A');
  });

  it('test_ca24a_25_sair_com_put_em_voo_nao_cancela_e_resposta_nao_lanca', async () => {
    const erros = vi.spyOn(console, 'error');
    const h = await abrir('/agentes/2');
    await sujar(h);
    q<HTMLButtonElement>(h, '#agente-salvar')!.click();
    await bombear(h);
    const put = http.expectOne((r) => r.method === 'PUT');
    void TestBed.inject(Router).navigateByUrl('/servicos');
    await bombear(h);
    await responder(h, 'Descartar e sair');
    expect(put.cancelled).toBe(false);
    put.flush(agente({ id: 2, nome: 'Secretária Exemplo 2' }));
    await bombear(h);
    expect(url()).toBe('/servicos');
    expect(avisos().at(-1)?.mensagem).toBe('Secretária Exemplo 2: Agente salvo.');
    expect(erros.mock.calls.map((c) => String(c[0])).join('\n')).not.toMatch(/NG0911/);
  });
});

describe('CA24a.31 Object.hasOwn nos mapas de ferramentas', () => {
  it('test_ca24a_31_chaves_do_prototipo_aparecem_cruas_sem_dica_nem_nota_e_alternam', async () => {
    const perigosas = ['constructor', 'toString', '__proto__', 'hasOwnProperty'];
    banco.opcoes = { ...OPCOES, ferramentas: ['web_search', 'central', ...perigosas.slice(0, 2)] };
    banco.agentes[1].ferramentas = perigosas.slice(2);
    const h = await abrir('/agentes/2');
    for (const f of perigosas) {
      const chip = q<HTMLButtonElement>(h, `button[data-ferramenta="${f}"]`);
      expect(chip, f).not.toBeNull();
      expect(texto(chip), f).toBe(f);
      expect(chip!.closest('.agente__ferramenta')!.querySelector('app-ajuda'), f).toBeNull();
    }
    // Dica e nota só das conhecidas
    const web = q(h, 'button[data-ferramenta="web_search"]')!.closest('.agente__ferramenta')!;
    expect(web.querySelector('app-ajuda')).not.toBeNull();
    const notas = Array.from(raiz(h).querySelectorAll('.agente__nota')).map((n) => texto(n));
    expect(notas.length).toBe(1);
    expect(notas[0]).toMatch(/^Central \(finanças e saúde\):/);
    const proto = q<HTMLButtonElement>(h, 'button[data-ferramenta="__proto__"]')!;
    expect(proto.getAttribute('aria-pressed')).toBe('true');

    q<HTMLButtonElement>(h, 'button[data-ferramenta="constructor"]')!.click();
    await bombear(h, 2);
    q<HTMLButtonElement>(h, 'button[data-ferramenta="__proto__"]')!.click();
    await bombear(h, 2);
    expect(q(h, 'button[data-ferramenta="constructor"]')!.getAttribute('aria-pressed')).toBe('true');
    expect(q(h, 'button[data-ferramenta="__proto__"]')!.getAttribute('aria-pressed')).toBe('false');
    q<HTMLFormElement>(h, 'form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    await bombear(h);
    const put = http.expectOne((r) => r.method === 'PUT');
    expect((put.request.body as { ferramentas: string[] }).ferramentas).toEqual([
      'hasOwnProperty',
      'constructor',
    ]);
  });
});
