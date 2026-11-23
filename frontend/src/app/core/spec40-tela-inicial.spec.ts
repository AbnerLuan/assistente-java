// Spec 40, CA40.4: no PESSOAL, Conversas é o primeiro item do menu e a tela inicial; quem não tem a função vai
// para a próxima da ordem da D4 (Conversas, Agentes, Custos, depois Serviços, Números, Logs). Rotas reais
// (app.routes), /api/status simulado. Dados sintéticos.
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
import { master, sessaoGravada, usuario } from '../test/spec40';

@Component({ template: '' })
class Vazio {}

let http: HttpTestingController;
let perfil: 'PESSOAL' | 'ATENDIMENTO' = 'PESSOAL';

function status(): Record<string, unknown> {
  return {
    evolution: { estado: 'open' },
    conversas: { total: 1, autorizadas: 1, pendentes: 0 },
    ultima_mensagem_em: null,
    perfil,
  };
}

function configurar(rotas = routes): void {
  sessaoGravada(Date.now() + 3_600_000);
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
    for (const r of http.match('/api/status')) if (!r.cancelled) r.flush(status());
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

beforeEach(() => (perfil = 'PESSOAL'));
afterEach(() => localStorage.clear());

describe('CA40.4 telaInicialDe (PESSOAL)', () => {
  const so = (...funcoes: string[]) => (f: string) => funcoes.includes(f);

  it('administrador e sem /api/eu: Conversas', () => {
    expect(telaInicialDe(null, 'PESSOAL', () => true)).toBe('/conversas');
    expect(telaInicialDe(master(), 'PESSOAL', () => true)).toBe('/conversas');
  });

  it('usuário com Conversas: Conversas, mesmo com todas as outras', () => {
    expect(telaInicialDe(usuario({}), 'PESSOAL', () => true)).toBe('/conversas');
  });

  it('sem Conversas: Agentes; sem Agentes: Custos', () => {
    expect(telaInicialDe(usuario({}), 'PESSOAL', so('agentes', 'custos', 'servicos'))).toBe('/agentes');
    expect(telaInicialDe(usuario({}), 'PESSOAL', so('custos', 'servicos', 'numeros'))).toBe('/custos');
  });

  it('depois de Custos: Serviços, Números e Logs, nessa ordem', () => {
    expect(telaInicialDe(usuario({}), 'PESSOAL', so('servicos', 'numeros', 'logs'))).toBe('/servicos');
    expect(telaInicialDe(usuario({}), 'PESSOAL', so('numeros', 'logs'))).toBe('/numeros');
    expect(telaInicialDe(usuario({}), 'PESSOAL', so('logs'))).toBe('/logs');
  });

  it('nenhuma função do PESSOAL: /sem-acesso (permissão de outro perfil não conta)', () => {
    expect(telaInicialDe(usuario({}), 'PESSOAL', so())).toBe('/sem-acesso');
    expect(telaInicialDe(usuario({}), 'PESSOAL', so('atendimento_indicadores', 'atendimento_conversas'))).toBe('/sem-acesso');
  });

  it('trocar senha vem antes de qualquer tela', () => {
    expect(telaInicialDe({ ...usuario({}), trocar_senha: true } as Eu, 'PESSOAL', () => true)).toBe('/senha');
  });

  it('perfil nulo (status ainda não chegou) usa a ordem do PESSOAL', () => {
    expect(telaInicialDe(usuario({}), null, so('conversas', 'agentes'))).toBe('/conversas');
  });

  it('o ATENDIMENTO não mudou: Visão geral primeiro', () => {
    expect(telaInicialDe(null, 'ATENDIMENTO', () => true)).toBe('/atendimento/indicadores');
  });
});

describe('CA40.4 "/" depois do login (rotas reais)', () => {
  const casos: [string, Eu['permissoes'], string][] = [
    ['só Conversas', { conversas: 'ver' }, '/conversas'],
    ['todas', { conversas: 'ver', agentes: 'ver', custos: 'ver', servicos: 'ver' }, '/conversas'],
    ['sem Conversas, com Agentes', { agentes: 'ver', custos: 'ver' }, '/agentes'],
    ['sem Conversas nem Agentes, com Custos', { custos: 'ver', servicos: 'ver' }, '/custos'],
    ['só Serviços', { servicos: 'ver' }, '/servicos'],
    ['só Números', { numeros: 'ver' }, '/numeros'],
    ['nada', {}, '/sem-acesso'],
  ];
  for (const [nome, permissoes, destino] of casos) {
    it(`usuário ${nome}: "/" vai para ${destino}`, async () => {
      configurar();
      TestBed.inject(EuService).eu.set(usuario(permissoes));
      expect(await navegar('/')).toBe(destino);
    });
  }

  it('administrador: "/" vai para /conversas', async () => {
    configurar();
    TestBed.inject(EuService).eu.set(master());
    expect(await navegar('/')).toBe('/conversas');
  });

  it('o link direto para uma tela sem permissão não abre', async () => {
    configurar();
    TestBed.inject(EuService).eu.set(usuario({ custos: 'ver' }));
    expect(await navegar('/conversas')).toBe('/custos');
  });
});

describe('CA40.4 menu do PESSOAL', () => {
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

  function rotulos(f: ComponentFixture<Shell>): string[] {
    return Array.from((f.nativeElement as HTMLElement).querySelectorAll('aside nav a')).map((a) =>
      (a.querySelector('.shell__rotulo--longo')?.textContent ?? '').replace(/\s+/g, ' ').trim(),
    );
  }

  it('Conversas é o primeiro item, antes de Agentes', async () => {
    const f = await shell(master());
    const r = rotulos(f);
    expect(r[0]).toBe('Conversas');
    expect(r.indexOf('Conversas')).toBeLessThan(r.indexOf('Agentes'));
    expect(r.filter((x) => x === 'Conversas').length).toBe(1);
    f.destroy();
  });

  it('sem a função de Conversas o item some e Agentes passa a ser o primeiro', async () => {
    const f = await shell(usuario({ agentes: 'ver', custos: 'ver' }));
    const r = rotulos(f);
    expect(r).not.toContain('Conversas');
    expect(r[0]).toBe('Agentes');
    f.destroy();
  });

  it('o ATENDIMENTO continua sem Agentes, Serviços e Custos', async () => {
    perfil = 'ATENDIMENTO';
    const f = await shell(master('ATENDIMENTO'));
    const r = rotulos(f);
    for (const x of ['Agentes', 'Serviços', 'Custos']) expect(r).not.toContain(x);
    expect(r).not.toContain('Conversas');
    f.destroy();
  });
});
