// Fase 2 da migração: tela de Agentes em duas colunas (lista + detalhe como rota filha).
// Spec 24a: design system (tabela, grade mestre-detalhe, chips, segmentado, cartão Mais ações e a
// Confirmacao). O jsdom não implementa showModal/close: substituídos no protótipo e
// restaurados no afterEach.
// Ataque: URLs inalteradas, seleção com aria-current e barra, busca, estado vazio/erro, editor de
// prompt (min-height, fonte mono, contador com emoji), guard de alterações não salvas (diálogo,
// cancelar, descartar, depois de salvar/criar/apagar, beforeunload, 401 do interceptor, dois
// cliques seguidos), menu ⋯ (Duplicar desabilitado sujo, Apagar com confirmação, 409), Avisos
// (tempos, máximo, fechar, roles, HTML como texto), cores de estado fora de botões e caixa alta.
import { ApplicationRef, Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Route, Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Agente, Conversa, Opcoes } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { routes } from '../app.routes';
import { alteracoesPendentesGuard } from '../shared/alteracoes-pendentes.guard';
import { Avisos, AvisosComponent } from '../shared/avisos';
import { AgenteEditorPage } from './agente-editor.page';

@Component({ template: 'fora' })
class Fora {}

const OPCOES: Opcoes = {
  modelos: [
    { id: 'claude-sonnet-5', nome: 'Claude Sonnet 5' },
    { id: 'claude-opus-5', nome: 'Claude Opus 5' },
  ],
  ferramentas: ['web_search', 'lembretes'],
  tipos_destino: ['AGENTE', 'SERVICO'],
};

function agente(extra: Partial<Agente> = {}): Agente {
  return {
    id: 3,
    nome: 'Vendas',
    system_prompt: 'Você vende.',
    modelo: 'claude-sonnet-5',
    ferramentas: ['lembretes'],
    ativo: true,
    criado_em: '2026-09-01T10:00:00',
    atualizado_em: '2026-09-01T10:00:00',
    ...extra,
  };
}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

const STATUS_PESSOAL = {
  evolution: { estado: 'open' },
  conversas: { total: 0, autorizadas: 0, pendentes: 0 },
  ultima_mensagem_em: null,
  perfil: 'PESSOAL',
};

let http: HttpTestingController;
// "Banco" do backend falso: só os GETs são servidos automaticamente; mutações o teste responde.
let banco: {
  agentes: Agente[] | { erro: number; detail: string };
  conversas: Record<number, Conversa[]>;
};

