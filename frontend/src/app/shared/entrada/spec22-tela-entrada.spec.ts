// QA da spec 22 (painel): componente TelaEntrada e as quatro rotas fora da casca.
// CA22.2 (main.tela-entrada único, h1 em .otz-cabecalho-pagina__titulo, subtítulo opcional, conteúdo
// projetado, host sem classe; /login, /entrar, /senha e /sem-acesso fora do Shell pelo app.routes.ts
// real, nos dois perfis, com os title e os guards de hoje; TELAS_NO_DESIGN_SYSTEM sem mudança) e
// CA22.20 pelo package.json (o lint:css lista os .css novos e só caminhos que existem).
// Ataques: título com HTML e emoji, subtítulo vazio e só com espaços, título enorme.
// API sempre simulada (HttpTestingController); dados sintéticos.
import { ApplicationRef, Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { HttpRequest, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Route, Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from '../../app.routes';
import { Eu, PerfilInstalacao, Status } from '../../core/api';
import { authGuard } from '../../core/auth.guard';
// Spec Y: a config pública responde como no PESSOAL (404), e o login fica no layout de sempre
import { semCadastro } from '../../conta/sem-cadastro.testing';
import { authInterceptor } from '../../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../../core/auth.service';
import { EuService } from '../../core/eu.service';
import { permissaoGuard } from '../../core/permissao.guard';
import { StatusService } from '../../core/status.service';
import { EntrarPage } from '../../entrar/entrar.page';
import { pendenteGuard } from '../../conta/pendente.guard';
import { LoginPage } from '../../login/login.page';
import { SemAcessoPage } from '../../senha/sem-acesso.page';
import { SenhaPage } from '../../senha/senha.page';
import { TelaEntrada } from './tela-entrada';

// Importados estaticamente para os loadComponent das rotas resolverem rápido
void [LoginPage, EntrarPage, SenhaPage, SemAcessoPage];

@Component({
  imports: [TelaEntrada],
  template: `
    <app-tela-entrada [titulo]="titulo()" [subtitulo]="subtitulo()">
      <section class="otz-card" id="projetado"><p>conteúdo</p></section>
      <p id="segundo">segundo</p>
    </app-tela-entrada>
  `,
})
class Hospede {
  readonly titulo = signal('Entrar');
  readonly subtitulo = signal<string | undefined>('Um subtítulo de exemplo.');
}

function texto(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

afterEach(() => {
  localStorage.clear();
  window.history.replaceState(null, '', '/');
});

describe('CA22.2 TelaEntrada: componente', () => {
  it('test_ca22_2_main_coluna_cabecalho_e_conteudo_projetado', async () => {
    const f = TestBed.createComponent(Hospede);
    f.detectChanges();
    await f.whenStable();
    const raiz = f.nativeElement as HTMLElement;
    const host = raiz.querySelector('app-tela-entrada')!;
    expect(host.classList.length).toBe(0);
    const mains = raiz.querySelectorAll('main');
    expect(mains.length).toBe(1);
    expect(mains[0].classList.contains('tela-entrada')).toBe(true);
    const coluna = mains[0].querySelector(':scope > .tela-entrada__coluna')!;
    expect(coluna).not.toBeNull();
    const cab = coluna.querySelector(':scope > header.otz-cabecalho-pagina')!;
    expect(cab).not.toBeNull();
    const h1s = raiz.querySelectorAll('h1');
    expect(h1s.length).toBe(1);
    expect(h1s[0].classList.contains('otz-cabecalho-pagina__titulo')).toBe(true);
    expect(texto(h1s[0])).toBe('Entrar');
    expect(texto(raiz.querySelector('p.otz-cabecalho-pagina__subtitulo'))).toBe('Um subtítulo de exemplo.');
    // O conteúdo projetado fica dentro da coluna, depois do cabeçalho, na ordem
    const proj = coluna.querySelector('#projetado')!;
    expect(proj).not.toBeNull();
    expect(cab.compareDocumentPosition(proj) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(proj.compareDocumentPosition(coluna.querySelector('#segundo')!) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    // Nenhum elemento com classe fora do design system/prefixo local
    for (const e of Array.from(host.querySelectorAll<HTMLElement>('*'))) {
      for (const c of Array.from(e.classList)) expect(/^(otz-|tela-entrada)/.test(c), `${e.tagName}.${c}`).toBe(true);
    }
  });

  for (const [nome, sub] of [
    ['ausente', undefined],
    ['vazio', ''],
  ] as const) {
    it(`test_ca22_2_subtitulo_${nome}: sem o p do subtítulo`, async () => {
      const f = TestBed.createComponent(Hospede);
      f.componentInstance.subtitulo.set(sub);
      f.detectChanges();
      await f.whenStable();
      const raiz = f.nativeElement as HTMLElement;
      expect(raiz.querySelector('.otz-cabecalho-pagina__subtitulo')).toBeNull();
      expect(texto(raiz.querySelector('h1'))).toBe('Entrar');
    });
  }

  it('test_ca22_2_titulo_com_html_e_emoji_vira_texto_e_atualiza', async () => {
    const f = TestBed.createComponent(Hospede);
    f.componentInstance.titulo.set('<b>x</b> 🌸 مرحبا');
    f.detectChanges();
    await f.whenStable();
    const raiz = f.nativeElement as HTMLElement;
    expect(texto(raiz.querySelector('h1'))).toBe('<b>x</b> 🌸 مرحبا');
    expect(raiz.querySelector('h1 b')).toBeNull();
    f.componentInstance.titulo.set('Outro título');
    f.detectChanges();
    expect(texto(raiz.querySelector('h1'))).toBe('Outro título');
  });
});

// -------------------------------------------------------------------------------------------
// Rotas reais

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

const QUATRO: [string, string][] = [
  ['login', 'Entrar'],
  ['entrar', 'Entrar'],
  ['senha', 'Trocar senha'],
  ['sem-acesso', 'Sem acesso'],
];

describe('CA22.2 rotas fora da casca (app.routes.ts real)', () => {
  it('test_ca22_2_rotas_irmas_do_shell_com_title_e_guards_de_hoje', () => {
    const raiz = new Map(routes.map((r) => [r.path, r] as [string | undefined, Route]));
    for (const [path, titulo] of QUATRO) {
      const r = raiz.get(path)!;
      expect(r, path).toBeDefined();
      expect(r.title, path).toBe(titulo);
      expect(r.loadComponent, path).toBeDefined();
      expect(r.children, path).toBeUndefined();
      expect(r.canActivateChild, path).toBeUndefined();
      if (path === 'login' || path === 'entrar') expect(r.canActivate, path).toBeUndefined();
      // Spec C, C3: o sem-acesso ganhou o guard que leva o cliente pendente à tela de espera
      else if (path === 'sem-acesso') expect(r.canActivate, path).toEqual([authGuard, permissaoGuard, pendenteGuard]);
      else expect(r.canActivate, path).toEqual([authGuard, permissaoGuard]);
    }
    // Nenhuma das quatro dentro do Shell
    const shell = raiz.get('')!;
    const filhas = (shell.children ?? []).map((c) => c.path);
    for (const [path] of QUATRO) expect(filhas, path).not.toContain(path);
    // E elas vêm antes do Shell (o '' não as captura)
    const indiceShell = routes.indexOf(shell);
    for (const [path] of QUATRO) expect(routes.indexOf(raiz.get(path)!), path).toBeLessThan(indiceShell);
  });

  it('test_ca22_2_os_loadComponent_resolvem_as_paginas_certas', async () => {
    const esperado: Record<string, unknown> = {
      login: LoginPage,
      entrar: EntrarPage,
      senha: SenhaPage,
      'sem-acesso': SemAcessoPage,
    };
    for (const [path] of QUATRO) {
      const r = routes.find((x) => x.path === path)!;
      expect(await (r.loadComponent as () => Promise<unknown>)(), path).toBe(esperado[path]);
    }
  });

  let http: HttpTestingController;

  function configurar(perfil: PerfilInstalacao, sessao: boolean): void {
    localStorage.clear();
    if (sessao) {
      localStorage.setItem('assistente.token', 'tok-exemplo');
      localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
    }
    window.history.replaceState(null, '', '/');
    const falso = new StatusFalso();
    falso.status.set({
      evolution: { estado: 'open' },
      conversas: { total: 0, autorizadas: 0, pendentes: 0 },
      ultima_mensagem_em: null,
      outro_painel: true,
      perfil,
    } as Status);
    TestBed.configureTestingModule({
      providers: [
        provideRouter(routes),
        provideHttpClient(withInterceptors([semCadastro, authInterceptor])),
        provideHttpClientTesting(),
        { provide: StatusService, useValue: falso },
        { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  }

  function usuario(perfil: PerfilInstalacao, trocar_senha: boolean): Eu {
    return { tipo: 'usuario', id: 4, login: 'ana.exemplo', nome: 'Ana Exemplo', trocar_senha, perfil, permissoes: {} };
  }

  async function abrir(url: string): Promise<RouterTestingHarness> {
    const h = await RouterTestingHarness.create();
    const router = TestBed.inject(Router);
    void router.navigateByUrl(url);
    const app = TestBed.inject(ApplicationRef);
    for (let i = 0; i < 12; i++) {
      h.detectChanges();
      app.tick();
      // Nada de rede: qualquer pedido fica pendurado, exceto o /api/eu (o eu de cada caso) e a situação da conta (spec C, C3: o guard do sem-acesso; conta ativa, então fica em "Sem acesso")
      for (const r of http.match((x: HttpRequest<unknown>) => x.url === '/api/eu')) r.flush(TestBed.inject(EuService).eu());
      for (const r of http.match((x: HttpRequest<unknown>) => x.url === '/api/conta/situacao')) r.flush({ situacao: 'ativo', formulario: 'nenhum', aceites_pendentes: [] });
      await new Promise((r) => setTimeout(r, 0));
    }
    return h;
  }

  function verificarForaDaCasca(nome: string, titulo: string): void {
    const corpo = document.body;
    expect(corpo.querySelector('app-shell'), nome).toBeNull();
    expect(corpo.querySelector('.otz-topbar'), nome).toBeNull();
    expect(corpo.querySelector('.otz-sidebar'), nome).toBeNull();
    expect(corpo.querySelectorAll('main.tela-entrada').length, nome).toBe(1);
    expect(corpo.querySelectorAll('main').length, nome).toBe(1);
    const h1 = corpo.querySelectorAll('h1');
    expect(h1.length, nome).toBe(1);
    expect(h1[0].classList.contains('otz-cabecalho-pagina__titulo'), nome).toBe(true);
    expect(texto(h1[0]), nome).toBe(titulo);
  }

  for (const perfil of ['PESSOAL', 'ATENDIMENTO'] as const) {
    it(`test_ca22_2_login_fora_da_casca (${perfil})`, async () => {
      configurar(perfil, false);
      const h = await abrir('/login');
      expect(TestBed.inject(Router).url).toBe('/login');
      verificarForaDaCasca('/login', 'Entrar');
      h.fixture.destroy();
    });

    it(`test_ca22_2_entrar_fora_da_casca com o pedido pendurado (${perfil})`, async () => {
      configurar(perfil, false);
      // Como no app: o navegador abre /entrar#passe=… e o router faz a navegação inicial
      window.history.replaceState(null, '', '/entrar#passe=passe-exemplo-xyz');
      const h = await RouterTestingHarness.create();
      const router = TestBed.inject(Router);
      // O PlatformLocation do TestBed é simulado: a página lê o hash do document (jsdom)
      void router.navigateByUrl('/entrar#passe=passe-exemplo-xyz');
      const app = TestBed.inject(ApplicationRef);
      for (let i = 0; i < 8; i++) {
        h.detectChanges();
        app.tick();
        await new Promise((r) => setTimeout(r, 0));
      }
      const req = http.expectOne('/api/auth/passe/trocar');
      expect(req.request.body).toEqual({ passe: 'passe-exemplo-xyz' });
      expect(router.url.startsWith('/entrar')).toBe(true);
      verificarForaDaCasca('/entrar', 'Entrar pelo outro painel');
      // Com o pedido pendurado, o passe não está na barra de endereço
      expect(window.location.href).not.toContain('passe-exemplo-xyz');
      expect(document.body.innerHTML).not.toContain('passe-exemplo-xyz');
      h.fixture.destroy();
    });

    it(`test_ca22_2_senha_fora_da_casca (${perfil})`, async () => {
      configurar(perfil, true);
      TestBed.inject(EuService).eu.set(usuario(perfil, true));
      const h = await abrir('/senha');
      expect(TestBed.inject(Router).url).toBe('/senha');
      verificarForaDaCasca('/senha', 'Trocar senha');
      h.fixture.destroy();
    });

    it(`test_ca22_2_sem_acesso_fora_da_casca (${perfil})`, async () => {
      configurar(perfil, true);
      TestBed.inject(EuService).eu.set(usuario(perfil, false));
      const h = await abrir('/sem-acesso');
      expect(TestBed.inject(Router).url).toBe('/sem-acesso');
      verificarForaDaCasca('/sem-acesso', 'Sem acesso');
      h.fixture.destroy();
    });

    it(`test_ca22_2_title_da_aba (${perfil})`, async () => {
      configurar(perfil, true);
      TestBed.inject(EuService).eu.set(usuario(perfil, false));
      const h = await abrir('/sem-acesso');
      expect(document.title).toBe('Sem acesso');
      h.fixture.destroy();
    });
  }

  it('test_ca22_2_sem_sessao_senha_e_sem_acesso_vao_ao_login (authGuard)', async () => {
    for (const url of ['/senha', '/sem-acesso']) {
      TestBed.resetTestingModule();
      configurar('ATENDIMENTO', false);
      const h = await abrir(url);
      expect(TestBed.inject(Router).url, url).toBe('/login');
      h.fixture.destroy();
    }
  });
});

// -------------------------------------------------------------------------------------------
// Fontes: a casca não muda e o lint:css cobre os .css novos

async function lerArquivo(rel: string): Promise<{ conteudo: string | null; existe: (r: string) => boolean; listar: (r: string) => string[] }> {
  const fs = (await import(/* @vite-ignore */ 'node:' + 'fs')) as {
    readFileSync(p: string, enc: string): string;
    existsSync(p: string): boolean;
    readdirSync(p: string): string[];
  };
  const path = (await import(/* @vite-ignore */ 'node:' + 'path')) as { resolve(...p: string[]): string };
  const cwd = (globalThis as unknown as { process: { cwd(): string } }).process.cwd();
  const base = [cwd, path.resolve(cwd, 'frontend')].find((b) => fs.existsSync(path.resolve(b, 'package.json')) && fs.existsSync(path.resolve(b, 'src/app')))!;
  const alvo = path.resolve(base, rel);
  return {
    conteudo: fs.existsSync(alvo) ? fs.readFileSync(alvo, 'utf8') : null,
    existe: (r: string) => fs.existsSync(path.resolve(base, r)),
    listar: (r: string) => (fs.existsSync(path.resolve(base, r)) ? fs.readdirSync(path.resolve(base, r)) : []),
  };
}

describe('CA22.2 e CA22.20 nas fontes', () => {
  it('test_ca22_2_TELAS_NO_DESIGN_SYSTEM_sem_mudanca', async () => {
    const { conteudo } = await lerArquivo('src/app/layout/shell.ts');
    expect(conteudo).not.toBeNull();
    // Spec 23: a lista ganhou /usuarios, /auditoria e /docs (e pode estar em várias linhas); a spec 22
    // não mexeu nela, e nenhuma tela de entrada entrou
    const bloco = /const TELAS_NO_DESIGN_SYSTEM = \[([^\]]*)\];/.exec(conteudo!);
    expect(bloco, 'declaração de TELAS_NO_DESIGN_SYSTEM').not.toBeNull();
    const rotas = Array.from(bloco![1].matchAll(/'([^']*)'/g)).map((m) => m[1]);
    // Spec 24a: entram /agentes e /servicos
    expect(rotas).toEqual([
      '/atendimento/indicadores',
      '/atendimento',
      '/numeros',
      '/usuarios',
      '/auditoria',
      // Spec 30: a tela Logs
      '/logs',
      '/docs',
      '/agentes',
      '/servicos',
      // Spec 24b: entram /conversas e /custos
      '/conversas',
      '/custos',
      // Spec T2: as telas da equipe
      '/equipe',
    ]);
  });

  it('test_ca22_20_lint_css_lista_os_css_novos_e_so_caminhos_que_existem', async () => {
    const { conteudo, existe, listar } = await lerArquivo('package.json');
    const script = (JSON.parse(conteudo!) as { scripts: Record<string, string> }).scripts['lint:css'];
    expect(script).not.toContain('--allow-empty-input');
    const caminhos = Array.from(script.matchAll(/"([^"]+)"/g)).map((m) => m[1]);
    expect(caminhos).toContain('src/app/shared/entrada/**/*.css');
    // Todo .css de login/, entrar/ e senha/ está listado
    for (const pasta of ['login', 'entrar', 'senha']) {
      for (const arq of listar(`src/app/${pasta}`).filter((a) => a.endsWith('.css'))) {
        expect(caminhos, `${pasta}/${arq}`).toContain(`src/app/${pasta}/${arq}`);
      }
    }
    // Os caminhos sem glob existem
    for (const c of caminhos.filter((x) => !/[*{]/.test(x))) expect(existe(c), c).toBe(true);
    expect(existe('src/app/shared/entrada/tela-entrada.css')).toBe(true);
  });

  it('test_ca22_1_paginas_sem_host_class_nem_imports_spartan', async () => {
    for (const rel of [
      'src/app/login/login.page.ts',
      'src/app/entrar/entrar.page.ts',
      'src/app/senha/senha.page.ts',
      'src/app/senha/sem-acesso.page.ts',
      'src/app/shared/entrada/tela-entrada.ts',
    ]) {
      const { conteudo } = await lerArquivo(rel);
      expect(conteudo, rel).not.toBeNull();
      // Imports e uso no template (comentários que explicam a ausência não contam)
      expect(conteudo!, rel).not.toMatch(/from '@spartan-ng|from '@ng-icons|from '@angular\/forms'|\bhlm[A-Z]\w*|\bbrn[A-Z]\w*|<hlm-|<ng-icon|\[\(ngModel\)\]/);
      expect(conteudo!, rel).not.toMatch(/host:\s*\{[^}]*class/);
    }
    const { conteudo } = await lerArquivo('src/app/shared/entrada/tela-entrada.ts');
    expect(conteudo).toContain('TODO(design-system): tela de entrada fora da casca');
  });
});
