// Spec 17: a aba Integração da tela Documentação (ATENDIMENTO). A API é sempre simulada
// (HttpTestingController). Ataque: a aba para cada nível (nenhum, ver, editar, master), PESSOAL e
// perfil ainda desconhecido, provedor nuvem, endpoint não configurado, lista de erros vazia e com
// conteúdo hostil, botão de teste (spinner, clique duplo, 429, 409, resposta estranha), 401 em
// qualquer chamada leva ao login, aba na URL, volta para o Guia com #âncora e a tela sem abas.
import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { HttpRequest, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideMarkdown } from 'ngx-markdown';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Eu, PerfilInstalacao, Permissoes, ResultadoTesteIntegracao, SituacaoIntegracao, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { ancoraDoTitulo } from '../shared/ajuda/textos';
import { DocsPage } from './docs.page';

@Component({ template: '<p>login</p>' })
class Login {}

@Component({ template: '' })
class Vazio {}

const GUIA = '/api/docs';
const CONTRATO = '/api/docs/integracao';
const SITUACAO = '/api/atendimento/integracao';
const TESTAR = '/api/atendimento/integracao/testar';

const SITUACAO_EMPRESA: SituacaoIntegracao = {
  provedor: 'empresa',
  configurado: true,
  url: 'https://ia.empresa.invalid/v1/responder',
  cabecalho_auth: 'X-Chave-Empresa',
  auth_definida: true,
  timeout_s: 300,
  concorrencia: 4,
  versao_contrato: 1,
  erros: [],
};

const SITUACAO_NUVEM: SituacaoIntegracao = {
  ...SITUACAO_EMPRESA,
  provedor: 'nuvem',
  url: null,
  cabecalho_auth: null,
  auth_definida: null,
  erros: [],
};

const TEXTO_CONTRATO = '# Contrato do endpoint\n\n## Chamada\n\nPOST {URL_DA_EMPRESA}/v1/responder\n';
const TEXTO_GUIA = '# Guia\n\n## Primeiros passos\n\nTexto.\n\n## Integração técnica\n\nA aba Integração.\n';

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

let http: HttpTestingController;
let falso: StatusFalso;

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  falso = new StatusFalso();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'login', component: Login },
        { path: 'docs', component: DocsPage },
        { path: '**', component: Vazio },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideMarkdown(),
      { provide: StatusService, useValue: falso },
      { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  localStorage.clear();
});

// ------------------------------------------------------------------------------------------
// Ajudantes

function master(perfil: PerfilInstalacao | undefined): Eu {
  return {
    tipo: 'master',
    id: null,
    login: null,
    nome: 'Administrador',
    trocar_senha: false,
    ...(perfil ? { perfil } : {}),
    permissoes: {},
  };
}

function usuario(perfil: PerfilInstalacao, permissoes: Permissoes): Eu {
  return { tipo: 'usuario', id: 4, login: 'integrador', nome: 'Integrador', trocar_senha: false, perfil, permissoes };
}

const OUTRAS: Permissoes = { numeros: 'editar', atendimento_conversas: 'editar', atendimento_config: 'editar' };

async function bombear(h: RouterTestingHarness, voltas = 6): Promise<void> {
  for (let i = 0; i < voltas; i++) {
    h.detectChanges();
    await h.fixture.whenStable();
    await new Promise((r) => setTimeout(r, 5));
  }
  h.detectChanges();
}

function pendentes(url: string): TestRequest[] {
  return http.match((r: HttpRequest<unknown>) => r.url === url);
}

function urlsPendentes(): string[] {
  return http.match(() => true).map((r) => `${r.request.method} ${r.request.url}`);
}

interface Abrir {
  guia?: string;
  situacao?: SituacaoIntegracao | unknown;
  contrato?: string;
}

// Abre a URL, responde o guia e, se pedidos, a situação e o contrato. Devolve o harness.
async function abrir(url: string, eu: Eu | null, o: Abrir = {}): Promise<RouterTestingHarness> {
  if (eu) TestBed.inject(EuService).eu.set(eu);
  const h = await RouterTestingHarness.create();
  await h.navigateByUrl(url);
  await bombear(h, 2);
  for (const r of pendentes(GUIA)) r.flush(o.guia ?? TEXTO_GUIA);
  for (const r of pendentes(SITUACAO)) r.flush((o.situacao ?? SITUACAO_EMPRESA) as SituacaoIntegracao);
  for (const r of pendentes(CONTRATO)) r.flush(o.contrato ?? TEXTO_CONTRATO);
  await bombear(h);
  return h;
}

