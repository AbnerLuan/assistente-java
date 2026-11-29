// QA da spec 23 (painel), CA23.2: a casca trata /usuarios, /auditoria e /docs como design system
// (com query, fragmento e barra no fim, inclusive /docs?aba=integracao#x) nos dois perfis;
// /usuariosx, /docsx, /auditoriax, /conversas, /agentes, /servicos e /custos continuam legadas; as
// rotas das specs 20 a 22, os guards (master em Usuários e Auditoria, Documentação livre) e os title
// não mudam. CA23.28 pelas fontes: lint:css cobre os .css novos, só caminhos que existem, e cada .css
// novo abaixo de 4 kB.
// StatusService e AguardandoService falsos; nenhuma rede.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { Route, Router, provideRouter } from '@angular/router';
import { AguardandoService } from '../atendimento/aguardando.service';
import { CadastrosAguardandoService } from '../equipe/cadastros-aguardando.service';
import { CadastrosAguardandoFalso } from '../test/cadastros-aguardando-falso';
import { routes } from '../app.routes';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Eu, PerfilInstalacao, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { Shell } from './shell';

@Component({ template: '<p data-tela>tela</p>' })
class Vazio {}

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

class AguardandoFalso {
  readonly total = signal<number | null>(null);
  readonly temFila = signal(false);
  readonly acompanhar = vi.fn();
}

let falso: StatusFalso;

function status(perfil: PerfilInstalacao): Status {
  return { evolution: { estado: 'open' }, conversas: { total: 0, autorizadas: 0, pendentes: 0 }, ultima_mensagem_em: null, perfil } as Status;
}

async function estabilizar(f: ComponentFixture<unknown>): Promise<void> {
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
}

async function abrir(url: string, perfil: PerfilInstalacao | null): Promise<ComponentFixture<Shell>> {
  if (perfil) falso.status.set(status(perfil));
  await TestBed.inject(Router).navigateByUrl(url);
  const f = TestBed.createComponent(Shell);
  await estabilizar(f);
  return f;
}

function legado(f: ComponentFixture<unknown>): boolean {
  return (f.nativeElement as HTMLElement).querySelector('main')!.classList.contains('shell__conteudo--legado');
}

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  falso = new StatusFalso();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: falso },
      { provide: AguardandoService, useValue: new AguardandoFalso() },
      { provide: CadastrosAguardandoService, useValue: new CadastrosAguardandoFalso() },
      { provide: NAVEGAR_PARA_FORA, useValue: vi.fn() },
    ],
  });
  TestBed.inject(EuService).eu.set({ tipo: 'master', id: null, login: null, nome: 'Administrador', trocar_senha: false, permissoes: {} } as Eu);
});

afterEach(() => localStorage.clear());

const NOVAS = [
  '/usuarios',
  '/usuarios/',
  '/usuarios?x=1',
  '/usuarios#lista',
  '/auditoria',
  '/auditoria/',
  '/auditoria?usuario=master&desde=2026-10-01',
  '/auditoria#fim',
  '/docs',
  '/docs/',
  '/docs?aba=integracao',
  '/docs?aba=integracao#x',
  '/docs#integracao-tecnica',
  '/docs?aba=guia&aba=integracao',
];

// Spec 24b: /conversas e /custos saíram do legado; ficam as vizinhas.
const LEGADAS = ['/usuariosx', '/docsx', '/auditoriax', '/usuarios-x', '/conversasx', '/'];
// Spec 24a: /agentes e /servicos saíram do legado (design system, só no PESSOAL).
const LEGADAS_SO_PESSOAL = ['/custosx'];
const DS_SO_PESSOAL = ['/agentes', '/servicos'];
const DS_ANTERIORES = ['/numeros', '/atendimento', '/atendimento/12', '/atendimento/indicadores', '/atendimento/sombra', '/atendimento/aguardando'];

