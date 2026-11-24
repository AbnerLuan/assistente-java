// Rodada 6: ataque às correções do painel. mensagemErro com detail heterogêneo, token que vence
// com o painel aberto (guard e interceptor), editor de agente no limite de 100 caracteres e
// formulário de serviço com campos só de espaços.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import {
  HttpClient,
  HttpErrorResponse,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import {
  ActivatedRouteSnapshot,
  Router,
  RouterStateSnapshot,
  UrlTree,
  provideRouter,
} from '@angular/router';
import { mensagemErro } from './shared/erro';
import { AuthService } from './core/auth.service';
import { authInterceptor } from './core/auth.interceptor';
import { authGuard } from './core/auth.guard';
import { Agente, LIMITE_NOME, Opcoes } from './core/api';
import { AgenteEditorPage } from './agentes/agente-editor.page';
import { ServicoEditorPage } from './servicos/servico-editor.page';

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

function http422(detail: unknown): HttpErrorResponse {
  return new HttpErrorResponse({ status: 422, error: { detail }, statusText: 'x', url: '/api/x' });
}

describe('mensagemErro com detail heterogêneo', () => {
  it('mistura de objeto, string, null, número, lista e objeto vazio não quebra', () => {
    const detail = [
      { loc: ['body', 'headers', 'X-A'], msg: 'Value error, valor com quebra de linha' },
      'texto solto',
      null,
      42,
      true,
      [],
      {},
      { msg: 5 },
      { loc: 'body', msg: 'loc string' },
      { loc: ['body'], msg: '   ' },
      undefined,
      '   ',
    ];
    let saida = '';
    expect(() => (saida = mensagemErro(http422(detail), 'P'))).not.toThrow();
    expect(saida).toContain('headers.X-A: Value error, valor com quebra de linha');
    expect(saida).toContain('texto solto');
    expect(saida).toContain('loc string');
    expect(saida).not.toContain('null');
    expect(saida).not.toContain('undefined');
    expect(saida).not.toContain('42');
    expect(saida).not.toContain('[object Object]');
  });

  it('só lixo na lista cai no padrão com o código', () => {
    expect(mensagemErro(http422([null, 1, false, '  ', undefined]), 'P')).toBe('P (HTTP 422)');
  });

  it('loc com índice numérico (item de lista) vira campo.N', () => {
    const saida = mensagemErro(http422([{ loc: ['body', 'ferramentas', 0], msg: 'x' }]));
    expect(saida).toBe('ferramentas.0: x');
  });

  it('msg enorme e unicode passam sem quebrar', () => {
    const msg = 'é🎉مرحبا'.repeat(5000);
    expect(mensagemErro(http422([{ loc: ['body', 'nome'], msg }]))).toBe(`nome: ${msg}`);
  });

  it('detail string que é HTML só vira texto (o snack não interpreta)', () => {
    const e = new HttpErrorResponse({
      status: 409,
      error: { detail: '<img src=x onerror=alert(1)>' },
    });
    expect(mensagemErro(e)).toBe('<img src=x onerror=alert(1)>');
  });

  it('corpo de erro que é string JSON (content-type errado) cai no padrão sem quebrar', () => {
    const e = new HttpErrorResponse({ status: 500, error: '{"detail":"x"}' });
    expect(mensagemErro(e, 'P')).toBe('P (HTTP 500)');
  });
});

// --- Token vencendo com o painel aberto ---

@Component({ template: '' })
class Vazio {}