function raiz(): HTMLElement {
  return document.querySelector('app-docs-page') as HTMLElement;
}

function abas(): HTMLElement | null {
  return raiz().querySelector('[role="tablist"][aria-label="Abas da documentação"]');
}

function conteudoIntegracao(): HTMLElement | null {
  return raiz().querySelector('[data-aba-conteudo="integracao"]');
}

function botaoTestar(): HTMLButtonElement | undefined {
  return Array.from(raiz().querySelectorAll<HTMLButtonElement>('button')).find((b) =>
    (b.textContent ?? '').includes('Testar integração'),
  );
}

function texto(): string {
  return (raiz().textContent ?? '').replace(/\s+/g, ' ');
}

function erro(status: number, detail: unknown = 'falhou'): [object, { status: number; statusText: string }] {
  return [{ detail }, { status, statusText: 'x' }];
}

// ==========================================================================================

describe('Spec 17: aba Integração, quem vê', () => {
  it('CA17.7 PESSOAL: sem abas, e ?aba=integracao mostra o guia sem pedir nada da integração', async () => {
    await abrir('/docs?aba=integracao', master('PESSOAL'));
    expect(abas()).toBeNull();
    expect(conteudoIntegracao()).toBeNull();
    expect(raiz().querySelector('article.docs__markdown')).not.toBeNull();
    expect(urlsPendentes()).toEqual([]);
    http.verify();
  });

  it('CA17.1 ATENDIMENTO sem a função: sem abas e nada pedido, mesmo com ?aba=integracao', async () => {
    await abrir('/docs?aba=integracao', usuario('ATENDIMENTO', OUTRAS));
    expect(abas()).toBeNull();
    expect(conteudoIntegracao()).toBeNull();
    expect(texto()).toContain('Primeiros passos');
    http.verify();
  });

  it('perfil ainda desconhecido (sem /api/eu): sem abas', async () => {
    await abrir('/docs?aba=integracao', null);
    expect(abas()).toBeNull();
    expect(conteudoIntegracao()).toBeNull();
    http.verify();
  });

  it('master recém-logado sem perfil no /api/eu: vale o perfil do /api/status', async () => {
    falso.status.set({
      evolution: { estado: 'open' },
      conversas: { total: 0, autorizadas: 0, pendentes: 0 },
      ultima_mensagem_em: null,
      perfil: 'ATENDIMENTO',
    } as Status);
    await abrir('/docs', master(undefined));
    expect(abas()).not.toBeNull();
  });

  it('master recém-logado sem perfil e status do PESSOAL: sem abas', async () => {
    falso.status.set({
      evolution: { estado: 'open' },
      conversas: { total: 0, autorizadas: 0, pendentes: 0 },
      ultima_mensagem_em: null,
      perfil: 'PESSOAL',
    } as Status);
    await abrir('/docs?aba=integracao', master(undefined));
    expect(abas()).toBeNull();
    http.verify();
  });

  it('CA17.1 com ver: abas Guia e Integração; a Integração mostra situação, erros e contrato, sem o botão', async () => {
    await abrir('/docs?aba=integracao', usuario('ATENDIMENTO', { atendimento_integracao: 'ver' }), {
      situacao: {
        ...SITUACAO_EMPRESA,
        erros: [
          { em: '2026-10-18T10:02:11', pedido_id: 'p1', modo: 'real', http_status: 500, duracao_ms: 1830, erro: 'http_5xx' },
        ],
      },
    });
    const nav = abas();
    expect(nav).not.toBeNull();
    expect(Array.from(nav!.querySelectorAll('[role="tab"]')).map((a) => a.textContent?.trim())).toEqual(['Guia', 'Integração']);
    expect(nav!.querySelector('[data-aba="integracao"]')!.getAttribute('aria-selected')).toBe('true');
    expect(nav!.querySelector('[data-aba="guia"]')!.getAttribute('aria-selected')).toBe('false');
    const c = conteudoIntegracao()!;
    expect(c).not.toBeNull();
    expect(texto()).toContain('Situação');
    expect(texto()).toContain('https://ia.empresa.invalid/v1/responder');
    expect(texto()).toContain('X-Chave-Empresa');
    expect(texto()).toContain('Definida');
    expect(texto()).toContain('Últimos erros');
    expect(c.querySelectorAll('section[aria-labelledby="integracao-erros"] tbody tr').length).toBe(1);
    expect(texto()).toContain('Erro no servidor da empresa (HTTP 5xx)');
    expect(c.querySelector('article.docs__markdown')).not.toBeNull();
    expect(c.querySelector('article.docs__markdown')!.textContent).toContain('Contrato do endpoint');
    expect(botaoTestar()).toBeUndefined();
    expect(texto()).not.toContain('Testar integração');
    http.verify();
  });

  it('CA17.1 com editar: vê o botão e o texto que explica o modo sombra', async () => {
    await abrir('/docs?aba=integracao', usuario('ATENDIMENTO', { atendimento_integracao: 'editar' }));
    const b = botaoTestar();
    expect(b).toBeDefined();
    expect(b!.disabled).toBe(false);
    const apoio = raiz().querySelector('#integracao-teste-apoio');
    expect(apoio).not.toBeNull();
    expect(apoio!.textContent).toContain('modo sombra');
    expect(apoio!.textContent).toContain('30 segundos');
    expect(b!.getAttribute('aria-describedby')).toBe('integracao-teste-apoio');
  });

  it('CA17.1 master no ATENDIMENTO: vê a aba e o botão', async () => {
    await abrir('/docs?aba=integracao', master('ATENDIMENTO'));
    expect(abas()).not.toBeNull();
    expect(botaoTestar()).toBeDefined();
  });

  it('com a aba Guia aberta, nada da integração é pedido (só ao abrir a aba)', async () => {
    const h = await abrir('/docs', master('ATENDIMENTO'));
    expect(abas()).not.toBeNull();
    expect(conteudoIntegracao()).toBeNull();
    expect(urlsPendentes()).toEqual([]);
    // Abre a aba pelo botão: aí pede, uma vez só
    (abas()!.querySelector('[data-aba="integracao"]') as HTMLButtonElement).click();
    await bombear(h);
    expect(TestBed.inject(Router).url).toBe('/docs?aba=integracao');
    const situacoes = pendentes(SITUACAO);
    const contratos = pendentes(CONTRATO);
    expect(situacoes.length).toBe(1);
    expect(contratos.length).toBe(1);
    situacoes[0].flush(SITUACAO_EMPRESA);
    contratos[0].flush(TEXTO_CONTRATO);
    await bombear(h);
    // Volta para o Guia e de novo para a Integração: não pede outra vez
    (abas()!.querySelector('[data-aba="guia"]') as HTMLButtonElement).click();
    await bombear(h);
    expect(TestBed.inject(Router).url).toBe('/docs');
    expect(conteudoIntegracao()).toBeNull();
    expect(raiz().querySelector('article.docs__markdown')!.textContent).toContain('Primeiros passos');
    (abas()!.querySelector('[data-aba="integracao"]') as HTMLButtonElement).click();
    await bombear(h);
    expect(urlsPendentes()).toEqual([]);
    expect(conteudoIntegracao()).not.toBeNull();
  });

  it('aba desconhecida na URL cai no Guia', async () => {
    await abrir('/docs?aba=<script>', master('ATENDIMENTO'));
    expect(conteudoIntegracao()).toBeNull();
    expect(abas()!.querySelector('[data-aba="guia"]')!.getAttribute('aria-selected')).toBe('true');
    http.verify();
  });
});

