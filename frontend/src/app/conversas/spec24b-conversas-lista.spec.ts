// QA da spec 24b (painel), lista de Conversas e o diálogo "Nova conversa", só o que mudou: itens da
// lista e Autorizar visível em pendentes (CA24b.2), filtro segmentado e resposta de filtro antigo
// (CA24b.3), Nova conversa na JanelaModal (CA24b.4) e o texto do 409 ao autorizar (CA24b.10).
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
import { Agente, Conversa, ConversaNova, Opcoes, Servico } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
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
    ultima_mensagem_em: '2026-10-12T09:30:00',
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
  if (u === '/api/conversas') {
    const a = r.request.params.get('autorizada');
    const l = a === null ? banco.conversas : banco.conversas.filter((c) => String(c.autorizada) === a);
    return r.flush(l);
  }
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

const item = (h: RouterTestingHarness, id: number): HTMLElement | null =>
  q(h, `li[data-conversa="${id}"]`);
const autorizarDe = (h: RouterTestingHarness, id: number): HTMLButtonElement | null =>
  item(h, id)?.querySelector<HTMLButtonElement>('.conversas__acoes button') ?? null;
const janela = (): HTMLDialogElement | null =>
  document.querySelector<HTMLDialogElement>('dialog[role="dialog"]');

async function preencher(h: RouterTestingHarness, id: string, valor: string, evento = 'input') {
  const el = document.getElementById(id) as HTMLInputElement | HTMLSelectElement;
  el.value = valor;
  el.dispatchEvent(new Event(evento));
  if (evento === 'input') el.dispatchEvent(new Event('blur'));
  await bombear(h, 2);
}

