import { provideMarkdown } from 'ngx-markdown';
import { TestBed, ComponentFixture } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter, withComponentInputBinding, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Avisos } from '../shared/avisos';
import { Agente, Conversa, Opcoes, Servico } from '../core/api';
import { EuService } from '../core/eu.service';
import { ConversasService } from './conversas.service';
import { ConversasListaPage } from './conversas-lista.page';
import { ConversaPage } from './conversa.page';

const GRUPO = '5511999990000-1600000000@g.us';
const PESSOA = '5511999990000@s.whatsapp.net';
// Rotas por conversa.id: o jid (com @ e hífen) não entra mais na URL.
const IDS: Record<string, number> = {
  [PESSOA]: 5,
  [GRUPO]: 7,
  '5521977770000@s.whatsapp.net': 8,
  '5531900000000@s.whatsapp.net': 9,
};
const GRUPO_ID = IDS[GRUPO];

const OPCOES: Opcoes = {
  modelos: [{ id: 'claude-sonnet-5', nome: 'Claude Sonnet 5' }],
  ferramentas: [],
  tipos_destino: ['AGENTE', 'SERVICO'],
};

const AGENTES: Agente[] = [
  {
    id: 1,
    nome: 'Assistente pessoal',
    system_prompt: 'p',
    modelo: 'claude-sonnet-5',
    ferramentas: [],
    ativo: true,
    criado_em: '',
    atualizado_em: '',
  },
  {
    id: 2,
    nome: 'Desligado',
    system_prompt: 'p',
    modelo: 'claude-sonnet-5',
    ferramentas: [],
    ativo: false,
    criado_em: '',
    atualizado_em: '',
  },
];

const SERVICOS: Servico[] = [
  { id: 1, nome: 'CRM', webhook_url: 'http://crm', headers: {}, ativo: true, criado_em: '' },
];

function conversa(jid: string, extra: Partial<Conversa> = {}): Conversa {
  return {
    id: IDS[jid] ?? 99,
    numero_id: 1,
    numero_apelido: 'Principal',
    jid,
    apelido: null,
    tipo_jid: jid.endsWith('@g.us') ? 'grupo' : 'individual',
    destino_tipo: 'AGENTE',
    destino_id: 1,
    destino_nome: 'Assistente pessoal',
    autorizada: true,
    responder_sempre: false,
    criada_em: '2026-09-01T10:00:00',
    ultima_mensagem_em: null,
    ...extra,
  };
}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

let http: HttpTestingController;

