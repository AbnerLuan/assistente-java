// Spec 13: EuService (GET /api/eu), permissaoGuard, AuthService com usuário e troca de senha, login
// com o campo Usuário. Ataque: /api/eu com formato errado, pedidos simultâneos, 401 que leva ao
// login e limpa o token, trocar_senha que prende na tela de troca, usuário sem função, e o achado do
// revisor: numa sessão de usuário, /api/eu que falha deixava eu() null e pode() liberava tudo
// (eu.service.ts:69-74 + permissao.guard.ts:85-88). O esperado é uma tela de erro com
// "Tentar de novo" e "Sair", sem abrir a tela da função nem pedir os dados dela.
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { HttpRequest, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter, withComponentInputBinding, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideMarkdown } from 'ngx-markdown';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { firstValueFrom } from 'rxjs';
import { routes } from '../app.routes';
import { authInterceptor } from './auth.interceptor';
import { AuthService, NAVEGAR_PARA_FORA } from './auth.service';
import { Eu, PerfilInstalacao, Status } from './api';
import { EuService } from './eu.service';
import { StatusService } from './status.service';
import { telaInicialDe } from './permissao.guard';

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

const AGORA = '2026-10-17T10:00:00';

function b64url(obj: unknown): string {
  return btoa(JSON.stringify(obj)).replace(/=+$/, '').replace(/\+/g, '-').replace(/\//g, '_');
}
// Um JWT com a forma do que o backend emite (a assinatura não importa ao painel)
const TOKEN_USUARIO = `${b64url({ alg: 'HS256', typ: 'JWT' })}.${b64url({ sub: 'u:4', v: 1, exp: 4102444800 })}.assinatura`;
const TOKEN_MASTER = `${b64url({ alg: 'HS256', typ: 'JWT' })}.${b64url({ sub: 'admin', exp: 4102444800 })}.assinatura`;

function usuario(permissoes: Eu['permissoes'], extra: Partial<Eu> = {}): Eu {
  return {
    tipo: 'usuario',
    id: 4,
    login: 'gestor',
    nome: 'Gestor',
    trocar_senha: false,
    perfil: 'PESSOAL',
    permissoes,
    ...extra,
  };
}

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

let http: HttpTestingController;
let pedidos: string[];
// Resposta do /api/eu: o objeto, um status de erro, ou 'pendente' (não responde)
let respostaEu: Eu | number | 'pendente' | unknown;
let retidos: Set<string>;

function configurar(opcoes: { token?: string | null; perfil?: PerfilInstalacao } = {}): void {
  localStorage.clear();
  const token = opcoes.token === undefined ? TOKEN_USUARIO : opcoes.token;
  if (token) {
    localStorage.setItem('assistente.token', token);
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  }
  pedidos = [];
  retidos = new Set();
  respostaEu = 'pendente';
  const falso = new StatusFalso();
  falso.status.set({
    evolution: { estado: 'open' },
    conversas: { total: 1, autorizadas: 1, pendentes: 0 },
    ultima_mensagem_em: AGORA,
    outro_painel: false,
    perfil: opcoes.perfil ?? 'PESSOAL',
  });
  TestBed.configureTestingModule({
    providers: [
      provideRouter(routes, withComponentInputBinding(), withRouterConfig({ paramsInheritanceStrategy: 'always' })),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideMarkdown(),
      provideSpartanHlm(),
      { provide: StatusService, useValue: falso },
      { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

function responder(r: TestRequest): void {
  const u = r.request.url;
  const m = r.request.method;
  if (u === '/api/eu') {
    pedidos.push(`${m} ${u}`);
    if (typeof respostaEu === 'number') {
      if (respostaEu === 0) return r.error(new ProgressEvent('error'), { status: 0, statusText: '' });
      return r.flush({ detail: 'erro' }, { status: respostaEu, statusText: 'x' });
    }
    return r.flush(respostaEu as Qualquer);
  }
  pedidos.push(`${m} ${u}`);
  if (m !== 'GET') return r.flush({});
  if (u === '/api/agentes') return r.flush([]);
  if (u === '/api/conversas') return r.flush([]);
  if (u === '/api/numeros') return r.flush([]);
  if (u === '/api/custos')
    return r.flush({ hoje: 0, ultimos_7_dias: 0, mes_atual: 0, periodo: null, por_dia: [], por_conversa: [], por_agente: [], por_modelo: [] });
  if (u === '/api/servicos') return r.flush([]);
  if (u === '/api/opcoes') return r.flush({ modelos: [], ferramentas: [], tipos_destino: [] });
  if (u === '/api/docs') return r.flush('# Guia\n');
  if (u === '/api/atendimento/conversas') return r.flush([]);
  if (u === '/api/atendimento/aguardando') return r.flush([]);
  if (u === '/api/usuarios') return r.flush([]);
  r.flush([]);
}

function servir(): void {
  const servivel = (x: HttpRequest<unknown>) =>
    !retidos.has(x.url) && !(x.url === '/api/eu' && respostaEu === 'pendente');
  for (const r of http.match(servivel)) {
    if (!r.cancelled) responder(r);
  }
}

// Um harness por teste: as navegações seguintes usam este
let harness: RouterTestingHarness | null = null;

async function bombear(h: RouterTestingHarness | null, voltas = 4): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    h?.detectChanges();
    app.tick();
    servir();
    await new Promise((r) => setTimeout(r, 0));
  }
  h?.detectChanges();
  app.tick();
}

async function abrir(url: string): Promise<RouterTestingHarness> {
  harness ??= await RouterTestingHarness.create();
  const h = harness;
  const router = TestBed.inject(Router);
  void router.navigateByUrl(url);
  await bombear(h, 1);
  const limite = Date.now() + 2_000;
  while ((router.currentNavigation() || !router.navigated) && Date.now() < limite) await bombear(h, 1);
  await bombear(h, 8);
  return h;
}

function url(): string {
  return TestBed.inject(Router).url;
}

function botao(texto: string): HTMLButtonElement | undefined {
  return Array.from(document.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.trim() === texto);
}

beforeEach(() => {
  harness = null;
});

afterEach(() => {
  localStorage.clear();
  document.querySelectorAll('.cdk-overlay-container').forEach((c) => (c.innerHTML = ''));
});

// ==========================================================================================
describe('Spec 13: EuService', () => {
  it('pode(): usuário com ver vê e não edita; com editar faz os dois; sem a função, nada', () => {
    configurar();
    const eu = TestBed.inject(EuService);
    eu.eu.set(usuario({ agentes: 'ver', conversas: 'editar' }));
    expect(eu.pode('agentes')).toBe(true);
    expect(eu.pode('agentes', 'editar')).toBe(false);
    expect(eu.podeEditar('conversas')).toBe(true);
    expect(eu.pode('conversas')).toBe(true);
    expect(eu.pode('custos')).toBe(false);
    expect(eu.podeEditar('custos')).toBe(false);
    expect(eu.semFuncoes()).toBe(false);
    expect(eu.master()).toBe(false);
  });

  it('pode(): nível desconhecido vindo da API não vale nada', () => {
    configurar();
    const eu = TestBed.inject(EuService);
    eu.eu.set(usuario({ agentes: 'tudo' as Qualquer, custos: null as Qualquer, servicos: '' as Qualquer }));
    expect(eu.pode('agentes')).toBe(false);
    expect(eu.pode('custos')).toBe(false);
    expect(eu.pode('servicos')).toBe(false);
  });

  it('usuário sem nenhuma função: semFuncoes', () => {
    configurar();
    const eu = TestBed.inject(EuService);
    eu.eu.set(usuario({}));
    expect(eu.semFuncoes()).toBe(true);
    eu.eu.set(usuario(undefined as Qualquer));
    expect(eu.semFuncoes()).toBe(true);
    expect(eu.pode('agentes')).toBe(false);
  });

  it('master pode tudo', () => {
    configurar({ token: TOKEN_MASTER });
    const eu = TestBed.inject(EuService);
    eu.definirMaster();
    expect(eu.master()).toBe(true);
    expect(eu.podeEditar('atendimento_exclusao')).toBe(true);
  });

  it('dois carregar() juntos fazem um pedido só, e os dois recebem o resultado', async () => {
    configurar();
    const eu = TestBed.inject(EuService);
    const a = firstValueFrom(eu.carregar());
    const b = firstValueFrom(eu.carregar());
    const reqs = http.match('/api/eu');
    expect(reqs.length).toBe(1);
    reqs[0].flush(usuario({ numeros: 'ver' }));
    expect((await a)?.login).toBe('gestor');
    expect((await b)?.login).toBe('gestor');
    expect(eu.eu()?.permissoes).toEqual({ numeros: 'ver' });
    expect(eu.carregando()).toBe(false);
  });

  for (const ruim of [[], 'texto', null, 42]) {
    it(`/api/eu com corpo ${JSON.stringify(ruim)} não vira um "eu"`, async () => {
      configurar();
      const eu = TestBed.inject(EuService);
      const p = firstValueFrom(eu.carregar());
      http.expectOne('/api/eu').flush(ruim as Qualquer);
      expect(await p).toBeNull();
      expect(eu.eu()).toBeNull();
    });
  }

  for (const status of [500, 0, 503]) {
    it(`achado do revisor: sessão de usuário com /api/eu em ${status} não libera tudo (pode() falso)`, async () => {
      configurar({ token: TOKEN_USUARIO });
      const eu = TestBed.inject(EuService);
      const p = firstValueFrom(eu.carregar());
      const req = http.expectOne('/api/eu');
      if (status === 0) req.error(new ProgressEvent('error'), { status: 0, statusText: '' });
      else req.flush({ detail: 'x' }, { status, statusText: 'x' });
      await p;
      expect(eu.pode('agentes')).toBe(false);
      expect(eu.podeEditar('numeros')).toBe(false);
    });
  }

  it('limpar() do AuthService esquece quem estava logado', () => {
    configurar();
    TestBed.inject(EuService).eu.set(usuario({ numeros: 'editar' }));
    TestBed.inject(AuthService).limpar();
    expect(TestBed.inject(EuService).eu()).toBeNull();
    expect(localStorage.getItem('assistente.token')).toBeNull();
  });
});

// ==========================================================================================
describe('Spec 13: AuthService com usuário e troca de senha', () => {
  it('login sem usuário (ou só com espaços): corpo só com a senha, sessão do administrador, sem /api/eu', async () => {
    for (const u of ['', '   ']) {
      TestBed.resetTestingModule();
      configurar({ token: null });
      const auth = TestBed.inject(AuthService);
      const p = firstValueFrom(auth.login('senha-do-dono', u));
      const req = http.expectOne('/api/auth/login');
      expect(req.request.body).toEqual({ senha: 'senha-do-dono' });
      req.flush({ token: TOKEN_MASTER, expira_em: '2100-01-01T00:00:00Z' });
      await p;
      expect(TestBed.inject(EuService).master()).toBe(true);
      http.expectNone('/api/eu');
    }
  });

  it('login com usuário: o usuário vai aparado, e o /api/eu é pedido logo depois', async () => {
    configurar({ token: null });
    const auth = TestBed.inject(AuthService);
    const p = firstValueFrom(auth.login('Senha-Boa-2026', '  Gestor  '));
    const req = http.expectOne('/api/auth/login');
    expect(req.request.body).toEqual({ usuario: 'Gestor', senha: 'Senha-Boa-2026' });
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({ token: TOKEN_USUARIO, expira_em: '2100-01-01T00:00:00Z' });
    await p;
    const eu = http.expectOne('/api/eu');
    expect(eu.request.headers.get('Authorization')).toBe(`Bearer ${TOKEN_USUARIO}`);
    eu.flush(usuario({ numeros: 'ver' }));
    expect(TestBed.inject(EuService).eu()?.tipo).toBe('usuario');
    expect(localStorage.getItem('assistente.token')).toBe(TOKEN_USUARIO);
  });

  it('login de usuário depois de uma sessão do administrador não herda o "master"', async () => {
    configurar({ token: TOKEN_MASTER });
    const euService = TestBed.inject(EuService);
    euService.definirMaster();
    const auth = TestBed.inject(AuthService);
    const p = firstValueFrom(auth.login('Senha-Boa-2026', 'gestor'));
    http.expectOne('/api/auth/login').flush({ token: TOKEN_USUARIO, expira_em: '2100-01-01T00:00:00Z' });
    await p;
    expect(euService.master()).toBe(false);
    http.expectOne('/api/eu').flush(usuario({}));
    expect(euService.pode('agentes')).toBe(false);
  });

  it('trocarSenha: manda a atual e a nova, grava a sessão nova e recarrega o /api/eu', async () => {
    configurar();
    TestBed.inject(EuService).eu.set(usuario({}, { trocar_senha: true }));
    const auth = TestBed.inject(AuthService);
    const novo = TOKEN_USUARIO + 'novo';
    const p = firstValueFrom(auth.trocarSenha('Provisoria-1', 'Senha-Nova-2026'));
    const req = http.expectOne('/api/auth/senha');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ senha_atual: 'Provisoria-1', senha_nova: 'Senha-Nova-2026' });
    req.flush({ token: novo, expira_em: '2100-01-01T00:00:00Z' });
    await p;
    expect(localStorage.getItem('assistente.token')).toBe(novo);
    const eu = http.expectOne('/api/eu');
    expect(eu.request.headers.get('Authorization')).toBe(`Bearer ${novo}`);
    eu.flush(usuario({ numeros: 'ver' }));
    expect(TestBed.inject(EuService).trocarSenha()).toBe(false);
  });
});

// ==========================================================================================
describe('Spec 13: permissaoGuard nas rotas reais', () => {
  it('com trocar_senha, qualquer tela leva à troca de senha (e o Shell nem abre)', async () => {
    configurar();
    TestBed.inject(EuService).eu.set(usuario({ agentes: 'editar' }, { trocar_senha: true }));
    for (const destino of ['/agentes', '/numeros', '/docs', '/', '/usuarios', '/sem-acesso', '/qualquer']) {
      await abrir(destino);
      expect(url(), destino).toBe('/senha');
    }
    expect(document.body.textContent).toContain('senha provisória');
    expect(botao('Sair')).toBeDefined();
  });

  it('o administrador não abre /senha (vai para a tela inicial)', async () => {
    configurar({ token: TOKEN_MASTER });
    TestBed.inject(EuService).definirMaster();
    await abrir('/senha');
    expect(url()).toBe('/conversas');
  });

  it('o administrador abre Usuários e Auditoria; o usuário com tudo em editar, não', async () => {
    configurar({ token: TOKEN_MASTER });
    TestBed.inject(EuService).definirMaster();
    await abrir('/usuarios');
    expect(url()).toBe('/usuarios');
    TestBed.resetTestingModule();
    harness = null;
    configurar();
    TestBed.inject(EuService).eu.set(
      usuario({ agentes: 'editar', conversas: 'editar', servicos: 'editar', numeros: 'editar', custos: 'ver' }),
    );
    await abrir('/usuarios');
    expect(url()).toBe('/conversas');
    await abrir('/auditoria');
    expect(url()).toBe('/conversas');
  });

  it('com o /api/eu ainda a caminho, o guard espera e decide pelo que chegou', async () => {
    configurar();
    const euService = TestBed.inject(EuService);
    void firstValueFrom(euService.carregar());
    harness = await RouterTestingHarness.create();
    const h = harness;
    void TestBed.inject(Router).navigateByUrl('/agentes');
    await bombear(h, 3);
    expect(url()).not.toBe('/agentes');
    respostaEu = usuario({ conversas: 'ver' });
    const limite = Date.now() + 2_000;
    while (TestBed.inject(Router).currentNavigation() && Date.now() < limite) await bombear(h, 1);
    await bombear(h, 4);
    expect(url()).toBe('/conversas');
    expect(pedidos.filter((p) => p === 'GET /api/agentes')).toEqual([]);
  });

  it('401 no /api/eu leva ao login e limpa o token', async () => {
    configurar();
    respostaEu = 401;
    void firstValueFrom(TestBed.inject(EuService).carregar());
    await bombear(null, 2);
    await abrir('/agentes');
    expect(url()).toBe('/login');
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(TestBed.inject(EuService).eu()).toBeNull();
  });

  it('403 numa tela (permissão tirada com o painel aberto) não derruba a sessão', async () => {
    configurar();
    TestBed.inject(EuService).eu.set(usuario({ numeros: 'ver' }));
    const h = await abrir('/numeros');
    expect(url()).toBe('/numeros');
    for (const r of http.match(() => true)) r.flush({ detail: 'numeros' }, { status: 403, statusText: 'Forbidden' });
    await bombear(h, 2);
    expect(localStorage.getItem('assistente.token')).not.toBeNull();
  });

  it('telaInicialDe: ordem do menu por perfil, Sem acesso sem função, troca de senha antes de tudo', () => {
    const pode = (eu: Eu) => (f: string) => !!(eu.permissoes as Record<string, string>)[f];
    const a = usuario({ numeros: 'ver', atendimento_sombra: 'ver' }, { perfil: 'ATENDIMENTO' });
    expect(telaInicialDe(a, 'ATENDIMENTO', pode(a) as Qualquer)).toBe('/atendimento/sombra');
    const b = usuario({ custos: 'ver' });
    expect(telaInicialDe(b, 'PESSOAL', pode(b) as Qualquer)).toBe('/custos');
    const c = usuario({});
    expect(telaInicialDe(c, 'PESSOAL', pode(c) as Qualquer)).toBe('/sem-acesso');
    const d = usuario({ agentes: 'editar' }, { trocar_senha: true });
    expect(telaInicialDe(d, 'PESSOAL', pode(d) as Qualquer)).toBe('/senha');
    // Só com admins_whatsapp (sem tela no painel): Sem acesso, e não um laço
    const e = usuario({ admins_whatsapp: 'editar' });
    expect(telaInicialDe(e, 'PESSOAL', pode(e) as Qualquer)).toBe('/sem-acesso');
  });

  it('só com admins_whatsapp (função sem tela): cai em Sem acesso sem laço de redirect', async () => {
    configurar();
    TestBed.inject(EuService).eu.set(usuario({ admins_whatsapp: 'editar' }));
    await abrir('/');
    expect(url()).toBe('/sem-acesso');
    await abrir('/agentes');
    expect(url()).toBe('/sem-acesso');
  });

  it('"Conferir de novo" em Sem acesso relê o /api/eu e leva à tela liberada', async () => {
    configurar();
    TestBed.inject(EuService).eu.set(usuario({}));
    const h = await abrir('/');
    expect(url()).toBe('/sem-acesso');
    respostaEu = usuario({ numeros: 'ver' });
    botao('Conferir de novo')!.click();
    const limite = Date.now() + 2_000;
    await bombear(h, 2);
    while (TestBed.inject(Router).currentNavigation() && Date.now() < limite) await bombear(h, 1);
    await bombear(h, 4);
    expect(url()).toBe('/numeros');
  });

  for (const status of [500, 0]) {
    it(`achado do revisor: sessão de usuário com /api/eu em ${status} mostra erro com "Tentar de novo" e "Sair", sem abrir a tela`, async () => {
      configurar({ token: TOKEN_USUARIO });
      respostaEu = status;
      // Como o provideAppInitializer faz ao abrir com sessão
      const carregado = firstValueFrom(TestBed.inject(EuService).carregar());
      await bombear(null, 2);
      await carregado;
      await abrir('/agentes');
      // Nem a tela da função abre, nem os dados dela são pedidos
      expect(url()).not.toBe('/agentes');
      expect(pedidos.filter((p) => p === 'GET /api/agentes')).toEqual([]);
      expect(botao('Tentar de novo'), 'botão Tentar de novo').toBeDefined();
      expect(botao('Sair'), 'botão Sair').toBeDefined();
    });
  }

  it('achado do revisor: depois do erro do /api/eu, "Tentar de novo" com sucesso leva à tela liberada', async () => {
    configurar({ token: TOKEN_USUARIO });
    respostaEu = 500;
    const carregado = firstValueFrom(TestBed.inject(EuService).carregar());
    await bombear(null, 2);
    await carregado;
    const h = await abrir('/agentes');
    const tentar = botao('Tentar de novo');
    expect(tentar, 'botão Tentar de novo').toBeDefined();
    respostaEu = usuario({ conversas: 'ver' });
    tentar!.click();
    const limite = Date.now() + 2_000;
    await bombear(h, 2);
    while (TestBed.inject(Router).currentNavigation() && Date.now() < limite) await bombear(h, 1);
    await bombear(h, 4);
    expect(url()).toBe('/conversas');
  });
});

// ==========================================================================================
describe('Spec 13: tela de login com Usuário', () => {
  async function digitar(sel: string, valor: string): Promise<void> {
    const i = document.querySelector<HTMLInputElement>(sel)!;
    i.value = valor;
    i.dispatchEvent(new Event('input'));
  }

  it('o campo Usuário é opcional e tem o texto de apoio ligado', async () => {
    configurar({ token: null });
    await abrir('/login');
    const campo = document.querySelector<HTMLInputElement>('input#usuario')!;
    expect(campo).not.toBeNull();
    expect(campo.required).toBe(false);
    expect(campo.getAttribute('aria-describedby')).toBe('apoio-usuario');
    expect(document.getElementById('apoio-usuario')?.textContent).toContain('administrador');
    expect(campo.autocomplete).toBe('username');
  });

  for (const [usuarioDigitado, esperado] of [
    ['gestor', 'Usuário ou senha incorretos'],
    ['', 'Senha incorreta'],
    ['   ', 'Senha incorreta'],
  ] as const) {
    it(`401 com usuário "${usuarioDigitado}": "${esperado}", sem derrubar nada`, async () => {
      configurar({ token: null });
      retidos.add('/api/auth/login');
      const h = await abrir('/login');
      if (usuarioDigitado.trim()) {
        await digitar('input#usuario', usuarioDigitado);
      } else {
        // Spec 37 (D13): sem usuário só entra o administrador, pelo link "Entrar como administrador"
        document.querySelector<HTMLButtonElement>('[data-alternar-administrador]')!.click();
        await bombear(h, 1);
      }
      await digitar('input#senha', 'Senha-Errada-1');
      await bombear(h, 1);
      document.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
      await bombear(h, 1);
      const req = http.expectOne('/api/auth/login');
      expect(req.request.body).toEqual(
        usuarioDigitado.trim() ? { usuario: usuarioDigitado, senha: 'Senha-Errada-1' } : { senha: 'Senha-Errada-1' },
      );
      req.flush({ detail: 'Usuário ou senha errados' }, { status: 401, statusText: 'Unauthorized' });
      await bombear(h, 2);
      expect(document.querySelector('[role=alert]')?.textContent ?? '').toContain(esperado);
      expect(url()).toBe('/login');
    });
  }
});

// ==========================================================================================
// Volta 1: EuService.falhou/bloqueado() e o guard. Ataque: o administrador nunca fica bloqueado;
// token adulterado no localStorage (sub trocado, payload que não é base64/JSON) não abre nada que o
// servidor não abra; e o login do administrador depois de um bloqueio desbloqueia.
describe('Spec 13 volta 1: bloqueado() e sub adulterado', () => {
  function tokenCom(payload: unknown): string {
    return `${b64url({ alg: 'HS256', typ: 'JWT' })}.${b64url(payload)}.assinatura`;
  }

  async function falharEu(status: number): Promise<void> {
    respostaEu = status;
    const p = firstValueFrom(TestBed.inject(EuService).carregar());
    await bombear(null, 2);
    await p;
  }

  for (const status of [500, 0]) {
    it(`administrador (sub admin) com /api/eu em ${status}: nunca bloqueado, abre a tela`, async () => {
      configurar({ token: TOKEN_MASTER });
      await falharEu(status);
      const eu = TestBed.inject(EuService);
      expect(eu.falhou()).toBe(true);
      expect(eu.bloqueado()).toBe(false);
      expect(eu.pode('agentes', 'editar')).toBe(true);
      await abrir('/agentes');
      expect(url()).toBe('/agentes');
    });
  }

  it('login do administrador depois de um bloqueio: falhou zera e pode tudo', async () => {
    configurar({ token: TOKEN_USUARIO });
    await falharEu(500);
    const eu = TestBed.inject(EuService);
    expect(eu.bloqueado()).toBe(true);
    const auth = TestBed.inject(AuthService);
    const p = firstValueFrom(auth.login('senha-do-dono'));
    http.expectOne('/api/auth/login').flush({ token: TOKEN_MASTER, expira_em: '2100-01-01T00:00:00Z' });
    await p;
    expect(eu.falhou()).toBe(false);
    expect(eu.bloqueado()).toBe(false);
    expect(eu.pode('numeros', 'editar')).toBe(true);
  });

  it('administrador logado com um recarregamento do /api/eu que falha (tela de Usuários): não fica trancado', async () => {
    configurar({ token: TOKEN_MASTER });
    TestBed.inject(EuService).definirMaster();
    await falharEu(500);
    expect(TestBed.inject(EuService).bloqueado()).toBe(false);
    await abrir('/numeros');
    expect(url()).toBe('/numeros');
  });

  it('sub trocado para "admin" no localStorage: o servidor recusa (401) e o painel vai ao login limpando o token', async () => {
    configurar({ token: tokenCom({ sub: 'admin', exp: 4102444800 }) });
    respostaEu = 401;
    void firstValueFrom(TestBed.inject(EuService).carregar());
    await bombear(null, 2);
    await abrir('/agentes');
    expect(url()).toBe('/login');
    expect(localStorage.getItem('assistente.token')).toBeNull();
  });

  it('sub trocado para "admin" e o /api/eu em 500: a tela abre, mas o 401 da API leva ao login', async () => {
    configurar({ token: tokenCom({ sub: 'admin', exp: 4102444800 }) });
    retidos.add('/api/agentes');
    await falharEu(500);
    const h = await abrir('/agentes');
    for (const r of http.match('/api/agentes')) {
      r.flush({ detail: 'Token inválido ou expirado' }, { status: 401, statusText: 'x' });
    }
    await bombear(h, 4);
    // Spec 40, D1: o login diz que a sessão expirou e guarda a tela de origem
    expect(url()).toBe('/login?motivo=sessao&volta=%2Fagentes');
    expect(localStorage.getItem('assistente.token')).toBeNull();
  });

  const BLOQUEIAM: [string, () => string][] = [
    ['sub u:999', () => tokenCom({ sub: 'u:999', v: 1 })],
    ['sub "u:" sozinho', () => tokenCom({ sub: 'u:' })],
  ];
  for (const [nome, token] of BLOQUEIAM) {
    it(`${nome} com /api/eu em 500: bloqueado (Sem acesso com Tentar de novo e Sair)`, async () => {
      configurar({ token: token() });
      await falharEu(500);
      expect(TestBed.inject(EuService).bloqueado()).toBe(true);
      await abrir('/numeros');
      expect(url()).toBe('/sem-acesso');
      expect(botao('Tentar de novo')).toBeDefined();
      expect(botao('Sair')).toBeDefined();
      expect(pedidos.filter((p) => p === 'GET /api/numeros')).toEqual([]);
    });
  }

  const ESQUISITOS: [string, () => string][] = [
    ['sem pontos', () => 'tok'],
    ['payload que não é base64', () => 'a.%%%.b'],
    ['payload que não é JSON', () => `a.${btoa('nao-json')}.b`],
    ['payload JSON null', () => `a.${b64url(null)}.b`],
    ['sub numérico', () => tokenCom({ sub: 4 })],
  ];
  for (const [nome, token] of ESQUISITOS) {
    it(`token ${nome}: bloqueado() não lança e fica falso (o servidor decide)`, async () => {
      configurar({ token: token() });
      await falharEu(500);
      expect(() => TestBed.inject(EuService).bloqueado()).not.toThrow();
      expect(TestBed.inject(EuService).bloqueado()).toBe(false);
    });
  }

  it('Sair na tela de bloqueio limpa a sessão e o estado de falha', async () => {
    configurar({ token: TOKEN_USUARIO });
    await falharEu(500);
    const h = await abrir('/agentes');
    expect(url()).toBe('/sem-acesso');
    botao('Sair')!.click();
    await bombear(h, 4);
    expect(url()).toBe('/login');
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(TestBed.inject(EuService).falhou()).toBe(false);
    expect(TestBed.inject(EuService).bloqueado()).toBe(false);
  });
});