async function abrirNova(h: RouterTestingHarness): Promise<HTMLDialogElement> {
  const b = q<HTMLButtonElement>(h, '#conversas-nova')!;
  b.focus();
  b.click();
  await bombear(h);
  const d = janela();
  if (!d) throw new Error('janela não abriu');
  return d;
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
        numero_apelido: null,
        numero_id: 3,
        ultima_mensagem_em: null,
      }),
      conversa({
        id: 3,
        jid: 'grupo-sintetico-3',
        apelido: 'Grupo Teste',
        tipo_jid: 'grupo',
        autorizada: false,
      }),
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
describe('CA24b.2 itens da lista', () => {
  it('test_ca24b_2_item_mostra_apelido_jid_numero_tipo_destino_e_tag', async () => {
    const h = await abrir('/conversas');
    const ana = item(h, 1)!;
    expect(texto(ana.querySelector('.conversas__apelido'))).toBe('Ana Exemplo');
    // Spec 40, D2: o jid cru não aparece na lista (fica em "Detalhes técnicos" do detalhe)
    expect(ana.querySelector('code')).toBeNull();
    expect(texto(ana)).not.toContain('jid-sintetico-1');
    expect(ana.querySelector('time')?.getAttribute('datetime')).toBe('2026-10-12T09:30:00');
    expect(texto(ana.querySelector('time'))).toBe('12/10 09:30');
    expect(texto(ana)).toContain('Principal');
    expect(texto(ana)).toContain('Individual');
    expect(texto(ana)).toContain('Secretária Exemplo (Agente)');
    const tag = ana.querySelector('.otz-tag[data-autorizada]')!;
    expect(texto(tag)).toBe('Autorizada');
    expect(tag.querySelector('i.pi-check-circle')?.getAttribute('aria-hidden')).toBe('true');

    const sem = item(h, 2)!;
    // Spec 40, D2: sem apelido, o nome do chat (aqui o jid sintético não é telefone nem grupo) em estilo de ausência
    expect(texto(sem.querySelector('.conversas__apelido'))).toBe('jid-sintetico-2');
    expect(sem.querySelector('.conversas__apelido--ausente')).not.toBeNull();
    expect(sem.querySelector('code')).toBeNull();
    expect(texto(sem)).toContain('#3');
    expect(texto(sem)).toContain('Sem destino');
    const pend = sem.querySelector('.otz-tag[data-autorizada]')!;
    expect(texto(pend)).toBe('Pendente');
    expect(pend.querySelector('i.pi-clock')?.getAttribute('aria-hidden')).toBe('true');

    expect(texto(item(h, 3))).toContain('Grupo');
    expect(item(h, 3)!.querySelector('i.pi-users')).not.toBeNull();
  });

  it('test_ca24b_2_item_aberto_tem_aria_current_page_e_so_ele', async () => {
    const h = await abrir('/conversas/1');
    const atuais = Array.from(raiz(h).querySelectorAll('.conversas__itens [aria-current="page"]'));
    expect(atuais.length).toBe(1);
    expect(atuais[0].closest('li')?.getAttribute('data-conversa')).toBe('1');
    expect(q(h, '.conversas__escolha')).toBeNull();
  });

  it('test_ca24b_2_autorizar_visivel_so_em_pendentes_com_aria_label_do_item', async () => {
    const h = await abrir('/conversas');
    expect(autorizarDe(h, 1)).toBeNull();
    const b3 = autorizarDe(h, 3)!;
    expect(texto(b3)).toBe('Autorizar');
    // Spec 37 (D12): pendente sem destino mostra "Definir destino" (link para o detalhe), não "Autorizar"
    const link2 = q<HTMLAnchorElement>(h, 'li[data-conversa="2"] a[data-definir-destino]')!;
    expect(texto(link2)).toBe('Definir destino');
    expect(link2.getAttribute('aria-label')).toBe('Definir destino de jid-sintetico-2');
    expect(autorizarDe(h, 2)).toBeNull();
    // Com apelido, o rótulo cita o apelido
    expect(b3.getAttribute('aria-label')).toBe('Autorizar Grupo Teste');
    const b2 = b3;
    // Sempre visível: não depende de hover nem de classe que esconda
    expect(b2.hidden).toBe(false);
    expect(b2.closest('[hidden], .otz-sr-only')).toBeNull();
    expect(b2.querySelector('i.pi')?.getAttribute('aria-hidden')).toBe('true');
  });

  it('test_ca24b_2_quem_so_ve_nao_tem_autorizar_nem_nova_conversa', async () => {
    TestBed.inject(EuService).eu.set({
      tipo: 'usuario',
      id: 7,
      login: 'leitor',
      nome: 'Leitor Exemplo',
      trocar_senha: false,
      permissoes: { conversas: 'ver' },
    } as never);
    const h = await abrir('/conversas');
    expect(item(h, 2)).not.toBeNull();
    expect(raiz(h).querySelector('.conversas__acoes')).toBeNull();
    expect(q(h, '#conversas-nova')).toBeNull();
  });

  it('test_ca24b_2_autorizar_faz_um_put_so_e_atualiza_o_item', async () => {
    const h = await abrir('/conversas');
    const b = autorizarDe(h, 3)!;
    b.focus();
    b.click();
    b.click();
    await bombear(h, 2);
    const puts = http.match((r) => r.method === 'PUT');
    expect(puts.length).toBe(1);
    expect(puts[0].request.url).toBe('/api/conversas/3');
    expect(puts[0].request.body).toEqual({ autorizada: true });
    puts[0].flush({ ...banco.conversas[2], autorizada: true });
    await bombear(h);
    expect(avisos().at(-1)?.mensagem).toBe('Conversa autorizada.');
    expect(autorizarDe(h, 3)).toBeNull();
    expect(texto(item(h, 3)!.querySelector('.otz-tag[data-autorizada]'))).toBe('Autorizada');
    // O botão sumiu: o foco não fica no body
    expect(document.activeElement?.id).toBe('conversas-titulo-lista');
  });

  it('test_ca24b_2_estados_vazio_por_filtro_erro_com_tentar_de_novo_e_escolha', async () => {
    banco.segurar.add('/api/conversas');
    const h = await abrir('/conversas');
    expect(q(h, '[aria-busy="true"]')).not.toBeNull();
    expect(texto(raiz(h))).toContain('Carregando conversas');
    http.expectOne('/api/conversas').flush({ detail: 'Falha sintética' }, { status: 500, statusText: 'x' });
    banco.segurar.clear();
    await bombear(h);
    const alerta = q(h, '[role="alert"]')!;
    expect(texto(alerta)).toContain('Não conseguimos carregar as conversas');
    expect(q(h, '.conversas__escolha')).toBeNull();
    botao(alerta, 'Tentar de novo')!.click();
    await bombear(h);
    expect(document.activeElement?.id).toBe('conversas-titulo-lista');
    expect(item(h, 1)).not.toBeNull();
    expect(texto(q(h, '.conversas__escolha'))).toContain('Escolha uma conversa na lista');

    banco.conversas = banco.conversas.filter((c) => c.autorizada);
    q<HTMLButtonElement>(h, 'button[data-filtro="pendentes"]')!.click();
    await bombear(h);
    expect(texto(raiz(h))).toContain('Nenhuma conversa pendente');
    expect(q(h, '.conversas__escolha')).toBeNull();
    banco.conversas = [];
    q<HTMLButtonElement>(h, 'button[data-filtro="autorizadas"]')!.click();
    await bombear(h);
    expect(texto(raiz(h))).toContain('Nenhuma conversa autorizada');
  });
});