// ==========================================================================================

describe('Spec 17: aba Guia com #âncora', () => {
  it('/docs#âncora na aba Guia rola e foca o título, com as abas visíveis', async () => {
    const ancora = ancoraDoTitulo('Integração técnica');
    await abrir(`/docs#${ancora}`, master('ATENDIMENTO'));
    expect(abas()).not.toBeNull();
    const alvo = raiz().querySelector<HTMLElement>(`[id="${ancora}"]`);
    expect(alvo, `título com id ${ancora}`).not.toBeNull();
    expect(document.activeElement).toBe(alvo);
  });

  it('o #âncora não rouba o foco na aba Integração (só os ids são postos)', async () => {
    const ancora = ancoraDoTitulo('Chamada');
    await abrir(`/docs?aba=integracao#${ancora}`, master('ATENDIMENTO'));
    const alvo = raiz().querySelector<HTMLElement>(`[id="${ancora}"]`);
    expect(alvo).not.toBeNull();
    expect(document.activeElement).not.toBe(alvo);
  });

  it('sem abas (PESSOAL) o #âncora continua funcionando', async () => {
    const ancora = ancoraDoTitulo('Primeiros passos');
    await abrir(`/docs#${ancora}`, master('PESSOAL'));
    const alvo = raiz().querySelector<HTMLElement>(`[id="${ancora}"]`);
    expect(alvo).not.toBeNull();
    expect(document.activeElement).toBe(alvo);
  });
});

