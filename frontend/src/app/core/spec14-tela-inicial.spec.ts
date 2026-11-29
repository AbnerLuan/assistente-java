// Spec 14, CA14.10: "Visão geral" é a tela inicial do ATENDIMENTO para quem tem a permissão
// atendimento_indicadores; quem não tem não vê o item no menu e vai para a tela inicial de antes
// (/atendimento, ou a primeira tela que pode ver). Rotas reais (app.routes), sem outlet: só os
// guards rodam. O menu é o Shell de verdade, com o /api/status simulado.
import { ApplicationRef, Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideLocationMocks } from '@angular/common/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { routes } from '../app.routes';
import { Shell } from '../layout/shell';
import { Eu } from './api';
import { authInterceptor } from './auth.interceptor';
import { NAVEGAR_PARA_FORA } from './auth.service';
import { EuService } from './eu.service';
import { telaInicialDe } from './permissao.guard';

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

@Component({ template: '' })
class Vazio {}

function status(perfil: string): Record<string, unknown> {
  return {
    evolution: { estado: 'open' },
    conversas: { total: 1, autorizadas: 1, pendentes: 0 },
    ultima_mensagem_em: null,
    perfil,
  };
}

function usuario(permissoes: Eu['permissoes'], extra: Partial<Eu> = {}): Eu {
  return {
    tipo: 'usuario',
    id: 4,
    login: 'gestor',
    nome: 'Gestor',
    trocar_senha: false,
    perfil: 'ATENDIMENTO',
    permissoes,
    ...extra,
  };
}

let http: HttpTestingController;
let perfil = 'ATENDIMENTO';

function configurar(rotas = routes): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter(rotas),
      provideLocationMocks(),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

async function bombear(voltas = 6): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    app.tick();
    for (const r of http.match('/api/status')) if (!r.cancelled) r.flush(status(perfil));
    for (const r of http.match('/api/atendimento/aguardando')) if (!r.cancelled) r.flush([]);
    await new Promise((r) => setTimeout(r, 0));
  }
  app.tick();
}

async function navegar(url: string): Promise<string> {
  const router = TestBed.inject(Router);
  let terminou = false;
  void router.navigateByUrl(url).finally(() => (terminou = true));
  const limite = Date.now() + 15_000;
  while (!terminou && Date.now() < limite) await bombear(1);
  await bombear(2);
  return router.url;
}

beforeEach(() => (perfil = 'ATENDIMENTO'));
afterEach(() => localStorage.clear());