describe('CA24b.3 filtro segmentado', () => {
  it('test_ca24b_3_aria_pressed_e_parametros_de_hoje', async () => {
    const h = await abrir('/conversas');
    const grupo = q(h, '.otz-segmentado[role="group"]')!;
    expect(grupo.getAttribute('aria-label')).toBe('Filtro de conversas');
    const pressionados = () =>
      Array.from(grupo.querySelectorAll('button')).map((b) => [texto(b), b.getAttribute('aria-pressed')]);
    expect(pressionados()).toEqual([
      ['Todas', 'true'],
      ['Autorizadas', 'false'],
      ['Pendentes', 'false'],
    ]);
    banco.segurar.add('/api/conversas?autorizada=false');
    q<HTMLButtonElement>(h, 'button[data-filtro="pendentes"]')!.click();
    await bombear(h, 2);
    const req = http.expectOne((r) => r.url === '/api/conversas');
    expect(req.request.params.keys()).toEqual(['autorizada']);
    expect(req.request.params.get('autorizada')).toBe('false');
    expect(pressionados()[2]).toEqual(['Pendentes', 'true']);
    expect(pressionados()[0]).toEqual(['Todas', 'false']);
    banco.segurar.clear();
    servir(req);
    await bombear(h);
    banco.segurar.add('/api/conversas?autorizada=true');
    q<HTMLButtonElement>(h, 'button[data-filtro="autorizadas"]')!.click();
    await bombear(h, 1);
    const aut = http.expectOne('/api/conversas?autorizada=true');
    expect(aut.request.params.get('autorizada')).toBe('true');
    servir(aut);
    banco.segurar.clear();
    banco.segurar.add('/api/conversas');
    q<HTMLButtonElement>(h, 'button[data-filtro="todas"]')!.click();
    await bombear(h, 1);
    const todas = http.expectOne('/api/conversas');
    expect(todas.request.params.keys()).toEqual([]);
    servir(todas);
  });

  it('test_ca24b_3_resposta_atrasada_de_filtro_antigo_e_descartada', async () => {
    const h = await abrir('/conversas');
    banco.segurar.add('/api/conversas?autorizada=false');
    banco.segurar.add('/api/conversas?autorizada=true');
    q<HTMLButtonElement>(h, 'button[data-filtro="pendentes"]')!.click();
    await bombear(h, 1);
    q<HTMLButtonElement>(h, 'button[data-filtro="autorizadas"]')!.click();
    await bombear(h, 1);
    const pend = http.expectOne('/api/conversas?autorizada=false');
    const aut = http.expectOne('/api/conversas?autorizada=true');
    aut.flush([banco.conversas[0]]);
    await bombear(h, 2);
    // A de pendentes chega depois: não vale mais
    pend.flush([banco.conversas[1], banco.conversas[2]]);
    await bombear(h, 2);
    expect(item(h, 1)).not.toBeNull();
    expect(item(h, 2)).toBeNull();
    expect(item(h, 3)).toBeNull();
    expect(q(h, 'button[data-filtro="autorizadas"]')!.getAttribute('aria-pressed')).toBe('true');
  });

  it('test_ca24b_3_erro_atrasado_de_filtro_antigo_nao_vira_estado_de_erro', async () => {
    const h = await abrir('/conversas');
    banco.segurar.add('/api/conversas?autorizada=false');
    q<HTMLButtonElement>(h, 'button[data-filtro="pendentes"]')!.click();
    await bombear(h, 1);
    const pend = http.expectOne('/api/conversas?autorizada=false');
    q<HTMLButtonElement>(h, 'button[data-filtro="todas"]')!.click();
    await bombear(h);
    pend.flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await bombear(h);
    expect(q(h, '[role="alert"]')).toBeNull();
    expect(raiz(h).querySelectorAll('li[data-conversa]').length).toBe(3);
  });
});