// ==========================================================================================

describe('Spec 17: situação e erros', () => {
  it('CA17.6 nuvem: aviso e contrato, sem o botão nem os erros', async () => {
    await abrir('/docs?aba=integracao', master('ATENDIMENTO'), { situacao: SITUACAO_NUVEM });
    const aviso = raiz().querySelector('[data-aviso="nuvem"]');
    expect(aviso).not.toBeNull();
    expect(aviso!.textContent).toContain(
      'Esta instalação responde com a IA na nuvem; o endpoint da empresa não é chamado',
    );
    expect(botaoTestar()).toBeUndefined();
    expect(texto()).not.toContain('Últimos erros');
    expect(texto()).not.toContain('Nenhum erro recente');
    expect(conteudoIntegracao()!.querySelector('article.docs__markdown')!.textContent).toContain('Contrato do endpoint');
  });

  it('nuvem mesmo se a API mandar erros: a lista não aparece', async () => {
    await abrir('/docs?aba=integracao', master('ATENDIMENTO'), {
      situacao: {
        ...SITUACAO_NUVEM,
        erros: [{ em: null, pedido_id: 'x', modo: 'real', http_status: null, duracao_ms: null, erro: 'conexao' }],
      },
    });
    expect(raiz().querySelector('section[aria-labelledby="integracao-erros"] table')).toBeNull();
  });

  it('endpoint não configurado: aviso e botão desabilitado', async () => {
    await abrir('/docs?aba=integracao', master('ATENDIMENTO'), {
      situacao: { ...SITUACAO_EMPRESA, configurado: false, url: null, auth_definida: false },
    });
    expect(raiz().querySelector('[data-aviso="sem-endpoint"]')!.textContent).toContain(
      'O endpoint da empresa ainda não está configurado no servidor',
    );
    expect(texto()).toContain('Não configurada');
    expect(texto()).toContain('Não definida');
    expect(botaoTestar()!.disabled).toBe(true);
  });

  it('lista de erros vazia: "Nenhum erro recente"', async () => {
    await abrir('/docs?aba=integracao', master('ATENDIMENTO'));
    expect(texto()).toContain('Nenhum erro recente');
    expect(raiz().querySelector('section[aria-labelledby="integracao-erros"] table')).toBeNull();
  });

  it('erros sem o campo "erros" ou com tipo errado não travam a tela', async () => {
    const { erros: _sem, ...semErros } = SITUACAO_EMPRESA;
    void _sem;
    await abrir('/docs?aba=integracao', master('ATENDIMENTO'), { situacao: { ...semErros, erros: 'x' } });
    expect(texto()).toContain('Nenhum erro recente');
  });

  it('erro com HTML e código desconhecido aparece como texto, e campos nulos viram "-"', async () => {
    await abrir('/docs?aba=integracao', master('ATENDIMENTO'), {
      situacao: {
        ...SITUACAO_EMPRESA,
        erros: [
          { em: null, pedido_id: 'a', modo: 'sombra', http_status: null, duracao_ms: null, erro: '<img src=x onerror=alert(1)>' },
          { em: '2026-10-18T10:02:11', pedido_id: 'b', modo: 'real', http_status: 401, duracao_ms: 2500, erro: 'codigo_novo' },
        ],
      },
    });
    const linhas = Array.from(raiz().querySelectorAll('section[aria-labelledby="integracao-erros"] tbody tr'));
    expect(linhas.length).toBe(2);
    expect(raiz().querySelector('tbody img')).toBeNull();
    expect(linhas[0].textContent).toContain('<img src=x onerror=alert(1)>');
    expect(linhas[0].textContent).toContain('Sombra');
    expect(linhas[0].textContent).toContain('-');
    expect(linhas[1].textContent).toContain('codigo_novo');
    expect(linhas[1].textContent).toContain('18/10/2026');
    expect(linhas[1].textContent).toContain('2,5 s');
  });

  it('situação com 500: mensagem com role=alert e Tentar de novo que refaz o pedido', async () => {
    TestBed.inject(EuService).eu.set(master('ATENDIMENTO'));
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/docs?aba=integracao');
    await bombear(h, 2);
    pendentes(GUIA).forEach((r) => r.flush(TEXTO_GUIA));
    pendentes(SITUACAO).forEach((r) => r.flush(...erro(500, 'Erro interno')));
    pendentes(CONTRATO).forEach((r) => r.flush(TEXTO_CONTRATO));
    await bombear(h);
    const alerta = Array.from(raiz().querySelectorAll('[role="alert"]')).map((a) => a.textContent ?? '');
    expect(alerta.join(' ')).toContain('Erro interno');
    expect(conteudoIntegracao()!.querySelector('article.docs__markdown')).not.toBeNull();
    const tentar = Array.from(raiz().querySelectorAll<HTMLButtonElement>('button')).find((b) =>
      b.textContent?.includes('Tentar de novo'),
    )!;
    tentar.click();
    await bombear(h, 2);
    const de_novo = pendentes(SITUACAO);
    expect(de_novo.length).toBe(1);
    de_novo[0].flush(SITUACAO_EMPRESA);
    await bombear(h);
    expect(texto()).toContain('Nenhum erro recente');
    http.verify();
  });

  it('situação que não é objeto (lista) vira mensagem de erro, não tela em branco', async () => {
    await abrir('/docs?aba=integracao', master('ATENDIMENTO'), { situacao: [1, 2] });
    expect(texto()).toContain('Resposta inesperada do servidor');
  });

  it('contrato com 404: mensagem com o detail e Tentar de novo', async () => {
    TestBed.inject(EuService).eu.set(master('ATENDIMENTO'));
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/docs?aba=integracao');
    await bombear(h, 2);
    pendentes(GUIA).forEach((r) => r.flush(TEXTO_GUIA));
    pendentes(SITUACAO).forEach((r) => r.flush(SITUACAO_EMPRESA));
    pendentes(CONTRATO).forEach((r) =>
      r.flush(JSON.stringify({ detail: 'Contrato não encontrado: crie docs/contrato-llm-empresa.md' }), {
        status: 404,
        statusText: 'x',
      }),
    );
    await bombear(h);
    expect(texto()).toContain('Contrato não encontrado');
    // A situação continua lá
    expect(texto()).toContain('X-Chave-Empresa');
  });

  it('contrato vazio não trava em "Carregando"', async () => {
    await abrir('/docs?aba=integracao', master('ATENDIMENTO'), { contrato: '' });
    expect(texto()).not.toContain('Carregando o contrato');
  });

  it('contrato com <script> é neutralizado', async () => {
    await abrir('/docs?aba=integracao', master('ATENDIMENTO'), {
      contrato: '# C\n\n<script>window.__xss17 = 1</script>\n\n<img src=x onerror="window.__xss17=2">\n',
    });
    const art = conteudoIntegracao()!.querySelector('article.docs__markdown')!;
    expect(art.querySelector('script')).toBeNull();
    expect(art.querySelector('[onerror]')).toBeNull();
    expect((window as unknown as Record<string, unknown>)['__xss17']).toBeUndefined();
  });
});