// -------------------------------------------------------------------------------------------
describe('Spec 14: CA14.10 tela inicial do ATENDIMENTO', () => {
  it('rota atendimento/indicadores existe, pede a função e vem antes de atendimento/:id', () => {
    const pai = routes.find((r) => r.path === '' && r.children)!;
    const caminhos = pai.children!.map((r) => r.path);
    const r = pai.children!.find((x) => x.path === 'atendimento/indicadores')!;
    expect(r).toBeDefined();
    expect((r.data as Qualquer)?.funcoes).toEqual(['atendimento_indicadores']);
    expect(caminhos.indexOf('atendimento/indicadores')).toBeLessThan(caminhos.indexOf('atendimento'));
  });

  for (const [nome, eu] of [
    ['sem /api/eu (sessão do administrador antiga)', null],
    ['administrador', { ...usuario({}), tipo: 'master', permissoes: {} } as Eu],
    ['usuário com a permissão', usuario({ atendimento_indicadores: 'ver', atendimento_conversas: 'editar' })],
    ['usuário só com a permissão', usuario({ atendimento_indicadores: 'ver' })],
  ] as const) {
    it(`${nome}: "/" vai para /atendimento/indicadores`, async () => {
      configurar();
      if (eu) TestBed.inject(EuService).eu.set(eu);
      expect(await navegar('/')).toBe('/atendimento/indicadores');
    });
    // Spec U3, D11: o endereço que não existe fica onde está (a curinga mostra "Página não encontrada")
    it(`${nome}: "/rota-que-nao-existe" não vai para a tela inicial`, async () => {
      configurar();
      if (eu) TestBed.inject(EuService).eu.set(eu);
      expect(await navegar('/rota-que-nao-existe')).toBe('/rota-que-nao-existe');
    });
  }

  for (const [nome, permissoes, destino] of [
    ['usuário das conversas, sem a permissão', { atendimento_conversas: 'editar' }, '/atendimento'],
    ['usuário só da fila', { atendimento_fila: 'ver' }, '/atendimento/aguardando'],
    ['usuário só dos números', { numeros: 'ver' }, '/numeros'],
  ] as const) {
    it(`${nome}: "/" vai para ${destino} (a tela inicial de antes)`, async () => {
      configurar();
      TestBed.inject(EuService).eu.set(usuario(permissoes as Eu['permissoes']));
      expect(await navegar('/')).toBe(destino);
    });

    it(`${nome}: o link direto /atendimento/indicadores não abre (vai para ${destino})`, async () => {
      configurar();
      TestBed.inject(EuService).eu.set(usuario(permissoes as Eu['permissoes']));
      expect(await navegar('/atendimento/indicadores')).toBe(destino);
    });
  }

  it('usuário que tinha a permissão e perdeu (novo /api/eu): a tela inicial muda junto', async () => {
    configurar();
    const eu = TestBed.inject(EuService);
    eu.eu.set(usuario({ atendimento_indicadores: 'ver', atendimento_conversas: 'ver' }));
    expect(await navegar('/')).toBe('/atendimento/indicadores');
    eu.eu.set(usuario({ atendimento_conversas: 'ver' }));
    expect(await navegar('/docs')).toBe('/docs');
    expect(await navegar('/')).toBe('/atendimento');
  });

  it('no PESSOAL a permissão não muda nada: "/" vai para /conversas (Spec 40, D4)', async () => {
    perfil = 'PESSOAL';
    configurar();
    expect(await navegar('/')).toBe('/conversas');
  });

  it('telaInicialDe: a Visão geral é a primeira do ATENDIMENTO, nunca do PESSOAL', () => {
    const tudo = () => true;
    expect(telaInicialDe(null, 'ATENDIMENTO', tudo)).toBe('/atendimento/indicadores');
    expect(telaInicialDe(usuario({ atendimento_indicadores: 'ver' }), 'ATENDIMENTO', (f) => f === 'atendimento_indicadores')).toBe(
      '/atendimento/indicadores',
    );
    expect(telaInicialDe(usuario({}), 'ATENDIMENTO', (f) => f === 'atendimento_conversas')).toBe('/atendimento');
    expect(telaInicialDe(null, 'PESSOAL', tudo)).toBe('/conversas');
    expect(telaInicialDe(usuario({}), 'PESSOAL', (f) => f === 'atendimento_indicadores')).toBe('/sem-acesso');
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 14: CA14.10 item "Visão geral" no menu', () => {
  async function shell(eu: Eu | null): Promise<ComponentFixture<Shell>> {
    configurar([{ path: '**', component: Vazio }]);
    if (eu) TestBed.inject(EuService).eu.set(eu);
    const f = TestBed.createComponent(Shell);
    for (let i = 0; i < 4; i++) {
      f.detectChanges();
      await bombear(1);
    }
    f.detectChanges();
    return f;
  }

  function itens(f: ComponentFixture<Shell>): { rotulo: string; href: string | null }[] {
    return Array.from((f.nativeElement as HTMLElement).querySelectorAll('aside nav a')).map((a) => {
      const longo = a.querySelector('.shell__rotulo--longo');
      return { rotulo: (longo?.textContent ?? '').replace(/\s+/g, ' ').trim(), href: a.getAttribute('href') };
    });
  }

  it('com a permissão: "Visão geral" é o primeiro item, com link para /atendimento/indicadores', async () => {
    const f = await shell(usuario({ atendimento_indicadores: 'ver', atendimento_conversas: 'ver' }));
    expect(itens(f)[0]).toEqual({ rotulo: 'Visão geral', href: '/atendimento/indicadores' });
    expect(itens(f).filter((i) => i.rotulo === 'Visão geral').length).toBe(1);
    f.destroy();
  });

  it('sem a permissão: o item não aparece, e o resto do menu continua', async () => {
    const f = await shell(usuario({ atendimento_conversas: 'ver', numeros: 'ver' }));
    const rotulos = itens(f).map((i) => i.rotulo);
    expect(rotulos).not.toContain('Visão geral');
    expect(rotulos.slice(0, 2)).toEqual(['Números', 'Atendimento']); // Spec 38 (D2): Números vem antes
    expect(itens(f).some((i) => i.href === '/atendimento/indicadores')).toBe(false);
    f.destroy();
  });

  it('no PESSOAL, nem com a permissão gravada o item aparece', async () => {
    perfil = 'PESSOAL';
    const f = await shell(usuario({ atendimento_indicadores: 'ver', conversas: 'ver' }, { perfil: 'PESSOAL' }));
    expect(itens(f).map((i) => i.rotulo)).not.toContain('Visão geral');
    f.destroy();
  });

  it('nenhum item do menu cita o fornecedor da conexão', async () => {
    const f = await shell(null);
    expect((f.nativeElement as HTMLElement).querySelector('aside nav')!.textContent ?? '').not.toMatch(/evolution|manager/i);
    f.destroy();
  });
});