beforeEach(() => {
  localStorage.clear();
  TestBed.configureTestingModule({
    providers: [
      // Spec 24b: o Perfil renderiza com o DocsMarkdown (ngx-markdown)
      provideMarkdown(),
      provideRouter(
        [
          { path: 'conversas', component: ConversasListaPage },
          { path: 'conversas/:id', component: ConversaPage },
        ],
        withComponentInputBinding(),
        withRouterConfig({ paramsInheritanceStrategy: 'always' }),
      ),
      provideHttpClient(),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
  // Spec 29: as ações de cadastro e destino só aparecem com o perfil conhecido = PESSOAL. Sem
  // sessão, o StatusService zera o status; o perfil vem do /api/eu simulado (administrador, que já
  // era o efeito de não ter /api/eu carregado: pode tudo).
  TestBed.inject(EuService).eu.set({
    tipo: 'master',
    id: null,
    login: null,
    nome: 'Administrador',
    trocar_senha: false,
    perfil: 'PESSOAL',
    permissoes: {},
  });
});

afterEach(() => {
  // Spec 33 (decisão 6): a lista pede GET /api/numeros uma vez, só para o seletor de número. Estes testes
  // não tratam do seletor (isso está em spec33-conversas-lista.spec.ts): o pedido é respondido aqui, e
  // qualquer outro pedido aberto continua falhando no verify.
  http.match('/api/numeros').forEach((r) => r.flush([]));
  http.verify();
});

async function estabilizar(f: { detectChanges(): void; whenStable(): Promise<unknown> }) {
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
}

function texto(el: HTMLElement): string {
  return (el.textContent ?? '').replace(/\s+/g, ' ');
}

describe('ConversasService: URL por conversa.id', () => {
  it.each([
    ['obter', (s: ConversasService) => s.obter(GRUPO_ID), 'GET', `/api/conversas/${GRUPO_ID}`],
    ['limpar', (s: ConversasService) => s.limparHistorico(GRUPO_ID), 'POST', `/api/conversas/${GRUPO_ID}/limpar`],
    ['excluir', (s: ConversasService) => s.excluir(GRUPO_ID), 'DELETE', `/api/conversas/${GRUPO_ID}`],
    ['destino', (s: ConversasService) => s.trocarDestino(GRUPO_ID, 'SERVICO', 1), 'PUT', `/api/conversas/${GRUPO_ID}/destino`],
    ['fatos', (s: ConversasService) => s.fatos(GRUPO_ID), 'GET', `/api/conversas/${GRUPO_ID}/fatos`],
    ['fato', (s: ConversasService) => s.removerFato(GRUPO_ID, 3), 'DELETE', `/api/conversas/${GRUPO_ID}/fatos/3`],
    ['perfil', (s: ConversasService) => s.perfil(GRUPO_ID), 'GET', `/api/conversas/${GRUPO_ID}/perfil`],
  ])('%s monta o caminho pelo id da conversa', (_n, chamar, metodo, url) => {
    const s = TestBed.inject(ConversasService);
    (chamar(s) as Qualquer).subscribe({ error: () => undefined });
    const req = http.expectOne(url);
    expect(req.request.method).toBe(metodo);
    req.flush(null);
  });

  it('trocarDestino: o id da conversa vai no caminho e o id do destino no corpo', () => {
    const s = TestBed.inject(ConversasService);
    s.trocarDestino(GRUPO_ID, 'SERVICO', 1).subscribe();
    const req = http.expectOne(`/api/conversas/${GRUPO_ID}/destino`);
    expect(req.request.body).toEqual({ tipo: 'SERVICO', id: 1 });
    req.flush(conversa(GRUPO));
  });

  it('nenhum caminho leva o jid (nem codificado): só o id', () => {
    const s = TestBed.inject(ConversasService);
    s.obter(GRUPO_ID).subscribe();
    s.mensagens(GRUPO_ID, null).subscribe();
    s.resumo(GRUPO_ID).subscribe();
    const reqs = http.match((r) => r.url.startsWith('/api/conversas/'));
    expect(reqs.map((r) => r.request.url)).toEqual([
      `/api/conversas/${GRUPO_ID}`,
      `/api/conversas/${GRUPO_ID}/mensagens`,
      `/api/conversas/${GRUPO_ID}/resumo`,
    ]);
    for (const r of reqs) {
      expect(r.request.url).not.toContain('%40');
      expect(r.request.url).not.toContain('@');
    }
    reqs.forEach((r) => r.flush(null));
  });

  it('mesmo jid em dois números: excluir uma tira só ela da lista', () => {
    const s = TestBed.inject(ConversasService);
    const a = conversa(PESSOA, { id: 5, numero_id: 1 });
    const b = conversa(PESSOA, { id: 50, numero_id: 2, numero_apelido: 'Loja' });
    s.lista.set([a, b]);
    s.excluir(5).subscribe();
    http.expectOne('/api/conversas/5').flush(null);
    expect(s.lista().map((c) => c.id)).toEqual([50]);
  });

  it('mesmo jid em dois números: alterar uma não substitui a outra', () => {
    const s = TestBed.inject(ConversasService);
    const a = conversa(PESSOA, { id: 5, numero_id: 1, apelido: 'A' });
    const b = conversa(PESSOA, { id: 50, numero_id: 2, apelido: 'B' });
    s.lista.set([a, b]);
    s.alterar(50, { apelido: 'B2' }).subscribe();
    http.expectOne('/api/conversas/50').flush({ ...b, apelido: 'B2' });
    expect(s.lista().map((c) => [c.id, c.apelido])).toEqual([
      [5, 'A'],
      [50, 'B2'],
    ]);
  });

  it('mensagens manda limite e antes_de', () => {
    const s = TestBed.inject(ConversasService);
    s.mensagens(GRUPO_ID, 42, 20).subscribe();
    const req = http.expectOne((r) => r.url === `/api/conversas/${GRUPO_ID}/mensagens`);
    expect(req.request.params.get('limite')).toBe('20');
    expect(req.request.params.get('antes_de')).toBe('42');
    req.flush({ mensagens: [], proximo: null });
  });

  it('resposta atrasada de outro filtro não sobrescreve a lista atual', () => {
    const s = TestBed.inject(ConversasService);
    s.carregar('pendentes');
    s.carregar('todas');
    const reqs = http.match((r) => r.url === '/api/conversas');
    expect(reqs.length).toBe(2);
    reqs[1].flush([conversa(PESSOA), conversa(GRUPO)]);
    reqs[0].flush([conversa('5521977770000@s.whatsapp.net', { autorizada: false })]);
    expect(s.lista().map((c) => c.jid)).toEqual([PESSOA, GRUPO]);
    expect(s.carregando()).toBe(false);
  });

  it('limpar histórico mantém a conversa na lista', () => {
    const s = TestBed.inject(ConversasService);
    s.lista.set([conversa(PESSOA), conversa(GRUPO)]);
    s.limparHistorico(GRUPO_ID).subscribe();
    http.expectOne(`/api/conversas/${GRUPO_ID}/limpar`).flush(conversa(GRUPO));
    expect(s.lista().map((c) => c.jid)).toEqual([PESSOA, GRUPO]);
  });
});

describe('ConversasListaPage', () => {
  async function abrir(resposta: object, erro = false): Promise<ComponentFixture<ConversasListaPage>> {
    const f = TestBed.createComponent(ConversasListaPage);
    await estabilizar(f);
    const req = http.expectOne((r) => r.url === '/api/conversas');
    if (erro) req.flush(resposta, { status: 500, statusText: 'x' });
    else req.flush(resposta);
    await estabilizar(f);
    return f;
  }

  it('mostra destinos AGENTE, SERVICO, sem destino e órfão', async () => {
    const f = await abrir([
      conversa(PESSOA, { apelido: 'Abner' }),
      conversa(GRUPO, { destino_tipo: 'SERVICO', destino_id: 1, destino_nome: 'CRM' }),
      conversa('5521977770000@s.whatsapp.net', {
        destino_tipo: null,
        destino_id: null,
        destino_nome: null,
        autorizada: false,
      }),
      conversa('5531900000000@s.whatsapp.net', { destino_id: 42, destino_nome: null }),
    ]);
    const t = texto(f.nativeElement);
    expect(t).toContain('Assistente pessoal (Agente)');
    expect(t).toContain('CRM (Serviço)');
    expect(t).toContain('Sem destino');
    expect(t).toContain('#42 (Agente)');
    // Spec 40, D2: o jid cru não aparece na lista; o grupo sem apelido vira "Grupo"
    expect(t).not.toContain(GRUPO);
    expect(t).toContain('Grupo');
    // Spec 24b: ícone decorativo (aria-hidden) + o tipo do jid em texto visível.
    const tipos = Array.from(
      (f.nativeElement as HTMLElement).querySelectorAll('ul[aria-label="Conversas"] .conversas__tipo'),
    );
    expect(tipos.map((s) => s.textContent?.trim())).toEqual(['Individual', 'Grupo', 'Individual', 'Individual']);
    for (const t of tipos) expect(t.querySelector('i.pi')?.getAttribute('aria-hidden')).toBe('true');
  });

  it('link da conversa de grupo aponta para o id certo', async () => {
    const f = await abrir([conversa(GRUPO)]);
    const link = (f.nativeElement as HTMLElement).querySelector(
      'ul[aria-label="Conversas"] a[href]',
    ) as HTMLAnchorElement;
    expect(link.textContent).not.toContain(GRUPO);
    expect(link.querySelector('.conversas__apelido')?.textContent?.trim()).toBe('Grupo');
    const href = link.getAttribute('href') ?? '';
    const router = TestBed.inject(Router);
    const arvore = router.parseUrl(href);
    const segmentos = arvore.root.children['primary'].segments.map((s) => s.path);
    expect(segmentos).toEqual(['conversas', String(GRUPO_ID)]);
  });

  it('coluna "Número": mostra o apelido do número de cada conversa', async () => {
    const f = await abrir([
      conversa(PESSOA, { id: 5, numero_id: 1, numero_apelido: 'Pessoal' }),
      conversa(PESSOA, { id: 50, numero_id: 2, numero_apelido: 'Loja 🛒' }),
    ]);
    const linhas = Array.from(
      (f.nativeElement as HTMLElement).querySelectorAll<HTMLAnchorElement>('ul[aria-label="Conversas"] a[href]'),
    );
    expect(linhas.length).toBe(2);
    const numeros = linhas.map((a) => texto(a.querySelector('[title="Número"]') as HTMLElement).trim());
    expect(numeros).toEqual(['Número: Pessoal', 'Número: Loja 🛒']);
    // mesmo jid, dois números: duas linhas com links diferentes
    expect(linhas.map((a) => a.getAttribute('href'))).toEqual(['/conversas/5', '/conversas/50']);
  });

  it('coluna "Número": sem apelido do número cai em "#<numero_id>"', async () => {
    const f = await abrir([conversa(GRUPO, { numero_id: 3, numero_apelido: null })]);
    const cel = (f.nativeElement as HTMLElement).querySelector('ul[aria-label="Conversas"] [title="Número"]');
    expect(cel).not.toBeNull();
    expect(texto(cel as HTMLElement)).toContain('#3');
    expect(texto(cel as HTMLElement)).not.toMatch(/null|undefined/);
  });

  it('lista vazia mostra estado vazio por filtro', async () => {
    const f = await abrir([]);
    expect(texto(f.nativeElement)).toContain('Nenhuma conversa ainda');
    (f.componentInstance as Qualquer).filtrar('pendentes');
    const req = http.expectOne((r) => r.url === '/api/conversas');
    expect(req.request.params.get('autorizada')).toBe('false');
    req.flush([]);
    await estabilizar(f);
    expect(texto(f.nativeElement)).toContain('Nenhuma conversa pendente');
  });

  it('erro da API aparece na tela', async () => {
    const f = await abrir({ detail: 'database is locked' }, true);
    const alerta = (f.nativeElement as HTMLElement).querySelector('[role="alert"]');
    expect(alerta?.textContent).toContain('database is locked');
  });

  it('apelido com unicode, RTL e emoji aparece', async () => {
    const f = await abrir([conversa(PESSOA, { apelido: 'José مرحبا 🎉' })]);
    expect(texto(f.nativeElement)).toContain('José مرحبا 🎉');
  });
});

describe('ConversaPage via rota (por id)', () => {
  async function navegar(url: string, c: Conversa) {
    const harness = await RouterTestingHarness.create();
    const promessa = harness.navigateByUrl(url);
    await promessa;
    await estabilizar(harness.fixture);
    http.expectOne('/api/opcoes').flush(OPCOES);
    await estabilizar(harness.fixture);
    http.expectOne(`/api/conversas/${GRUPO_ID}`).flush(c);
    http.expectOne('/api/agentes').flush(AGENTES);
    http.expectOne('/api/servicos').flush(SERVICOS);
    await estabilizar(harness.fixture);
    return harness;
  }

  it('abre /conversas/<id> e consulta a API pelo id, mostrando o jid e o número', async () => {
    const h = await navegar(
      `/conversas/${GRUPO_ID}`,
      conversa(GRUPO, { apelido: 'Família', numero_apelido: 'Loja' }),
    );
    const t = texto(h.routeNativeElement as HTMLElement);
    expect(t).toContain('Família');
    expect(t).toContain(GRUPO);
    expect(t).toContain('Grupo');
    expect(t).toContain('Assistente pessoal (Agente)');
    expect(t).toContain('Loja');
    const c = h.routeDebugElement!.componentInstance as Qualquer;
    expect(c.id()).toBe(GRUPO_ID);
    // O link para a Memória também vai pelo id
    const mem = Array.from((h.routeNativeElement as HTMLElement).querySelectorAll('a[href]')).find((a) =>
      texto(a as HTMLElement).includes('Memória'),
    );
    expect(mem?.getAttribute('href')).toBe(`/conversas/${GRUPO_ID}/memoria`);
  });

  it('URL antiga com jid no lugar do id não vira GET /api/conversas/NaN', async () => {
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(`/conversas/${GRUPO}`);
    await estabilizar(harness.fixture);
    http.match('/api/opcoes').forEach((r) => r.flush(OPCOES));
    await estabilizar(harness.fixture);
    const ruins = http.match((r) => /\/api\/conversas\/(NaN|undefined|null)\b/.test(r.url));
    const urls = ruins.map((r) => r.request.url);
    ruins.forEach((r) => r.flush({ detail: 'x' }, { status: 422, statusText: 'x' }));
    http.match(() => true).forEach((r) => r.flush([]));
    expect(urls).toEqual([]);
  });

  it('destino SERVICO aparece com o rótulo certo', async () => {
    const h = await navegar(
      `/conversas/${GRUPO_ID}`,
      conversa(GRUPO, { destino_tipo: 'SERVICO', destino_id: 1, destino_nome: 'CRM' }),
    );
    const c = h.routeDebugElement!.componentInstance as Qualquer;
    expect(texto(h.routeNativeElement as HTMLElement)).toContain('CRM (Serviço)');
    expect(c.candidatos().map((d: { nome: string }) => d.nome)).toEqual(['CRM']);
    expect(c.destinoMudou()).toBe(false);
  });

  it('trocar para agente: PUT no id da conversa e erro 422 aparece', async () => {
    const h = await navegar(`/conversas/${GRUPO_ID}`, conversa(GRUPO));
    const c = h.routeDebugElement!.componentInstance as Qualquer;
    c.escolherTipo('SERVICO');
    c.idDestino.set(1);
    expect(c.destinoMudou()).toBe(true);
    c.trocarDestino();
    const req = http.expectOne(`/api/conversas/${GRUPO_ID}/destino`);
    expect(req.request.body).toEqual({ tipo: 'SERVICO', id: 1 });
    req.flush({ detail: 'SERVICO 1 não existe' }, { status: 422, statusText: 'x' });
    expect(TestBed.inject(Avisos).lista().at(-1)?.mensagem).toBe('SERVICO 1 não existe');
    expect(c.ocupado()).toBe(false);
  });

  it('agente inativo aparece desabilitado nas opções', async () => {
    const h = await navegar(`/conversas/${GRUPO_ID}`, conversa(GRUPO));
    const c = h.routeDebugElement!.componentInstance as Qualquer;
    const inativo = c.candidatos().find((d: { id: number }) => d.id === 2);
    expect(inativo.ativo).toBe(false);
  });

  it('autorizar sem destino: 409 aparece e o toggle volta', async () => {
    const h = await navegar(
      `/conversas/${GRUPO_ID}`,
      conversa(GRUPO, { destino_tipo: null, destino_id: null, destino_nome: null, autorizada: false }),
    );
    expect(texto(h.routeNativeElement as HTMLElement)).toContain('nenhum');
    const c = h.routeDebugElement!.componentInstance as Qualquer;
    // Spec 24b: o interruptor virou segmentado Sim/Não
    const sw = () =>
      (h.routeNativeElement as HTMLElement).querySelector('#conversa-autorizada-sim') as HTMLElement;
    expect(sw().getAttribute('aria-pressed')).toBe('false');
    c.alternar('autorizada', true);
    expect(c.marcadas().autorizada).toBe(true);
    http
      .expectOne(`/api/conversas/${GRUPO_ID}`)
      .flush(
        { detail: 'Defina o destino (PUT /api/conversas/{jid}/destino) antes de autorizar' },
        { status: 409, statusText: 'x' },
      );
    await estabilizar(h.fixture);
    expect(c.marcadas().autorizada).toBe(false);
    expect(sw().getAttribute('aria-pressed')).toBe('false');
    expect(TestBed.inject(Avisos).lista().at(-1)?.mensagem).toBe(
      'Defina o destino da conversa antes de autorizar.',
    );
  });

  it('apelido só com espaços não é enviado quando já está vazio', async () => {
    const h = await navegar(`/conversas/${GRUPO_ID}`, conversa(GRUPO));
    const c = h.routeDebugElement!.componentInstance as Qualquer;
    c.apelido.set('    ');
    c.salvarApelido();
    http.expectNone(`/api/conversas/${GRUPO_ID}`);
  });

  it('conversa inexistente mostra o 404 na tela', async () => {
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(`/conversas/999`);
    await estabilizar(harness.fixture);
    http.expectOne('/api/opcoes').flush(OPCOES);
    await estabilizar(harness.fixture);
    http
      .expectOne('/api/conversas/999')
      .flush({ detail: 'Conversa não encontrado' }, { status: 404, statusText: 'x' });
    http.expectOne('/api/agentes').flush([]);
    http.expectOne('/api/servicos').flush([]);
    await estabilizar(harness.fixture);
    const alerta = (harness.routeNativeElement as HTMLElement).querySelector('[role="alert"]');
    expect(alerta?.textContent).toContain('Conversa não encontrado');
  });

  it('destinos: uma lista falhando não impede escolher da outra', async () => {
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(`/conversas/${GRUPO_ID}`);
    await estabilizar(harness.fixture);
    http.expectOne('/api/opcoes').flush(OPCOES);
    await estabilizar(harness.fixture);
    http.expectOne(`/api/conversas/${GRUPO_ID}`).flush(conversa(GRUPO));
    http.expectOne('/api/agentes').flush(null, { status: 500, statusText: 'x' });
    http.expectOne('/api/servicos').flush(SERVICOS);
    await estabilizar(harness.fixture);
    const c = harness.routeDebugElement!.componentInstance as Qualquer;
    expect(c.erroDestinos()).toBeNull();
    c.escolherTipo('SERVICO');
    expect(c.candidatos().length).toBe(1);
  });
});

describe('Hierarquia visual da lista e do detalhe (sem cor nova)', () => {
  async function lista(conversas: Conversa[]): Promise<HTMLElement> {
    const f = TestBed.createComponent(ConversasListaPage);
    await estabilizar(f);
    http.expectOne((r) => r.url === '/api/conversas').flush(conversas);
    await estabilizar(f);
    return f.nativeElement as HTMLElement;
  }

  function linhas(el: HTMLElement): HTMLAnchorElement[] {
    return Array.from(el.querySelectorAll<HTMLAnchorElement>('ul[aria-label="Conversas"] a[href]'));
  }

  function porTexto(el: HTMLElement, alvo: string): HTMLElement {
    // O mais interno: o span de fora da linha também tem só esse texto quando não há hora
    const achado = Array.from(el.querySelectorAll<HTMLElement>('span'))
      .filter((s) => texto(s).trim() === alvo)
      .at(-1);
    if (!achado) throw new Error(`"${alvo}" não encontrado`);
    return achado;
  }

  // Spec 24b: hierarquia com as classes do design system (sem cor só de estado).
  it('apelido em destaque; o jid cru não aparece na lista (Spec 40, D2)', async () => {
    const el = await lista([conversa(PESSOA, { apelido: 'Abner' })]);
    const [a] = linhas(el);
    const apelido = porTexto(a, 'Abner');
    expect(apelido.classList).toContain('conversas__apelido');
    expect(apelido.classList).not.toContain('conversas__apelido--ausente');
    expect(a.querySelector('code')).toBeNull();
    expect(texto(a)).not.toContain(PESSOA);
  });

  it('sem apelido: "Grupo" (ou o telefone) como ausência; o jid cru não aparece', async () => {
    const el = await lista([conversa(GRUPO)]);
    const [a] = linhas(el);
    const ausente = a.querySelector<HTMLElement>('.conversas__apelido')!;
    expect(texto(ausente).trim()).toBe('Grupo');
    expect(ausente.classList).toContain('conversas__apelido--ausente');
    expect(a.querySelector('code')).toBeNull();
    expect(texto(a)).not.toContain(GRUPO);
  });

  it('"Pendente" em tag com ícone e texto; "Sem destino" como ausência', async () => {
    const el = await lista([
      conversa(PESSOA, { autorizada: false, destino_tipo: null, destino_id: null, destino_nome: null }),
    ]);
    const [a] = linhas(el);
    const pendente = porTexto(a, 'Pendente');
    expect(pendente.classList).toContain('otz-tag');
    expect(pendente.querySelector('i.pi-clock')?.getAttribute('aria-hidden')).toBe('true');
    const semDestino = porTexto(a, 'Sem destino');
    expect(semDestino.classList).toContain('conversas__destino--ausente');
    // O estado fica na tag; o link em si continua neutro
    expect(a.getAttribute('class') ?? '').not.toMatch(/pendente|externo/);
  });
});