// ==========================================================================================

describe('Spec 17: 401 leva ao login e limpa o token', () => {
  for (const alvo of [SITUACAO, CONTRATO]) {
    it(`401 em ${alvo}`, async () => {
      TestBed.inject(EuService).eu.set(master('ATENDIMENTO'));
      const h = await RouterTestingHarness.create();
      await h.navigateByUrl('/docs?aba=integracao');
      await bombear(h, 2);
      pendentes(GUIA).forEach((r) => r.flush(TEXTO_GUIA));
      for (const url of [SITUACAO, CONTRATO]) {
        pendentes(url).forEach((r) => (url === alvo ? r.flush(...erro(401, 'sessão expirada')) : r.flush(url === SITUACAO ? SITUACAO_EMPRESA : TEXTO_CONTRATO)));
      }
      await bombear(h);
      expect(localStorage.getItem('assistente.token')).toBeNull();
      expect(TestBed.inject(Router).url.startsWith('/login')).toBe(true);
    });
  }

  it('401 no POST do teste', async () => {
    const h = await abrir('/docs?aba=integracao', master('ATENDIMENTO'));
    botaoTestar()!.click();
    await bombear(h, 2);
    pendentes(TESTAR)[0].flush(...erro(401, 'sessão expirada'));
    await bombear(h);
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(TestBed.inject(Router).url.startsWith('/login')).toBe(true);
  });
});