function configurar(): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  banco = {
    agentes: [agente(), agente({ id: 4, nome: 'Suporte', ativo: false })],
    conversas: {},
  };
  const pai = routes.find((r) => r.path === '' && r.children)!;
  const agentes = pai.children!.find((r) => r.path === 'agentes')!;
  TestBed.configureTestingModule({
    providers: [
      provideRouter(
        [
          { path: 'login', component: Fora },
          { path: 'conversas/:id', component: Fora },
          agentes as Route,
          { path: '', pathMatch: 'full', redirectTo: 'agentes' },
        ],
        withComponentInputBinding(),
      ),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

function servirGets(): void {
  for (const r of http.match((x) => x.method === 'GET')) {
    if (r.cancelled) continue;
    const url = r.request.url;
    if (!Array.isArray(banco.agentes) && banco.agentes.erro === 401) {
      r.flush({ detail: banco.agentes.detail }, { status: 401, statusText: 'Unauthorized' });
    } else if (url === '/api/opcoes') {
      r.flush(OPCOES);
    } else if (url === '/api/agentes') {
      const a = banco.agentes;
      if (Array.isArray(a)) r.flush(a);
      else r.flush({ detail: a.detail }, { status: a.erro, statusText: 'x' });
    } else {
      const m = /^\/api\/agentes\/(\d+)(\/conversas)?$/.exec(url);
      const lista = Array.isArray(banco.agentes) ? banco.agentes : [];
      const achado = m ? lista.find((x) => x.id === Number(m[1])) : undefined;
      if (m && m[2]) r.flush(banco.conversas[Number(m[1])] ?? []);
      else if (achado) r.flush(achado);
      else r.flush({ detail: 'Agente não encontrado' }, { status: 404, statusText: 'x' });
    }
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

async function abrir(url: string): Promise<RouterTestingHarness> {
  const h = await RouterTestingHarness.create();
  // A primeira navegação do arquivo carrega o componente lazy: num runner frio o import()
  // demora mais que as voltas fixas do bombear(). Espera a navegação terminar de fato
  let terminou = false;
  void TestBed.inject(Router)
    .navigateByUrl(url)
    .finally(() => (terminou = true));
  for (let i = 0; i < 200 && !terminou; i++) await bombear(h, 1);
  await bombear(h);
  return h;
}

function raiz(h: RouterTestingHarness): HTMLElement {
  return h.fixture.nativeElement as HTMLElement;
}

function url(): string {
  return TestBed.inject(Router).url;
}

function linkAgente(h: RouterTestingHarness, id: number): HTMLAnchorElement {
  const a = raiz(h).querySelector<HTMLAnchorElement>(
    `tbody tr[data-agente="${id}"] a[href="/agentes/${id}"]`,
  );
  if (!a) throw new Error(`link do agente ${id} não encontrado`);
  return a;
}

function campoNome(h: RouterTestingHarness): HTMLInputElement {
  return raiz(h).querySelector('#agente-nome') as HTMLInputElement;
}

function prompt(h: RouterTestingHarness): HTMLTextAreaElement {
  return raiz(h).querySelector('#agente-prompt') as HTMLTextAreaElement;
}

async function digitar(
  h: RouterTestingHarness,
  el: HTMLInputElement | HTMLTextAreaElement,
  valor: string,
): Promise<void> {
  el.value = valor;
  el.dispatchEvent(new Event('input'));
  await bombear(h, 2);
}

function botao(onde: ParentNode, rotulo: string): HTMLButtonElement | undefined {
  return Array.from(onde.querySelectorAll<HTMLButtonElement>('button')).find(
    (b) => b.textContent?.replace(/\s+/g, ' ').trim() === rotulo,
  );
}

function tabelaAgentes(h: RouterTestingHarness): HTMLElement | null {
  return raiz(h).querySelector('.agentes__lista table');
}

function dialogos(): HTMLElement[] {
  return Array.from(document.querySelectorAll<HTMLElement>('[role="alertdialog"]'));
}

async function responderDialogo(h: RouterTestingHarness, rotulo: string): Promise<void> {
  const d = dialogos();
  expect(d.length).toBeGreaterThan(0);
  const b = botao(d.at(-1)!, rotulo);
  if (!b) throw new Error(`botão ${rotulo} não está no diálogo`);
  b.click();
  await bombear(h);
}

// Spec 24a: sem menu; as ações são os botões do cartão "Mais ações".
async function abrirMenu(h: RouterTestingHarness): Promise<HTMLButtonElement[]> {
  const titulo = raiz(h).querySelector('#agente-titulo-mais');
  if (!titulo) throw new Error('cartão Mais ações não encontrado');
  await bombear(h, 1);
  return Array.from(titulo.closest('section')!.querySelectorAll<HTMLButtonElement>('button'));
}

function item(itens: HTMLButtonElement[], rotulo: string): HTMLButtonElement {
  const i = itens.find((x) => x.textContent?.includes(rotulo));
  if (!i) throw new Error(`botão ${rotulo} não está em Mais ações`);
  return i;
}

function beforeUnloadBloqueado(): boolean {
  const ev = new Event('beforeunload', { cancelable: true });
  window.dispatchEvent(ev);
  return ev.defaultPrevented;
}

function limparOverlays(): void {
  document.querySelectorAll('.cdk-overlay-container').forEach((c) => (c.innerHTML = ''));
  document.querySelectorAll('app-dialogo-confirmacao').forEach((d) => d.remove());
}

let originalShowModal: PropertyDescriptor | undefined;
let originalClose: PropertyDescriptor | undefined;

function substituirDialogo(): void {
  originalShowModal = Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'showModal');
  originalClose = Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'close');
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
}

function restaurarDialogo(): void {
  const proto = HTMLDialogElement.prototype as unknown as Record<string, unknown>;
  if (originalShowModal) Object.defineProperty(HTMLDialogElement.prototype, 'showModal', originalShowModal);
  else delete proto['showModal'];
  if (originalClose) Object.defineProperty(HTMLDialogElement.prototype, 'close', originalClose);
  else delete proto['close'];
}

beforeEach(() => {
  substituirDialogo();
  configurar();
});

afterEach(() => {
  limparOverlays();
  restaurarDialogo();
  localStorage.clear();
});

// -------------------------------------------------------------------------------------------
describe('Fase 2: rotas em duas colunas com URLs inalteradas', () => {
  it('/agentes tem novo e :id como filhas, ambas com o guard de alterações pendentes', () => {
    const pai = routes.find((r) => r.path === '' && r.children)!;
    const agentes = pai.children!.find((r) => r.path === 'agentes')!;
    expect(agentes.loadComponent).toBeDefined();
    const filhos = agentes.children ?? [];
    for (const caminho of ['novo', ':id']) {
      const f = filhos.find((r) => r.path === caminho);
      expect(f, caminho).toBeDefined();
      expect(f!.canDeactivate).toContain(alteracoesPendentesGuard);
      expect(f!.loadComponent).toBeDefined();
    }
    // "novo" antes de ":id", senão /agentes/novo cairia no editor com id "novo".
    expect(filhos.findIndex((r) => r.path === 'novo')).toBeLessThan(
      filhos.findIndex((r) => r.path === ':id'),
    );
    // Nada de rota plana antiga concorrendo com as filhas.
    expect(pai.children!.some((r) => r.path?.startsWith('agentes/'))).toBe(false);
  });

  it('/agentes/3 mostra a lista à esquerda e o editor à direita na mesma página', async () => {
    const h = await abrir('/agentes/3');
    expect(url()).toBe('/agentes/3');
    const lista = tabelaAgentes(h);
    expect(lista?.textContent).toContain('Vendas');
    expect(lista?.textContent).toContain('Suporte');
    expect(campoNome(h).value).toBe('Vendas');
    // Spec 24a: grade mestre-detalhe com o detalhe aberto
    const grade = raiz(h).querySelector('.otz-grade.agentes__grade');
    expect(grade?.classList).toContain('agentes__grade--com-detalhe');
    expect(grade?.classList).not.toContain('agentes__grade--so-lista');
    // Nenhuma mensagem de "escolha um agente" quando o detalhe está aberto
    expect(raiz(h).textContent).not.toContain('Escolha um agente na lista');
    http.verify();
  });

  it('/agentes/novo abre o editor vazio sem pedir /api/agentes/novo', async () => {
    const h = await abrir('/agentes/novo');
    expect(url()).toBe('/agentes/novo');
    expect(campoNome(h).value).toBe('');
    http.expectNone('/api/agentes/novo');
    expect(raiz(h).querySelector('#agente-duplicar')).toBeNull();
    expect(raiz(h).querySelector('#agente-apagar')).toBeNull();
  });

  it('/agentes sem detalhe pede para escolher um agente', async () => {
    const h = await abrir('/agentes');
    expect(raiz(h).textContent).toContain('Escolha um agente na lista');
    expect(raiz(h).querySelector('#agente-nome')).toBeNull();
  });

  it('clicar num agente da lista navega para /agentes/:id sem recarregar a lista', async () => {
    const h = await abrir('/agentes');
    linkAgente(h, 4).click();
    await bombear(h);
    expect(url()).toBe('/agentes/4');
    expect(campoNome(h).value).toBe('Suporte');
    http.expectNone('/api/agentes');
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 2: lista de agentes', () => {
  it('selecionado tem aria-current="page" e a marca de atual; os outros não', async () => {
    const h = await abrir('/agentes/4');
    const sel = linkAgente(h, 4);
    const outro = linkAgente(h, 3);
    expect(sel.getAttribute('aria-current')).toBe('page');
    expect(sel.classList).toContain('agentes__nome--atual');
    expect(outro.getAttribute('aria-current')).toBeNull();
    expect(outro.classList).not.toContain('agentes__nome--atual');
  });

  it('trocar de agente move a seleção', async () => {
    const h = await abrir('/agentes/3');
    linkAgente(h, 4).click();
    await bombear(h);
    expect(linkAgente(h, 4).getAttribute('aria-current')).toBe('page');
    expect(linkAgente(h, 3).getAttribute('aria-current')).toBeNull();
  });

  it('em /agentes/novo nenhum item fica selecionado', async () => {
    const h = await abrir('/agentes/novo');
    expect(raiz(h).querySelectorAll('tbody [aria-current]').length).toBe(0);
  });

  it('busca filtra sem diferenciar maiúsculas, ignora espaços nas pontas e aceita acento/emoji', async () => {
    banco.agentes = [
      agente({ id: 1, nome: 'Vendas' }),
      agente({ id: 2, nome: 'Árabe مرحبا 🎉' }),
      agente({ id: 5, nome: 'Suporte (N2) [teste]' }),
    ];
    const h = await abrir('/agentes');
    const busca = raiz(h).querySelector('input[type="search"]') as HTMLInputElement;
    expect(busca).not.toBeNull();
    const nomes = () =>
      Array.from(raiz(h).querySelectorAll('tbody tr[data-agente]')).map((l) =>
        l.textContent?.trim(),
      );

    await digitar(h, busca, '  vEN  ');
    expect(nomes().length).toBe(1);
    expect(nomes()[0]).toContain('Vendas');

    await digitar(h, busca, 'ÁRABE');
    expect(nomes().length).toBe(1);
    await digitar(h, busca, '🎉');
    expect(nomes().length).toBe(1);
    // Caracteres de regex não quebram a busca
    await digitar(h, busca, '(n2) [');
    expect(nomes().length).toBe(1);
  });

  it('busca sem resultado diz o que fazer e a caixa não some', async () => {
    const h = await abrir('/agentes');
    const busca = raiz(h).querySelector('input[type="search"]') as HTMLInputElement;
    await digitar(h, busca, '  zzz  ');
    const t = raiz(h).textContent!.replace(/\s+/g, ' ');
    expect(t).toContain('Nenhum agente com "zzz" no nome');
    expect(t).toContain('Apague a busca');
    expect(raiz(h).querySelector('.otz-estado')?.textContent).toContain('Nenhum agente encontrado');
    expect(raiz(h).querySelector('input[type="search"]')).not.toBeNull();
    // Busca sem resultado não é "sem agentes"
    expect(t).not.toContain('Nenhum agente ainda');
  });

  it('busca com texto que é HTML aparece como texto', async () => {
    const h = await abrir('/agentes');
    const busca = raiz(h).querySelector('input[type="search"]') as HTMLInputElement;
    await digitar(h, busca, '<img src=x onerror=alert(1)>');
    // Só a ilustração do estado (decorativa, alt vazio); o termo não vira elemento.
    expect(raiz(h).querySelector('img:not(.otz-estado__ilustracao)')).toBeNull();
    for (const img of Array.from(raiz(h).querySelectorAll('img'))) {
      expect(img.getAttribute('alt')).toBe('');
    }
    expect(raiz(h).textContent).toContain('<img src=x onerror=alert(1)>');
  });

  it('estado vazio: uma frase e o botão que leva a /agentes/novo', async () => {
    banco.agentes = [];
    const h = await abrir('/agentes');
    const t = raiz(h).textContent!;
    expect(t).toContain('Nenhum agente ainda');
    expect(t).toContain('Crie o primeiro agente para atender uma conversa.');
    const links = Array.from(raiz(h).querySelectorAll<HTMLAnchorElement>('a')).filter((a) =>
      a.textContent?.includes('Novo agente'),
    );
    // O do cabeçalho e o do estado vazio
    expect(links.length).toBeGreaterThanOrEqual(2);
    links.at(-1)!.click();
    await bombear(h);
    expect(url()).toBe('/agentes/novo');
    expect(campoNome(h)).not.toBeNull();
    // Spec 24a: o vazio fica no cartão da lista; a coluna de detalhe é do editor
    expect(raiz(h).querySelector('.agentes__detalhe')?.textContent).not.toContain(
      'Crie o primeiro agente para atender',
    );
    expect(raiz(h).querySelector('.agentes__grade')?.classList).toContain(
      'agentes__grade--com-detalhe',
    );
  });

  it('erro da API: mensagem com role=alert, sem estado vazio, e Tentar de novo recarrega', async () => {
    banco.agentes = { erro: 500, detail: 'banco travado' };
    const h = await abrir('/agentes');
    const alerta = raiz(h).querySelector('[role="alert"]');
    expect(alerta?.textContent).toContain('banco travado');
    expect(raiz(h).textContent).not.toContain('Nenhum agente ainda');
    banco.agentes = [agente()];
    botao(raiz(h), 'Tentar de novo')!.click();
    await bombear(h);
    expect(raiz(h).querySelector('[role="alert"]')).toBeNull();
    expect(tabelaAgentes(h)?.textContent).toContain('Vendas');
  });

  it('erro sem detail (status 0) ainda mostra uma mensagem legível', async () => {
    const h = await RouterTestingHarness.create();
    void TestBed.inject(Router).navigateByUrl('/agentes');
    for (let i = 0; i < 4; i++) {
      h.detectChanges();
      for (const r of http.match((x) => x.url === '/api/agentes')) {
        r.error(new ProgressEvent('error'), { status: 0, statusText: '' });
      }
      for (const r of http.match((x) => x.url === '/api/opcoes')) r.flush(OPCOES);
      // Spec 10: o soPessoalGuard espera o /api/status; a instalação é a PESSOAL.
      for (const r of http.match((x) => x.url === '/api/status')) r.flush(STATUS_PESSOAL);
      await new Promise((r) => setTimeout(r, 0));
    }
    h.detectChanges();
    const alerta = raiz(h).querySelector('[role="alert"]');
    expect(alerta?.textContent?.trim().length).toBeGreaterThan(5);
    expect(alerta?.textContent).not.toMatch(/undefined|null|\[object/);
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 2: editor', () => {
  it('textarea do prompt é editor: classe agente__prompt (altura mínima em rem; D9, sem fonte mono)', async () => {
    const h = await abrir('/agentes/3');
    const ta = prompt(h);
    expect(ta.tagName).toBe('TEXTAREA');
    expect(ta.classList).toContain('agente__prompt');
    expect(ta.classList).not.toContain('literal');
    expect(ta.getAttribute('spellcheck')).toBe('false');
    expect(ta.value).toBe('Você vende.');
  });

  it('contador do prompt conta code points (emoji vale 1) e usa singular/plural', async () => {
    const h = await abrir('/agentes/novo');
    // Spec 24a: o contador é a tag do cabeçalho do cartão Instruções
    const contador = () =>
      (
        raiz(h).querySelector('#agente-prompt')!.closest('section')!.querySelector(
          '.otz-secao__contadores',
        )!.textContent ?? ''
      )
        .replace(/\s+/g, ' ')
        .trim();
    expect(contador()).toContain('0 caracteres');
    await digitar(h, prompt(h), '👋');
    expect(contador()).toContain('1 caractere');
    expect(contador()).not.toContain('1 caracteres');
    await digitar(h, prompt(h), 'مرحبا 🎉 é');
    expect(contador()).toContain('9 caracteres');
    await digitar(h, prompt(h), 'x'.repeat(1234));
    expect(contador()).toContain('1.234 caracteres');
  });

  it('nome x/100 conta code points depois do strip, como o backend', async () => {
    const h = await abrir('/agentes/novo');
    const contador = () =>
      raiz(h).querySelector('label[for="agente-nome"]')!.parentElement!.querySelector(
        '[aria-live="polite"]',
      )!.textContent!.replace(/\s+/g, '');
    expect(contador()).toBe('0/100');
    await digitar(h, campoNome(h), '  Olá 👋  ');
    expect(contador()).toBe('5/100');
    // 100 emojis = 200 unidades UTF-16, mas 100 caracteres: válido
    await digitar(h, campoNome(h), '🎉'.repeat(100));
    expect(contador()).toBe('100/100');
    expect(raiz(h).textContent).not.toContain('Use no máximo');
    await digitar(h, campoNome(h), 'a'.repeat(101));
    expect(contador()).toBe('101/100');
    expect(raiz(h).textContent).toContain('Use no máximo 100 caracteres.');
    expect(botao(raiz(h), 'Salvar')!.disabled).toBe(false); // Spec 37 (D1)
  });

  it('nome só com espaços mostra "Informe o nome." e não habilita Salvar', async () => {
    const h = await abrir('/agentes/novo');
    await digitar(h, campoNome(h), '   ');
    await digitar(h, prompt(h), 'p');
    expect(raiz(h).textContent).toContain('Informe o nome.');
    expect(botao(raiz(h), 'Salvar')!.disabled).toBe(false); // Spec 37 (D1)
  });

  it('prompt enorme com \\x00 e RTL vai no corpo do POST sem alteração', async () => {
    const h = await abrir('/agentes/novo');
    const texto = 'مرحبا\x00' + 'ç'.repeat(50_000);
    await digitar(h, campoNome(h), 'Grande');
    await digitar(h, prompt(h), texto);
    botao(raiz(h), 'Salvar')!.click();
    await bombear(h, 2);
    const req = http.expectOne((r) => r.method === 'POST' && r.url === '/api/agentes');
    expect(req.request.body.system_prompt).toBe(texto);
    req.flush(agente({ id: 9, nome: 'Grande', system_prompt: texto }));
    await bombear(h);
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 2: guard de alterações não salvas', () => {
  it('sem alteração, trocar de agente não pergunta', async () => {
    const h = await abrir('/agentes/3');
    linkAgente(h, 4).click();
    await bombear(h);
    expect(dialogos().length).toBe(0);
    expect(url()).toBe('/agentes/4');
  });

  it('agente sujo: trocar pergunta; "Continuar editando" cancela e mantém o texto', async () => {
    const h = await abrir('/agentes/3');
    await digitar(h, campoNome(h), 'Vendas editado');
    linkAgente(h, 4).click();
    await bombear(h);
    expect(dialogos().length).toBe(1);
    expect(dialogos()[0].textContent).toContain('Descartar alterações?');
    expect(url()).toBe('/agentes/3');
    await responderDialogo(h, 'Continuar editando');
    expect(dialogos().length).toBe(0);
    expect(url()).toBe('/agentes/3');
    expect(campoNome(h).value).toBe('Vendas editado');
    http.expectNone('/api/agentes/4');
    // A seleção na lista continua no agente que está sendo editado
    expect(linkAgente(h, 3).getAttribute('aria-current')).toBe('page');
  });

  it('agente sujo: "Descartar e sair" navega e o outro agente carrega', async () => {
    const h = await abrir('/agentes/3');
    await digitar(h, prompt(h), 'mudou');
    linkAgente(h, 4).click();
    await bombear(h);
    await responderDialogo(h, 'Descartar e sair');
    expect(url()).toBe('/agentes/4');
    expect(campoNome(h).value).toBe('Suporte');
    expect(prompt(h).value).toBe('Você vende.');
    // Chegou limpo: sair de novo não pergunta
    linkAgente(h, 3).click();
    await bombear(h);
    expect(dialogos().length).toBe(0);
    expect(url()).toBe('/agentes/3');
  });

  it('só marcar uma ferramenta já conta como alteração', async () => {
    const h = await abrir('/agentes/3');
    const caixa = raiz(h).querySelector<HTMLElement>('button.otz-chip-filtro[data-ferramenta]');
    expect(caixa).not.toBeNull();
    caixa!.click();
    await bombear(h, 2);
    linkAgente(h, 4).click();
    await bombear(h);
    expect(dialogos().length).toBe(1);
    await responderDialogo(h, 'Continuar editando');
  });

  it('Esc no diálogo conta como continuar editando', async () => {
    const h = await abrir('/agentes/3');
    await digitar(h, campoNome(h), 'X');
    linkAgente(h, 4).click();
    await bombear(h);
    // Esc no <dialog> nativo dispara o evento cancel (o jsdom não faz isso sozinho).
    const d = dialogos()[0];
    d.dispatchEvent(new Event('cancel', { cancelable: true }));
    await bombear(h);
    expect(url()).toBe('/agentes/3');
    expect(campoNome(h).value).toBe('X');
  });

  it('dois cliques seguidos em agentes diferentes com o form sujo abrem só um diálogo', async () => {
    banco.agentes = [agente(), agente({ id: 4, nome: 'Suporte' }), agente({ id: 5, nome: 'RH' })];
    const h = await abrir('/agentes/3');
    await digitar(h, campoNome(h), 'sujo');
    linkAgente(h, 4).click();
    await bombear(h, 2);
    linkAgente(h, 5).click();
    await bombear(h);
    expect(dialogos().length).toBe(1);
  });

  it('depois de salvar, trocar de agente não pergunta', async () => {
    const h = await abrir('/agentes/3');
    await digitar(h, campoNome(h), 'Vendas 2');
    botao(raiz(h), 'Salvar')!.click();
    await bombear(h, 2);
    http
      .expectOne((r) => r.method === 'PUT' && r.url === '/api/agentes/3')
      .flush(agente({ nome: 'Vendas 2' }));
    await bombear(h);
    expect(TestBed.inject(Avisos).lista().at(-1)?.mensagem).toBe('Agente salvo.');
    expect(beforeUnloadBloqueado()).toBe(false);
    linkAgente(h, 4).click();
    await bombear(h);
    expect(dialogos().length).toBe(0);
    expect(url()).toBe('/agentes/4');
  });

  it('erro ao salvar mantém o form sujo: sair ainda pergunta', async () => {
    const h = await abrir('/agentes/3');
    await digitar(h, campoNome(h), 'Vendas 2');
    botao(raiz(h), 'Salvar')!.click();
    await bombear(h, 2);
    http
      .expectOne((r) => r.method === 'PUT')
      .flush({ detail: 'Já existe um agente com esse nome' }, { status: 409, statusText: 'x' });
    await bombear(h);
    expect(TestBed.inject(Avisos).lista().at(-1)?.mensagem).toBe(
      'Já existe um agente com esse nome',
    );
    linkAgente(h, 4).click();
    await bombear(h);
    expect(dialogos().length).toBe(1);
    await responderDialogo(h, 'Continuar editando');
  });

  it('criar em /agentes/novo vai para /agentes/:id sem perguntar e a lista ganha o item', async () => {
    const h = await abrir('/agentes/novo');
    await digitar(h, campoNome(h), 'Novo 🎉');
    await digitar(h, prompt(h), 'p');
    botao(raiz(h), 'Salvar')!.click();
    await bombear(h, 2);
    const novo = agente({ id: 9, nome: 'Novo 🎉', system_prompt: 'p' });
    http.expectOne((r) => r.method === 'POST' && r.url === '/api/agentes').flush(novo);
    (banco.agentes as Agente[]).push(novo);
    await bombear(h);
    expect(dialogos().length).toBe(0);
    expect(url()).toBe('/agentes/9');
    expect(linkAgente(h, 9).getAttribute('aria-current')).toBe('page');
    expect(campoNome(h).value).toBe('Novo 🎉');
  });

  it('"Descartar alterações" no cabeçalho limpa o form e sair não pergunta', async () => {
    const h = await abrir('/agentes/3');
    await digitar(h, campoNome(h), 'mexido');
    botao(raiz(h), 'Descartar alterações')!.click();
    await bombear(h, 2);
    expect(campoNome(h).value).toBe('Vendas');
    linkAgente(h, 4).click();
    await bombear(h);
    expect(dialogos().length).toBe(0);
    expect(url()).toBe('/agentes/4');
  });

  it('beforeunload só bloqueia quando sujo', async () => {
    const h = await abrir('/agentes/3');
    expect(beforeUnloadBloqueado()).toBe(false);
    await digitar(h, campoNome(h), 'sujo');
    expect(beforeUnloadBloqueado()).toBe(true);
    botao(raiz(h), 'Descartar alterações')!.click();
    await bombear(h, 2);
    expect(beforeUnloadBloqueado()).toBe(false);
  });

  it('beforeunload é removido quando o editor é destruído (mesmo sujo)', async () => {
    const f = TestBed.createComponent(AgenteEditorPage);
    f.componentRef.setInput('id', '3');
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
    servirGets();
    f.detectChanges();
    servirGets();
    f.detectChanges();
    const c = f.componentInstance as Qualquer;
    c.form.controls.nome.setValue('sujo');
    c.form.markAsDirty();
    expect(beforeUnloadBloqueado()).toBe(true);
    f.destroy();
    expect(beforeUnloadBloqueado()).toBe(false);
  });

  it('beforeunload some ao sair do editor pela rota', async () => {
    const h = await abrir('/agentes/3');
    await digitar(h, campoNome(h), 'sujo');
    void TestBed.inject(Router).navigateByUrl('/agentes');
    await bombear(h);
    await responderDialogo(h, 'Descartar e sair');
    expect(url()).toBe('/agentes');
    expect(beforeUnloadBloqueado()).toBe(false);
  });

  it('401 do interceptor com o form sujo vai para /login sem ficar preso no diálogo', async () => {
    const h = await abrir('/agentes/3');
    await digitar(h, campoNome(h), 'Vendas 2');
    botao(raiz(h), 'Salvar')!.click();
    await bombear(h, 2);
    http
      .expectOne((r) => r.method === 'PUT')
      .flush({ detail: 'Token inválido' }, { status: 401, statusText: 'Unauthorized' });
    await bombear(h);
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(dialogos().length).toBe(0);
    expect(url()).toBe('/login?motivo=sessao&volta=%2Fagentes%2F3');
  });

  it('401 ao carregar outro agente (form limpo) vai para /login direto', async () => {
    const h = await abrir('/agentes/3');
    // Troca o comportamento do backend: toda requisição passa a dar 401
    banco.agentes = { erro: 401, detail: 'expirou' };
    linkAgente(h, 4).click();
    await bombear(h);
    expect(url()).toBe('/login?motivo=sessao&volta=%2Fagentes%2F4');
    expect(dialogos().length).toBe(0);
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 2: Mais ações (spec 24a: cartão com botões no lugar do menu ⋯)', () => {
  it('Duplicar desabilitado quando sujo, com a explicação; clicar não chama a API', async () => {
    const h = await abrir('/agentes/3');
    await digitar(h, campoNome(h), 'sujo');
    const itens = await abrirMenu(h);
    const dup = item(itens, 'Duplicar');
    expect(dup.disabled).toBe(true);
    expect(dup.getAttribute('aria-describedby')).toBe('agente-duplicar-apoio');
    expect(raiz(h).querySelector('#agente-duplicar-apoio')?.textContent).toContain(
      'Salve as alterações antes de duplicar.',
    );
    dup.click();
    await bombear(h, 2);
    http.expectNone('/api/agentes/3/duplicar');
  });

  it('Duplicar habilitado quando limpo leva à cópia', async () => {
    const h = await abrir('/agentes/3');
    const itens = await abrirMenu(h);
    const dup = item(itens, 'Duplicar');
    expect(dup.disabled).toBe(false);
    dup.click();
    await bombear(h, 2);
    const copia = agente({ id: 11, nome: 'Vendas (cópia)' });
    http.expectOne('/api/agentes/3/duplicar').flush(copia);
    (banco.agentes as Agente[]).push(copia);
    await bombear(h);
    expect(url()).toBe('/agentes/11');
    expect(TestBed.inject(Avisos).lista().at(-1)?.mensagem).toBe('Cópia criada: Vendas (cópia)');
  });

  it('Apagar pede confirmação; Cancelar não chama a API', async () => {
    const h = await abrir('/agentes/3');
    item(await abrirMenu(h), 'Apagar').click();
    await bombear(h);
    expect(dialogos().length).toBe(1);
    expect(dialogos()[0].textContent).toContain('Apagar o agente "Vendas"?');
    await responderDialogo(h, 'Cancelar');
    http.expectNone((r) => r.method === 'DELETE');
    expect(url()).toBe('/agentes/3');
    expect(dialogos().length).toBe(0);
  });

  it('Apagar confirmado com form sujo: DELETE, volta para /agentes sem perguntar de novo', async () => {
    const h = await abrir('/agentes/3');
    await digitar(h, campoNome(h), 'sujo');
    item(await abrirMenu(h), 'Apagar').click();
    await bombear(h);
    await responderDialogo(h, 'Apagar');
    http.expectOne((r) => r.method === 'DELETE' && r.url === '/api/agentes/3').flush(null);
    banco.agentes = (banco.agentes as Agente[]).filter((a) => a.id !== 3);
    await bombear(h);
    expect(dialogos().length).toBe(0);
    expect(url()).toBe('/agentes');
    expect(tabelaAgentes(h)?.textContent).not.toContain('Vendas');
    expect(TestBed.inject(Avisos).lista().at(-1)?.mensagem).toBe('Agente apagado.');
  });

  it('409 ao apagar vira aviso de erro com o detail e a tela não trava', async () => {
    const h = await abrir('/agentes/3');
    item(await abrirMenu(h), 'Apagar').click();
    await bombear(h);
    await responderDialogo(h, 'Apagar');
    const detail = "Ainda é destino de: ['5511999990000-1600000000@g.us']. Mude o destino delas antes.";
    http
      .expectOne((r) => r.method === 'DELETE')
      .flush({ detail }, { status: 409, statusText: 'Conflict' });
    await bombear(h);
    const ultimo = TestBed.inject(Avisos).lista().at(-1);
    expect(ultimo?.tipo).toBe('erro');
    expect(ultimo?.mensagem).toBe(detail);
    expect(url()).toBe('/agentes/3');
    expect(linkAgente(h, 3)).toBeDefined();
    // O Apagar volta a ficar habilitado (não ficou ocupado)
    expect(item(await abrirMenu(h), 'Apagar').disabled).toBe(false);
  });

  it('Apagar e Salvar nunca usam as cores de estado (live/halt)', async () => {
    const h = await abrir('/agentes/3');
    await digitar(h, campoNome(h), 'sujo');
    const estado = /(^|[\s:])(bg|text|border|ring|fill|stroke|outline|before:bg)-(live|halt)\b/;
    const salvar = botao(raiz(h), 'Salvar')!;
    for (const el of [salvar, ...Array.from(salvar.querySelectorAll('*'))]) {
      expect(el.getAttribute('class') ?? '').not.toMatch(estado);
    }
    const itens = await abrirMenu(h);
    const apagar = item(itens, 'Apagar');
    for (const el of [apagar, ...Array.from(apagar.querySelectorAll('*'))]) {
      expect(el.getAttribute('class') ?? '').not.toMatch(estado);
    }
    // Nem variante "destructive" (que no spartan pinta de vermelho)
    expect(apagar.getAttribute('data-variant')).not.toBe('destructive');
    apagar.click();
    await bombear(h);
    const confirmar = botao(dialogos()[0], 'Apagar')!;
    for (const el of [confirmar, ...Array.from(confirmar.querySelectorAll('*'))]) {
      expect(el.getAttribute('class') ?? '').not.toMatch(estado);
    }
    // Nenhum botão/link da página usa live/halt
    for (const b of Array.from(
      document.querySelectorAll<HTMLElement>('button, a[hlmBtn], [data-slot="dropdown-menu-item"]'),
    )) {
      expect(b.getAttribute('class') ?? '', b.textContent ?? '').not.toMatch(estado);
    }
    await responderDialogo(h, 'Cancelar');
  });

  it('nenhum texto em caixa alta e nenhuma classe uppercase (lista, editor, menu e diálogo)', async () => {
    const h = await abrir('/agentes/3');
    await digitar(h, campoNome(h), 'sujo');
    item(await abrirMenu(h), 'Apagar').click();
    await bombear(h);
    const todos = [
      ...Array.from(raiz(h).querySelectorAll<HTMLElement>('*')),
      ...Array.from(document.querySelectorAll<HTMLElement>('app-dialogo-confirmacao *')),
    ];
    for (const el of todos) {
      expect(el.getAttribute('class') ?? '').not.toMatch(/\buppercase\b/);
    }
    const rotulos = Array.from(
      document.querySelectorAll<HTMLElement>('button, label, legend, h1, h2, h3, a, th'),
    )
      .map((e) => (e.textContent ?? '').trim())
      .filter((t) => /[A-Za-zÀ-ú]{3,}/.test(t));
    for (const t of rotulos) {
      expect(t === t.toUpperCase(), t).toBe(false);
    }
    await responderDialogo(h, 'Cancelar');
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 2: Avisos', () => {
  afterEach(() => vi.useRealTimers());

  // Spec 33: o erro não some sozinho (fica até "Fechar aviso"); só o sucesso some em 3 s.
  it('sucesso some em 3s e erro fica até fechar', () => {
    vi.useFakeTimers();
    const a = TestBed.inject(Avisos);
    a.sucesso('ok');
    a.erro(new Error('x'), 'falhou');
    expect(a.lista().length).toBe(2);
    vi.advanceTimersByTime(2999);
    expect(a.lista().map((x) => x.tipo)).toEqual(['sucesso', 'erro']);
    vi.advanceTimersByTime(1);
    expect(a.lista().map((x) => x.tipo)).toEqual(['erro']);
    vi.advanceTimersByTime(8000 - 3000 - 1);
    expect(a.lista().length).toBe(1);
    vi.advanceTimersByTime(1);
    expect(a.lista().length).toBe(1);
    vi.advanceTimersByTime(600_000);
    expect(a.lista().length).toBe(1);
    a.fechar(a.lista()[0].id);
    expect(a.lista().length).toBe(0);
  });

  it('no máximo 3 na tela: o mais antigo sai primeiro', () => {
    vi.useFakeTimers();
    const a = TestBed.inject(Avisos);
    for (const m of ['1', '2', '3', '4', '5']) a.sucesso(m);
    expect(a.lista().map((x) => x.mensagem)).toEqual(['3', '4', '5']);
    // Os timers dos que já saíram não derrubam os que ficaram
    vi.advanceTimersByTime(2999);
    expect(a.lista().length).toBe(3);
  });

  it('ids são únicos e fechar(id) tira só aquele; id inexistente não faz nada', () => {
    vi.useFakeTimers();
    const a = TestBed.inject(Avisos);
    a.sucesso('a');
    a.sucesso('b');
    a.sucesso('c');
    const ids = a.lista().map((x) => x.id);
    expect(new Set(ids).size).toBe(3);
    a.fechar(ids[1]);
    expect(a.lista().map((x) => x.mensagem)).toEqual(['a', 'c']);
    a.fechar(99999);
    a.fechar(ids[1]);
    expect(a.lista().map((x) => x.mensagem)).toEqual(['a', 'c']);
    vi.advanceTimersByTime(3000);
    expect(a.lista().length).toBe(0);
  });

  it('erro sem detail usa a mensagem padrão (nada de "undefined" ou [object Object])', () => {
    const a = TestBed.inject(Avisos);
    a.erro(new HttpErrorResponse({ status: 500, error: null }), 'Não foi possível salvar o agente.');
    a.erro(new HttpErrorResponse({ status: 500, error: { detail: { x: 1 } } }), 'padrão');
    a.erro(undefined);
    for (const x of a.lista()) {
      expect(x.mensagem.trim().length).toBeGreaterThan(0);
      expect(x.mensagem).not.toMatch(/undefined|\[object Object\]/);
    }
  });

  function renderizar(): ComponentFixture<AvisosComponent> {
    const f = TestBed.createComponent(AvisosComponent);
    f.detectChanges();
    return f;
  }

  it('sucesso fica em role=status e erro em role=alert', () => {
    const a = TestBed.inject(Avisos);
    const f = renderizar();
    a.sucesso('Agente salvo.');
    a.erro(new HttpErrorResponse({ status: 409, error: { detail: 'conflito' } }));
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const status = el.querySelector('[role="status"]')!;
    const alerta = el.querySelector('[role="alert"]')!;
    expect(status.getAttribute('aria-live')).toBe('polite');
    expect(status.textContent).toContain('Agente salvo.');
    expect(status.textContent).not.toContain('conflito');
    expect(alerta.textContent).toContain('conflito');
    expect(alerta.textContent).not.toContain('Agente salvo.');
  });

  it('detail com HTML aparece como texto, sem virar elemento', () => {
    const a = TestBed.inject(Avisos);
    const f = renderizar();
    const detail = '<img src=x onerror="window.__xss=1"><b>negrito</b> مرحبا 🎉 \x00';
    a.erro(new HttpErrorResponse({ status: 409, error: { detail } }));
    f.detectChanges();
    const alerta = (f.nativeElement as HTMLElement).querySelector('[role="alert"]')!;
    expect(alerta.querySelector('img')).toBeNull();
    expect(alerta.querySelector('b')).toBeNull();
    expect(alerta.textContent).toContain('<b>negrito</b>');
    expect((window as Qualquer).__xss).toBeUndefined();
  });

  it('botão "Fechar aviso" tira o aviso da tela', () => {
    const a = TestBed.inject(Avisos);
    const f = renderizar();
    a.sucesso('um');
    a.sucesso('dois');
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const fechar = el.querySelectorAll<HTMLButtonElement>('button[aria-label="Fechar aviso"]');
    expect(fechar.length).toBe(2);
    fechar[0].click();
    f.detectChanges();
    expect(a.lista().map((x) => x.mensagem)).toEqual(['dois']);
    expect(el.textContent).not.toContain('um');
  });

  // Spec 33: os avisos usam o design system (otz-mensagem--sucesso / --erro), com ícone próprio de cada tipo
  it('aviso de sucesso e de erro usam a variante certa do design system, sem classe de estado antiga', () => {
    const a = TestBed.inject(Avisos);
    const f = renderizar();
    a.sucesso('ok');
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('[role="status"] .otz-mensagem--sucesso .pi-check-circle')).not.toBeNull();
    expect(el.querySelector('[role="status"] .otz-mensagem--erro, [role="status"] .bg-live, [role="status"] .bg-halt')).toBeNull();
    a.erro(new Error('x'), 'falhou');
    f.detectChanges();
    expect(el.querySelector('[role="alert"] .otz-mensagem--erro .pi-times-circle')).not.toBeNull();
    expect(el.querySelector('[role="alert"] .bg-halt')).toBeNull();
    const fechar = el.querySelector('[role="alert"] button')!;
    expect(fechar.getAttribute('class') ?? '').not.toMatch(/-(live|halt)\b/);
  });
});