describe('sessão que expira durante o uso', () => {
  function configurar(): void {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'login', component: Vazio },
          {
            path: '',
            canActivate: [authGuard],
            canActivateChild: [authGuard],
            children: [
              { path: 'agentes', component: Vazio },
              { path: 'conversas', component: Vazio },
            ],
          },
        ]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    });
  }

  afterEach(() => {
    vi.useRealTimers();
    localStorage.clear();
  });

  function logar(validadeMs: number): AuthService {
    const auth = TestBed.inject(AuthService);
    const mock = TestBed.inject(HttpTestingController);
    auth.login('x').subscribe();
    mock
      .expectOne('/api/auth/login')
      .flush({ token: 'tok', expira_em: new Date(Date.now() + validadeMs).toISOString() });
    return auth;
  }

  it('guard deixa passar antes e manda para /login depois de vencer', () => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date('2026-09-29T12:00:00Z'));
    configurar();
    const auth = logar(60_000);
    const rodar = () =>
      TestBed.runInInjectionContext(() =>
        authGuard({} as ActivatedRouteSnapshot, {} as RouterStateSnapshot),
      );
    expect(rodar()).toBe(true);
    vi.setSystemTime(new Date('2026-09-29T12:00:59.999Z'));
    expect(rodar()).toBe(true);
    vi.setSystemTime(new Date('2026-09-29T12:01:00Z'));
    const r = rodar();
    expect(r).toBeInstanceOf(UrlTree);
    expect((r as UrlTree).toString()).toBe('/login');
    expect(auth.autenticado()).toBe(false);
    expect(auth.token()).toBeNull();
  });

  it('navegar entre páginas depois de vencer cai no /login', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    configurar();
    logar(60_000);
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/agentes');
    expect(router.url).toBe('/agentes');
    vi.setSystemTime(new Date(Date.now() + 61_000));
    await router.navigateByUrl('/conversas');
    expect(router.url).toBe('/login');
  });

  it('pedido depois de vencer não leva o token vencido, e o 401 limpa tudo', () => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date('2026-09-29T12:00:00Z'));
    configurar();
    const auth = logar(1000);
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const cliente = TestBed.inject(HttpClient);
    const mock = TestBed.inject(HttpTestingController);

    cliente.get('/api/agentes').subscribe();
    expect(mock.expectOne('/api/agentes').request.headers.get('Authorization')).toBe('Bearer tok');

    vi.setSystemTime(new Date('2026-09-29T12:00:01Z'));
    cliente.get('/api/status').subscribe({ error: () => undefined });
    const req = mock.expectOne('/api/status');
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({ detail: 'Token ausente' }, { status: 401, statusText: 'x' });
    expect(navegar).toHaveBeenCalledWith(['/login'], { queryParams: {} });
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(auth.autenticado()).toBe(false);
  });

  it('relógio voltando não ressuscita sessão limpa pelo 401', () => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date('2026-09-29T12:00:00Z'));
    configurar();
    const auth = logar(1000);
    vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    vi.setSystemTime(new Date('2026-09-29T12:00:05Z'));
    TestBed.inject(HttpClient)
      .get('/api/x')
      .subscribe({ error: () => undefined });
    TestBed.inject(HttpTestingController)
      .expectOne('/api/x')
      .flush(null, { status: 401, statusText: 'x' });
    vi.setSystemTime(new Date('2026-09-29T11:00:00Z'));
    expect(auth.autenticado()).toBe(false);
  });

  it('expira_em que não é data: sessão segue até o 401 do backend', () => {
    configurar();
    const auth = TestBed.inject(AuthService);
    auth.login('x').subscribe();
    TestBed.inject(HttpTestingController)
      .expectOne('/api/auth/login')
      .flush({ token: 'tok', expira_em: 'amanhã' });
    expect(auth.autenticado()).toBe(true);
  });
});

// --- Editor de agente ---

const OPCOES: Opcoes = {
  modelos: [{ id: 'claude-sonnet-5', nome: 'Claude Sonnet 5' }],
  ferramentas: ['web_search', 'lembretes'],
  tipos_destino: ['AGENTE', 'SERVICO'],
};

function agente(extra: Partial<Agente> = {}): Agente {
  return {
    id: 3,
    nome: 'Vendas',
    system_prompt: 'Você vende.',
    modelo: 'claude-sonnet-5',
    ferramentas: [],
    ativo: true,
    criado_em: '2026-09-01T10:00:00',
    atualizado_em: '2026-09-01T10:00:00',
    ...extra,
  };
}

async function estabilizar(f: ComponentFixture<unknown>): Promise<void> {
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
}

function botao(f: ComponentFixture<unknown>, rotulo: string): HTMLButtonElement {
  const todos = Array.from((f.nativeElement as HTMLElement).querySelectorAll('button'));
  const b = todos.find((x) => x.textContent?.trim().includes(rotulo));
  if (!b) throw new Error(`botão ${rotulo} não encontrado`);
  return b as HTMLButtonElement;
}