describe('CA23.2 casca: Usuários, Auditoria e Documentação no design system', () => {
  for (const perfil of ['PESSOAL', 'ATENDIMENTO'] as PerfilInstalacao[]) {
    for (const url of NOVAS) {
      it(`test_ca23_2_design_system ${perfil} ${url}`, async () => {
        const f = await abrir(url, perfil);
        expect(legado(f)).toBe(false);
        f.destroy();
      });
    }
    for (const url of perfil === 'PESSOAL' ? [...LEGADAS, ...LEGADAS_SO_PESSOAL] : LEGADAS) {
      it(`test_ca23_2_legada ${perfil} ${url}`, async () => {
        const f = await abrir(url, perfil);
        expect(legado(f)).toBe(true);
        f.destroy();
      });
    }
  }

  for (const url of DS_SO_PESSOAL) {
    it(`spec 24a: PESSOAL ${url} no design system`, async () => {
      const f = await abrir(url, 'PESSOAL');
      expect(legado(f)).toBe(false);
      f.destroy();
    });
  }

  for (const url of DS_ANTERIORES) {
    it(`test_ca23_2_specs_20_a_22_continuam ${url}`, async () => {
      const f = await abrir(url, url.startsWith('/atendimento') ? 'ATENDIMENTO' : 'PESSOAL');
      expect(legado(f)).toBe(false);
      f.destroy();
    });
  }

  it('test_ca23_2_antes_do_perfil_chegar_as_tres_ja_sao_design_system', async () => {
    for (const url of ['/usuarios', '/auditoria', '/docs?aba=integracao']) {
      const f = await abrir(url, null);
      expect(legado(f), url).toBe(false);
      f.destroy();
    }
  });

  it('test_ca23_2_ida_e_volta_no_pessoal_troca_a_classe_sem_resto', async () => {
    const f = await abrir('/conversas', 'PESSOAL');
    for (const [url, esperado] of [
      ['/usuarios', false],
      ['/agentes', false],
      ['/auditoria', false],
      ['/custos', false],
      ['/docs?aba=integracao#x', false],
      ['/docsx', true],
      ['/usuarios/', false],
      ['/servicos', false],
      ['/conversas', false],
    ] as [string, boolean][]) {
      await TestBed.inject(Router).navigateByUrl(url);
      await estabilizar(f);
      expect(legado(f), url).toBe(esperado);
    }
    f.destroy();
  });
});

describe('CA23.2 rotas, guards e títulos (app.routes.ts real)', () => {
  const filhos = (): Route[] => routes.find((r) => r.path === '' && r.children)!.children!;

  it('test_ca23_2_usuarios_e_auditoria_so_do_administrador_docs_livre', () => {
    const por = (p: string) => filhos().find((r) => r.path === p)!;
    expect(por('usuarios').title).toBe('Usuários');
    expect(por('usuarios').data).toEqual({ master: true });
    expect(por('auditoria').title).toBe('Auditoria');
    expect(por('auditoria').data).toEqual({ master: true });
    expect(por('docs').title).toBe('Documentação');
    expect(por('docs').data).toBeUndefined();
    expect(por('docs').canActivate).toBeUndefined();
    for (const p of ['usuarios', 'auditoria', 'docs']) {
      expect(por(p).children, p).toBeUndefined();
      expect(typeof por(p).loadComponent, p).toBe('function');
    }
    // Filhas do Shell, com os guards da casca
    const shell = routes.find((r) => r.path === '' && r.children)!;
    expect(shell.canActivate?.length).toBeGreaterThan(0);
    expect(shell.canActivateChild?.length).toBe(2);
  });

  it('test_ca23_2_rotas_das_specs_20_a_22_com_os_titulos_de_hoje', () => {
    const raiz = new Map(routes.map((r) => [r.path, r] as [string | undefined, Route]));
    expect(raiz.get('login')?.title).toBe('Entrar');
    expect(raiz.get('entrar')?.title).toBe('Entrar');
    expect(raiz.get('senha')?.title).toBe('Trocar senha');
    expect(raiz.get('sem-acesso')?.title).toBe('Sem acesso');
    const por = (p: string) => filhos().find((r) => r.path === p);
    expect(por('numeros')?.title).toBe('Números');
    // Spec 38: a exigência saiu do pai e foi para a lista (filha de path ''); a página do número aceita Números
    // ou o acesso antigo à configuração
    const filhasDeNumeros = por('numeros')?.children ?? [];
    expect(filhasDeNumeros.find((r) => r.path === '')?.data).toEqual({ funcoes: ['numeros'] });
    expect(filhasDeNumeros.find((r) => r.path === ':numeroId')?.data).toEqual({
      funcoes: ['numeros', 'atendimento_config', 'atendimento_bloqueios'],
    });
  });
});