// ==========================================================================================

describe('Spec 17: botão Testar integração', () => {
  async function clicarEResponder(
    resposta: ResultadoTesteIntegracao | unknown,
    opcoes?: { status: number; statusText: string },
  ): Promise<RouterTestingHarness> {
    const h = await abrir('/docs?aba=integracao', master('ATENDIMENTO'));
    botaoTestar()!.click();
    await bombear(h, 2);
    const [req] = pendentes(TESTAR);
    expect(req.request.method).toBe('POST');
    req.flush(resposta as ResultadoTesteIntegracao, opcoes);
    await bombear(h);
    return h;
  }

  it('CA17.1 clique manda um POST, mostra o spinner e desabilita o botão até a resposta', async () => {
    // Spec 23: o botão é achado pelo data-acao (em voo o texto vira "Testando…") e o spinner é o
    // i.pi-spinner do design system (o hlm-spinner saiu)
    const testar = () => raiz().querySelector<HTMLButtonElement>('button[data-acao="testar"]')!;
    const h = await abrir('/docs?aba=integracao', master('ATENDIMENTO'));
    testar().click();
    await bombear(h, 2);
    const [req, ...mais] = pendentes(TESTAR);
    expect(req).toBeDefined();
    expect(mais).toEqual([]);
    expect(testar().disabled).toBe(true);
    expect(testar().querySelector('i.pi-spinner[aria-hidden="true"]')).not.toBeNull();
    expect(texto()).toContain('Aguardando a resposta do endpoint');
    // Clique de novo no meio: nenhum POST a mais
    testar().click();
    // E chamar o testar() direto (botão habilitado à força): o serviço também segura
    testar().disabled = false;
    testar().click();
    await bombear(h, 2);
    expect(pendentes(TESTAR)).toEqual([]);
    req.flush({ ok: true, http_status: 200, duracao_ms: 840, acao: 'responder', mensagens: ['Olá!', 'Tudo bem?'], motivo: null, erro: null });
    await bombear(h);
    expect(testar().disabled).toBe(false);
    expect(raiz().querySelector('i.pi-spinner')).toBeNull();
    http.verify();
  });

  it('resultado ok: status, tempo, ação e mensagens sugeridas', async () => {
    await clicarEResponder({
      ok: true,
      http_status: 200,
      duracao_ms: 840,
      acao: 'responder',
      mensagens: ['Olá! 😀', '<b>negrito</b>'],
      motivo: null,
      erro: null,
    });
    const r = raiz().querySelector('[data-resultado-teste]')!;
    expect(r).not.toBeNull();
    expect(r.textContent).toContain('O endpoint respondeu dentro do contrato.');
    expect(r.textContent).toContain('200');
    expect(r.textContent).toContain('840 ms');
    expect(r.textContent).toContain('Responder');
    expect(Array.from(r.querySelectorAll('li')).map((l) => l.textContent?.trim())).toEqual(['Olá! 😀', '<b>negrito</b>']);
    expect(r.querySelector('b')).toBeNull();
  });

  it('resultado transferir mostra a ação e o motivo', async () => {
    await clicarEResponder({ ok: true, http_status: 200, duracao_ms: 1500, acao: 'transferir', mensagens: null, motivo: 'pediu humano', erro: null });
    const r = raiz().querySelector('[data-resultado-teste]')!;
    expect(r.textContent).toContain('Transferir');
    expect(r.textContent).toContain('pediu humano');
    expect(r.textContent).toContain('1,5 s');
  });

  it('CA17.4 resultado com falha: "O teste falhou." e o erro em português', async () => {
    await clicarEResponder({
      ok: false,
      http_status: 200,
      duracao_ms: 12,
      acao: null,
      mensagens: null,
      motivo: null,
      erro: 'o campo mensagens tem 4 itens; o mínimo é 1 e o máximo é 3',
    });
    const r = raiz().querySelector('[data-resultado-teste]')!;
    expect(r.textContent).toContain('O teste falhou.');
    expect(r.textContent).toContain('o campo mensagens tem 4 itens');
    expect(r.querySelectorAll('li').length).toBe(0);
  });

  it('CA17.4 falha sem status (timeout) mostra "-"', async () => {
    await clicarEResponder({ ok: false, http_status: null, duracao_ms: null, acao: null, mensagens: null, motivo: null, erro: 'o endpoint não respondeu em 30 segundos' });
    const r = raiz().querySelector('[data-resultado-teste]')!;
    expect(r.textContent).toContain('não respondeu em 30 segundos');
    expect(r.textContent).toContain('-');
  });

  it('CA17.5 429: a mensagem do servidor aparece com role=alert e o botão volta', async () => {
    await clicarEResponder({ detail: 'Aguarde o teste anterior terminar' }, { status: 429, statusText: 'x' });
    const alertas = Array.from(raiz().querySelectorAll('[role="alert"]')).map((a) => a.textContent ?? '');
    expect(alertas.join(' ')).toContain('Aguarde o teste anterior terminar');
    expect(botaoTestar()!.disabled).toBe(false);
    expect(raiz().querySelector('[data-resultado-teste]')).toBeNull();
  });

  it('CA17.6 409 (instalação mudou para nuvem): a mensagem aparece', async () => {
    await clicarEResponder({ detail: 'Esta instalação não usa o endpoint da empresa' }, { status: 409, statusText: 'x' });
    expect(texto()).toContain('Esta instalação não usa o endpoint da empresa');
  });

  it('403 (permissão retirada no meio): mostra erro, não trava', async () => {
    await clicarEResponder({ detail: 'atendimento_integracao' }, { status: 403, statusText: 'x' });
    expect(botaoTestar()!.disabled).toBe(false);
    expect(raiz().querySelectorAll('[role="alert"]').length).toBeGreaterThan(0);
  });

  it('500 com corpo que não é JSON: mensagem padrão', async () => {
    await clicarEResponder('<html>erro</html>', { status: 500, statusText: 'x' });
    expect(texto()).toContain('Não foi possível testar a integração');
    expect(raiz().querySelector('html, body')?.tagName ?? '').not.toBe('HTML');
  });

  it('sem conexão (status 0): mensagem e botão de volta', async () => {
    const h = await abrir('/docs?aba=integracao', master('ATENDIMENTO'));
    botaoTestar()!.click();
    await bombear(h, 2);
    pendentes(TESTAR)[0].error(new ProgressEvent('error'), { status: 0, statusText: '' });
    await bombear(h);
    expect(botaoTestar()!.disabled).toBe(false);
    expect(raiz().querySelectorAll('[role="alert"]').length).toBeGreaterThan(0);
  });

  it('resposta que não é objeto: mensagem de resposta inesperada', async () => {
    await clicarEResponder([true]);
    expect(texto()).toContain('Resposta inesperada do servidor ao testar a integração.');
  });

  it('novo teste limpa o resultado anterior', async () => {
    const h = await clicarEResponder({ ok: false, http_status: 500, duracao_ms: 10, acao: null, mensagens: null, motivo: null, erro: 'erro antigo' });
    expect(texto()).toContain('erro antigo');
    botaoTestar()!.click();
    await bombear(h, 2);
    expect(texto()).not.toContain('erro antigo');
    pendentes(TESTAR)[0].flush({ ok: true, http_status: 200, duracao_ms: 5, acao: 'nao_responder', mensagens: null, motivo: 'fora do horário', erro: null });
    await bombear(h);
    expect(texto()).toContain('Não responder');
  });
});