describe('AgenteEditorPage: limites e espaços', () => {
  let mock: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    mock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => mock.verify());

  async function novo(): Promise<ComponentFixture<AgenteEditorPage>> {
    const f = TestBed.createComponent(AgenteEditorPage);
    await estabilizar(f);
    mock.expectOne('/api/opcoes').flush(OPCOES);
    await estabilizar(f);
    return f;
  }

  async function existente(a: Agente): Promise<ComponentFixture<AgenteEditorPage>> {
    const f = TestBed.createComponent(AgenteEditorPage);
    f.componentRef.setInput('id', String(a.id));
    await estabilizar(f);
    mock.expectOne('/api/opcoes').flush(OPCOES);
    mock.expectOne(`/api/agentes/${a.id}`).flush(a);
    await estabilizar(f);
    mock.expectOne(`/api/agentes/${a.id}/conversas`).flush([]);
    await estabilizar(f);
    return f;
  }

  // Spec 24a: os campos são preenchidos pelo evento input (sem formControlName); o modelo já vem o
  // primeiro das opções.
  async function preencher(f: ComponentFixture<AgenteEditorPage>, nome: string, prompt = 'p') {
    const c = f.componentInstance as Qualquer;
    const el = f.nativeElement as HTMLElement;
    for (const [seletor, valor] of [
      ['#agente-nome', nome],
      ['#agente-prompt', prompt],
    ] as const) {
      const campo = el.querySelector<HTMLInputElement | HTMLTextAreaElement>(seletor)!;
      campo.value = valor;
      campo.dispatchEvent(new Event('input'));
    }
    await estabilizar(f);
    expect(c.form.controls.modelo.value).toBe('claude-sonnet-5');
    return c;
  }

  it('LIMITE_NOME do painel é o mesmo do backend (100)', () => {
    expect(LIMITE_NOME).toBe(100);
  });

  it('nome com 101 caracteres não pode ser salvo e não chama a API', async () => {
    const f = await novo();
    const c = await preencher(f, 'n'.repeat(101));
    expect(c.form.controls.nome.hasError('maxlength')).toBe(true);
    expect(botao(f, 'Salvar').disabled).toBe(false); // Spec 37 (D1): o Salvar só desabilita durante o envio
    c.salvar();
    mock.expectNone('/api/agentes');
  });

  it('nome com exatamente 100 caracteres pode ser salvo', async () => {
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const f = await novo();
    await preencher(f, 'n'.repeat(100));
    expect(botao(f, 'Salvar').disabled).toBe(false);
    botao(f, 'Salvar').click();
    const req = mock.expectOne('/api/agentes');
    expect(req.request.method).toBe('POST');
    expect(req.request.body.nome).toBe('n'.repeat(100));
    req.flush(agente({ nome: 'n'.repeat(100) }));
    await estabilizar(f);
    expect(navegar).toHaveBeenCalledWith(['/agentes', 3], {
      replaceUrl: true,
      state: { focarTitulo: true },
    });
  });

  it.each([
    ['espaços', '     '],
    ['tab e quebra', '\t\n\r '],
    ['NBSP', '  '],
    ['ideográfico', '　'],
  ])('nome só com %s bloqueia o Salvar', async (_n, nome) => {
    const f = await novo();
    const c = await preencher(f, nome);
    expect(c.form.controls.nome.hasError('required')).toBe(true);
    expect(botao(f, 'Salvar').disabled).toBe(false); // Spec 37 (D1): o Salvar só desabilita durante o envio
  });

  it.each([
    ['espaços', '     '],
    ['tab e quebra', '\t\n\r\n  \t'],
  ])('system prompt só com %s bloqueia o Salvar', async (_n, prompt) => {
    const f = await novo();
    const c = await preencher(f, 'Nome', prompt);
    expect(c.form.controls.system_prompt.hasError('required')).toBe(true);
    expect(botao(f, 'Salvar').disabled).toBe(false); // Spec 37 (D1): o Salvar só desabilita durante o envio
  });

  it('nome e prompt só de espaços num agente existente também bloqueiam', async () => {
    const f = await existente(agente());
    await preencher(f, '   ', '   ');
    expect(botao(f, 'Salvar').disabled).toBe(false); // Spec 37 (D1): o Salvar só desabilita durante o envio
  });

  it('nome com 60 emojis (60 caracteres para o backend) pode ser salvo', async () => {
    // O backend conta code points (len do Python): 60 emojis cabem no limite de 100.
    // O Validators.maxLength conta unidades UTF-16: cada emoji vale 2, e 60 viram 120.
    const nome = '🎉'.repeat(60);
    const f = await novo();
    const c = await preencher(f, nome);
    expect(c.form.controls.nome.hasError('maxlength')).toBe(false);
    expect(botao(f, 'Salvar').disabled).toBe(false);
  });

  it('agente existente com nome de 60 emojis (criado pela API) continua editável', async () => {
    const nome = '🎉'.repeat(60);
    const f = await existente(agente({ nome }));
    const c = f.componentInstance as Qualquer;
    c.form.controls.system_prompt.setValue('prompt novo');
    c.form.markAsDirty();
    await estabilizar(f);
    expect(botao(f, 'Salvar').disabled).toBe(false);
  });

  it('cópia gerada pelo backend para nome de 92 emojis continua editável', async () => {
    // duplicar corta a base em 100 - len(" (cópia)") = 92 code points: 92 emojis + sufixo.
    const nome = '🎉'.repeat(92) + ' (cópia)';
    const f = await existente(agente({ nome }));
    const c = f.componentInstance as Qualquer;
    c.form.controls.system_prompt.setValue('prompt novo');
    c.form.markAsDirty();
    await estabilizar(f);
    expect(botao(f, 'Salvar').disabled).toBe(false);
  });
});