// ------------------------------------------------------------------------------------------
async function fontes(): Promise<{ ler: (r: string) => string | null; tamanho: (r: string) => number; listar: (r: string) => string[] }> {
  const fs = (await import(/* @vite-ignore */ 'node:' + 'fs')) as {
    readFileSync(p: string, enc: string): string;
    existsSync(p: string): boolean;
    readdirSync(p: string): string[];
    statSync(p: string): { size: number };
  };
  const path = (await import(/* @vite-ignore */ 'node:' + 'path')) as { resolve(...p: string[]): string };
  const cwd = (globalThis as unknown as { process: { cwd(): string } }).process.cwd();
  const base = [cwd, path.resolve(cwd, 'frontend')].find((b) => fs.existsSync(path.resolve(b, 'package.json')) && fs.existsSync(path.resolve(b, 'src/app')))!;
  return {
    ler: (r) => (fs.existsSync(path.resolve(base, r)) ? fs.readFileSync(path.resolve(base, r), 'utf8') : null),
    tamanho: (r) => fs.statSync(path.resolve(base, r)).size,
    listar: (r) => (fs.existsSync(path.resolve(base, r)) ? fs.readdirSync(path.resolve(base, r)) : []),
  };
}

describe('CA23.28 lint:css e orçamento dos .css novos (fontes)', () => {
  it('test_ca23_28_lint_css_cobre_as_tres_pastas_sem_allow_empty_input', async () => {
    const { ler, listar } = await fontes();
    const script = (JSON.parse(ler('package.json')!) as { scripts: Record<string, string> }).scripts['lint:css'];
    expect(script).not.toContain('--allow-empty-input');
    const caminhos = Array.from(script.matchAll(/"([^"]+)"/g)).map((m) => m[1]);
    for (const pasta of ['usuarios', 'auditoria', 'docs']) {
      expect(caminhos, pasta).toContain(`src/app/${pasta}/**/*.css`);
      // Só caminhos que existem: cada glob novo tem ao menos um .css
      expect(listar(`src/app/${pasta}`).filter((a) => a.endsWith('.css')).length, pasta).toBeGreaterThan(0);
    }
  });

  it('test_ca23_28_cada_css_novo_abaixo_de_4_kb_e_so_com_tokens', async () => {
    const { ler, tamanho } = await fontes();
    for (const css of [
      'src/app/usuarios/usuarios.page.css',
      'src/app/auditoria/auditoria.page.css',
      'src/app/docs/docs.page.css',
      'src/app/docs/docs-markdown.css',
    ]) {
      expect(ler(css), css).not.toBeNull();
      expect(tamanho(css), css).toBeLessThan(4096);
      const conteudo = ler(css)!.replace(/\/\*[\s\S]*?\*\//g, '');
      expect(conteudo, `${css}: cor literal`).not.toMatch(/#[0-9a-f]{3,8}\b|\brgba?\(|\bhsla?\(/i);
      expect(conteudo, `${css}: token legado`).not.toMatch(/--otz-p-/);
      // px literal só em media query
      const semMedia = conteudo.replace(/@media[^{]*\{/g, '{');
      expect(semMedia, `${css}: px literal`).not.toMatch(/\d+px/);
    }
  });
});
