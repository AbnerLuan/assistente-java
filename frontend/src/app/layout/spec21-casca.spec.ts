// QA da spec 21 (painel), CA21.2: a casca trata como design system /atendimento/sombra e
// /atendimento/aguardando (com query, fragmento e barra no fim) e /numeros nos dois perfis
// (PESSOAL e ATENDIMENTO); /numerosx, /conversas, /agentes e / continuam legadas (spec 23: /docs,
// /usuarios e /auditoria saíram do legado); as rotas
// da spec 20 e a Visão geral não mudam. Ataques: /numeros com query, fragmento e barra, prefixo
// (/numeros-x, /numerosx), /numeros/3 (filho), ida e volta no PESSOAL entre Números e as telas que
// continuam legadas, usuário só com a função numeros. StatusService e AguardandoService falsos;
// nenhuma rede.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { AguardandoService } from '../atendimento/aguardando.service';
import { CadastrosAguardandoService } from '../equipe/cadastros-aguardando.service';
import { CadastrosAguardandoFalso } from '../test/cadastros-aguardando-falso';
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
  return {
    evolution: { estado: 'open' },
    conversas: { total: 3, autorizadas: 2, pendentes: 1 },
    ultima_mensagem_em: null,
    perfil,
  } as Status;
}

async function estabilizar(f: ComponentFixture<unknown>): Promise<void> {
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
}

async function abrir(url: string, perfil: PerfilInstalacao): Promise<ComponentFixture<Shell>> {
  falso.status.set(status(perfil));
  await TestBed.inject(Router).navigateByUrl(url);
  const f = TestBed.createComponent(Shell);
  await estabilizar(f);
  return f;
}

async function ir(f: ComponentFixture<unknown>, url: string): Promise<void> {
  await TestBed.inject(Router).navigateByUrl(url);
  await estabilizar(f);
}

function legado(f: ComponentFixture<unknown>): boolean {
  return (f.nativeElement as HTMLElement).querySelector('main')!.classList.contains('shell__conteudo--legado');
}

function master(): Eu {
  return { tipo: 'master', id: null, login: null, nome: 'Administrador', trocar_senha: false, permissoes: {} };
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
  TestBed.inject(EuService).eu.set(master());
});

afterEach(() => localStorage.clear());

const NOVAS_ATENDIMENTO = [
  '/atendimento/sombra',
  '/atendimento/sombra/',
  '/atendimento/sombra?numero_id=2&acao=transferir',
  '/atendimento/sombra#resumo',
  '/atendimento/aguardando',
  '/atendimento/aguardando/',
  '/atendimento/aguardando?x=1',
  '/atendimento/aguardando#fila',
];

const NUMEROS = ['/numeros', '/numeros/', '/numeros?x=1', '/numeros#lista'];

// Spec 23: /docs, /usuarios e /auditoria saíram do legado (e entraram no design system, nos dois perfis)
const ADMINISTRACAO = ['/docs', '/usuarios', '/auditoria'];

// Spec 24b: /conversas e /custos saíram do legado; ficam as vizinhas.
const LEGADAS = ['/numerosx', '/numeros-x', '/conversasx', '/'];
// No ATENDIMENTO o Shell redireciona as telas que só existem no PESSOAL (spec 10). Spec 24a: /agentes
// e /servicos saíram do legado (design system, só no PESSOAL).
const LEGADAS_SO_PESSOAL = ['/custosx'];
const DS_SO_PESSOAL = ['/agentes', '/servicos'];

const SPEC20 = ['/atendimento', '/atendimento/12', '/atendimento/numeros/3', '/atendimento/indicadores'];

describe('CA21.2 casca: sombra e aguardando no design system', () => {
  for (const url of NOVAS_ATENDIMENTO) {
    it(`test_ca21_2_${url}: ATENDIMENTO sem shell__conteudo--legado`, async () => {
      const f = await abrir(url, 'ATENDIMENTO');
      expect(legado(f)).toBe(false);
      f.destroy();
    });
  }
});

describe('CA21.2 casca: /numeros no design system nos dois perfis', () => {
  for (const perfil of ['PESSOAL', 'ATENDIMENTO'] as PerfilInstalacao[]) {
    for (const url of [...NUMEROS, ...ADMINISTRACAO]) {
      it(`test_ca21_2_numeros ${perfil} ${url}: sem shell__conteudo--legado`, async () => {
        const f = await abrir(url, perfil);
        expect(legado(f)).toBe(false);
        f.destroy();
      });
    }
  }

  it('antes de o status chegar (perfil desconhecido), /numeros já é design system', async () => {
    await TestBed.inject(Router).navigateByUrl('/numeros');
    const f = TestBed.createComponent(Shell);
    await estabilizar(f);
    expect(legado(f)).toBe(false);
    f.destroy();
  });
});

describe('CA21.2 casca: o resto continua como estava', () => {
  for (const perfil of ['PESSOAL', 'ATENDIMENTO'] as PerfilInstalacao[]) {
    for (const url of perfil === 'PESSOAL' ? [...LEGADAS, ...LEGADAS_SO_PESSOAL] : LEGADAS) {
      it(`test_ca21_2_legada ${perfil} ${url}: continua com shell__conteudo--legado`, async () => {
        const f = await abrir(url, perfil);
        expect(legado(f)).toBe(true);
        f.destroy();
      });
    }
  }

  for (const url of DS_SO_PESSOAL) {
    it(`spec 24a: PESSOAL ${url} no design system, sem shell__conteudo--legado`, async () => {
      const f = await abrir(url, 'PESSOAL');
      expect(legado(f)).toBe(false);
      f.destroy();
    });
  }

  for (const url of SPEC20) {
    it(`${url}: rota da spec 20 / Visão geral continua no design system`, async () => {
      const f = await abrir(url, 'ATENDIMENTO');
      expect(legado(f)).toBe(false);
      f.destroy();
    });
  }

  it('PESSOAL: ida e volta entre Números e as telas legadas troca a classe sem resto', async () => {
    const f = await abrir('/conversas', 'PESSOAL');
    const roteiro: [string, boolean][] = [
      ['/numeros', false],
      ['/agentes', false],
      ['/numeros?x=1', false],
      ['/custos', false],
      ['/numeros', false],
      ['/docs', false],
      ['/numerosx', true],
      ['/numeros/', false],
      ['/conversas', false],
    ];
    for (const [url, esperado] of roteiro) {
      await ir(f, url);
      expect(legado(f), url).toBe(esperado);
    }
    f.destroy();
  });

  it('usuário só com numeros (ATENDIMENTO): /numeros sem legado', async () => {
    TestBed.inject(EuService).eu.set({
      tipo: 'usuario',
      id: 3,
      login: 'leitor',
      nome: 'Leitor',
      trocar_senha: false,
      permissoes: { numeros: 'ver' },
    } as Eu);
    const f = await abrir('/numeros', 'ATENDIMENTO');
    expect(legado(f)).toBe(false);
    f.destroy();
  });
});