describe('CA24b.4 Nova conversa', () => {
  it('test_ca24b_4_janela_modal_com_titulo_e_descricao_ligados', async () => {
    const h = await abrir('/conversas');
    const d = await abrirNova(h);
    expect(d.hasAttribute('open')).toBe(true);
    expect(d.getAttribute('aria-labelledby')).toBe('nova-conversa-titulo');
    expect(d.getAttribute('aria-describedby')).toBe('nova-conversa-descricao');
    expect(texto(document.getElementById('nova-conversa-titulo'))).toBe('Nova conversa');
    expect(document.getElementById('nova-conversa-descricao')).not.toBeNull();
    // Campos de hoje
    for (const id of ['nova-jid', 'nova-apelido', 'nova-tipo', 'nova-destino', 'nova-responder-sempre']) {
      expect(document.getElementById(id), id).not.toBeNull();
    }
    // Sem as classes do FormsModule/ReactiveFormsModule
    expect(d.querySelector('[class*="ng-"]')).toBeNull();
  });

  it('test_ca24b_4_normaliza_o_jid_e_manda_o_corpo_de_hoje', async () => {
    const h = await abrir('/conversas');
    const d = await abrirNova(h);
    // O sufixo que a própria dica do campo cita
    const sufixo = texto(d.querySelector('#nova-jid-dica code'));
    expect(sufixo.startsWith('@')).toBe(true);
    await preencher(h, 'nova-jid', '  +5511900000009  ');
    await preencher(h, 'nova-apelido', '   ');
    await preencher(h, 'nova-destino', '1', 'change');
    (document.getElementById('nova-responder-sempre') as HTMLInputElement).click();
    await bombear(h, 2);
    botao(janela()!, 'Cadastrar')!.click();
    await bombear(h, 2);
    const post = http.expectOne((r) => r.method === 'POST' && r.url === '/api/conversas');
    expect(post.request.body).toEqual({
      jid: '5511900000009' + sufixo,
      apelido: null,
      destino_tipo: 'AGENTE',
      destino_id: 1,
      responder_sempre: true,
    });
    const nova = conversa({ id: 9, jid: (post.request.body as ConversaNova).jid, apelido: null });
    banco.conversas.push(nova);
    post.flush(nova, { status: 201, statusText: 'Created' });
    await bombear(h);
    expect(janela()).toBeNull();
    expect(avisos().at(-1)?.mensagem).toBe('Conversa cadastrada.');
    expect(url()).toBe('/conversas/9');
  });

  it('test_ca24b_4_duplo_envio_faz_um_post_so', async () => {
    const h = await abrir('/conversas');
    await abrirNova(h);
    await preencher(h, 'nova-jid', '5511900000009');
    await preencher(h, 'nova-destino', '1', 'change');
    const form = janela()!.querySelector('form')!;
    const cadastrar = botao(janela()!, 'Cadastrar')!;
    cadastrar.click();
    form.dispatchEvent(new Event('submit', { cancelable: true }));
    cadastrar.click();
    await bombear(h, 2);
    form.dispatchEvent(new Event('submit', { cancelable: true }));
    await bombear(h, 2);
    const posts = http.match((r) => r.method === 'POST');
    expect(posts.length).toBe(1);
    const emVoo = janela()!.querySelector<HTMLButtonElement>('button[type="submit"]')!;
    expect(emVoo.disabled).toBe(true);
    expect(texto(emVoo)).toBe('Cadastrando…');
    expect(emVoo.getAttribute('aria-busy')).toBe('true');
    // Erro da API: a janela fica, o erro aparece e dá para tentar de novo
    posts[0].flush({ detail: 'Jid recusado (sintético).' }, { status: 422, statusText: 'x' });
    await bombear(h, 2);
    expect(janela()).not.toBeNull();
    expect(texto(janela()!.querySelector('[role="alert"]'))).toContain('Jid recusado (sintético).');
    expect(botao(janela()!, 'Cadastrar')!.disabled).toBe(false);
  });

  it('test_ca24b_4_erros_ligados_aos_campos_por_aria_describedby', async () => {
    const h = await abrir('/conversas');
    await abrirNova(h);
    const jid = document.getElementById('nova-jid') as HTMLInputElement;
    expect(jid.getAttribute('aria-describedby')).toBe('nova-jid-dica');
    expect(jid.hasAttribute('aria-invalid')).toBe(false);
    await preencher(h, 'nova-jid', 'isso não é jid');
    expect(jid.getAttribute('aria-invalid')).toBe('true');
    const ids = jid.getAttribute('aria-describedby')!.split(/\s+/);
    expect(ids).toContain('nova-jid-erro');
    expect(texto(document.getElementById('nova-jid-erro'))).toContain('Jid inválido');
    for (const i of ids) expect(document.getElementById(i), i).not.toBeNull();
    // Só espaços continua inválido (como hoje); vazio pede o jid
    await preencher(h, 'nova-jid', '   ');
    expect(jid.getAttribute('aria-invalid')).toBe('true');
    expect(botao(janela()!, 'Cadastrar')!.disabled).toBe(true);
    await preencher(h, 'nova-jid', '');
    expect(texto(document.getElementById('nova-jid-erro'))).toBe('Informe o jid.');
    expect(botao(janela()!, 'Cadastrar')!.disabled).toBe(true);

    const destino = document.getElementById('nova-destino') as HTMLSelectElement;
    destino.dispatchEvent(new Event('blur'));
    await bombear(h, 2);
    expect(destino.getAttribute('aria-invalid')).toBe('true');
    expect(destino.getAttribute('aria-describedby')).toBe('nova-destino-erro');
    expect(texto(document.getElementById('nova-destino-erro'))).toBe('Escolha o destino.');
    // Nenhum POST com o formulário inválido
    janela()!.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    await bombear(h, 2);
    expect(escritas().length).toBe(0);
  });

  it('test_ca24b_4_foco_volta_ao_botao_ao_cancelar_e_ao_esc', async () => {
    const h = await abrir('/conversas');
    let d = await abrirNova(h);
    botao(d, 'Cancelar')!.click();
    await bombear(h);
    expect(janela()).toBeNull();
    expect(document.activeElement?.id).toBe('conversas-nova');
    d = await abrirNova(h);
    d.dispatchEvent(new Event('cancel', { cancelable: true }));
    await bombear(h);
    expect(janela()).toBeNull();
    expect(document.activeElement?.id).toBe('conversas-nova');
    expect(url()).toBe('/conversas');
    expect(escritas().length).toBe(0);
  });

  it('test_ca24b_4_duplo_clique_em_nova_conversa_abre_uma_janela_so', async () => {
    const h = await abrir('/conversas');
    const b = q<HTMLButtonElement>(h, '#conversas-nova')!;
    b.click();
    b.click();
    await bombear(h);
    expect(document.querySelectorAll('dialog[role="dialog"]').length).toBe(1);
    expect(document.querySelectorAll('#nova-jid').length).toBe(1);
  });
});

describe('CA24b.10 409 ao autorizar sem destino (lista)', () => {
  it('test_ca24b_10_lista_409_mostra_defina_o_destino', async () => {
    const h = await abrir('/conversas');
    // Spec 37 (D12): a conversa 2 não tem botão Autorizar; o 409 vem de uma com destino que o servidor recusa
    const b = autorizarDe(h, 3)!;
    b.focus();
    b.click();
    await bombear(h, 2);
    http
      .expectOne((r) => r.method === 'PUT' && r.url === '/api/conversas/3')
      .flush(
        { detail: 'Conversa sem destino: defina com PUT /api/conversas/3/destino' },
        { status: 409, statusText: 'Conflict' },
      );
    await bombear(h);
    const ultimo = avisos().at(-1)!;
    expect(ultimo.tipo).toBe('erro');
    expect(ultimo.mensagem).toBe('Defina o destino da conversa antes de autorizar.');
    expect(ultimo.mensagem).not.toContain('/api/');
    // Continua pendente e com o botão de volta, focado
    expect(autorizarDe(h, 3)!.disabled).toBe(false);
    expect(document.activeElement).toBe(autorizarDe(h, 3));
  });
});