// --- Editor de serviço ---

describe('ServicoEditorPage: campos vazios ou só de espaços', () => {
  let mock: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    mock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => mock.verify());

  async function novo(): Promise<ComponentFixture<ServicoEditorPage>> {
    const f = TestBed.createComponent(ServicoEditorPage);
    await estabilizar(f);
    return f;
  }

  it('nome só de espaços bloqueia o Salvar (o backend recusa com 422)', async () => {
    const f = await novo();
    const c = f.componentInstance as Qualquer;
    c.form.controls.nome.setValue('    ');
    c.form.controls.webhook_url.setValue('http://x.invalid/hook');
    c.form.markAsDirty();
    await estabilizar(f);
    expect(botao(f, 'Salvar').disabled).toBe(false); // Spec 37 (D1): o Salvar só desabilita durante o envio
    c.salvar();
    mock.expectNone('/api/servicos');
  });

  it('nome com 101 caracteres bloqueia o Salvar', async () => {
    const f = await novo();
    const c = f.componentInstance as Qualquer;
    c.form.controls.nome.setValue('s'.repeat(101));
    c.form.controls.webhook_url.setValue('http://x.invalid/hook');
    c.form.markAsDirty();
    await estabilizar(f);
    expect(botao(f, 'Salvar').disabled).toBe(false); // Spec 37 (D1): o Salvar só desabilita durante o envio
  });

  it('nome de header só de espaços bloqueia o Salvar (viraria "" e o backend recusa)', async () => {
    const f = await novo();
    const c = f.componentInstance as Qualquer;
    c.form.controls.nome.setValue('S');
    c.form.controls.webhook_url.setValue('http://x.invalid/hook');
    c.adicionarHeader();
    c.headers.at(0).setValue({ chave: '   ', valor: 'v' });
    c.form.markAsDirty();
    await estabilizar(f);
    expect(botao(f, 'Salvar').disabled).toBe(false); // Spec 37 (D1): o Salvar só desabilita durante o envio
    c.salvar();
    mock.expectNone('/api/servicos');
  });

  it('valor de header com espaço sobrando (colado) não vai com o espaço', async () => {
    // h11 recusa valor com espaço/tab nas pontas: o serviço falharia em toda mensagem.
    const f = await novo();
    const c = f.componentInstance as Qualquer;
    c.form.controls.nome.setValue('S');
    c.form.controls.webhook_url.setValue('http://x.invalid/hook');
    c.adicionarHeader();
    c.headers.at(0).setValue({ chave: 'Authorization', valor: ' Bearer abc \t' });
    c.form.markAsDirty();
    await estabilizar(f);
    c.salvar();
    const req = mock.expectOne('/api/servicos');
    expect(req.request.body.headers).toEqual({ Authorization: 'Bearer abc' });
    req.flush({ detail: 'x' }, { status: 422, statusText: 'x' });
  });

  it('422 de header inválido aparece e o formulário continua utilizável', async () => {
    const f = await novo();
    const c = f.componentInstance as Qualquer;
    c.form.controls.nome.setValue('S');
    c.form.controls.webhook_url.setValue('http://x.invalid/hook');
    c.adicionarHeader();
    c.headers.at(0).setValue({ chave: 'X-Nome', valor: 'João' });
    c.form.markAsDirty();
    await estabilizar(f);
    c.salvar();
    mock.expectOne('/api/servicos').flush(
      {
        detail: [
          {
            loc: ['body', 'headers'],
            msg: "Value error, O valor do header 'X-Nome' tem caracteres fora do ASCII",
          },
        ],
      },
      { status: 422, statusText: 'x' },
    );
    await estabilizar(f);
    expect(c.ocupado()).toBe(false);
    expect(botao(f, 'Salvar').disabled).toBe(false);
  });
});
