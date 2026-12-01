// Spec 30 (painel): o item "Logs" (pi-list) na barra, no grupo do dono, visível para o dono e para quem
// tem a função "logs", nos dois perfis; a rota /logs e a tela inicial de quem só tem a função.
// CA30.8 (item de menu com e sem a função) e CA30.10 (rota exige a função). Shell real, StatusService
// e AguardandoService falsos; nenhuma rede de verdade.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { AguardandoService } from '../atendimento/aguardando.service';
import { CadastrosAguardandoService } from '../equipe/cadastros-aguardando.service';
import { CadastrosAguardandoFalso } from '../test/cadastros-aguardando-falso';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Eu, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { ROTA_SEM_ACESSO, ROTA_TROCAR_SENHA, telaInicialDe } from '../core/permissao.guard';
import { StatusService } from '../core/status.service';
import { routes } from '../app.routes';
import { Shell } from './shell';
import { abrirSistema } from '../test/spec40';

@Component({ template: '<p data-tela>tela</p>' })
class Vazio {}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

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
let http: HttpTestingController;

function status(perfil: string): Status {
  return {
    evolution: { estado: 'open' },
    conversas: { total: 3, autorizadas: 2, pendentes: 1 },
    ultima_mensagem_em: null,
    perfil,
  } as Status;
}

function configurar(): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  falso = new StatusFalso();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'login', component: Vazio },
        { path: '**', component: Vazio },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: falso },
      { provide: AguardandoService, useValue: new AguardandoFalso() },
      { provide: CadastrosAguardandoService, useValue: new CadastrosAguardandoFalso() },
      { provide: NAVEGAR_PARA_FORA, useValue: vi.fn() },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

async function estabilizar(f: ComponentFixture<unknown>): Promise<void> {
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
}

async function abrir(perfil: string, url = '/'): Promise<ComponentFixture<Shell>> {
  falso.status.set(status(perfil));
  await TestBed.inject(Router).navigateByUrl(url);
  const f = TestBed.createComponent(Shell);
  await estabilizar(f);
  return f;
}

const topo = (f: ComponentFixture<unknown>) => (f.nativeElement as HTMLElement).querySelector('header')!;
const grupo = (f: ComponentFixture<unknown>) => topo(f).querySelector('nav[aria-label="Administração do painel"]');
const hrefsDoGrupo = (f: ComponentFixture<unknown>) =>
  Array.from(grupo(f)?.querySelectorAll('a') ?? []).map((a) => a.getAttribute('href'));

// Spec 38 (D2): no ATENDIMENTO, Logs, Usuários e Auditoria saem do topo e vão para o grupo Administração da
// barra lateral; no PESSOAL continuam no topo
// Spec U5, U24: o grupo é o "Sistema" (recolhido; Usuários saiu para Pessoas): aqui só o que é administração
const hrefsAdm = (f: ComponentFixture<unknown>, perfil: string) => {
  if (perfil !== 'ATENDIMENTO') return hrefsDoGrupo(f);
  abrirSistema(f);
  return Array.from((f.nativeElement as HTMLElement).querySelectorAll('aside [data-grupo="sistema"] a'))
    .map((a) => a.getAttribute('href'))
    .filter((h) => ['/logs', '/usuarios', '/auditoria'].includes(h ?? ''));
};
const logsEm = (f: ComponentFixture<unknown>, perfil: string) => {
  if (perfil === 'ATENDIMENTO') abrirSistema(f);
  return perfil === 'ATENDIMENTO'
    ? (f.nativeElement as HTMLElement).querySelector<HTMLAnchorElement>('aside [data-grupo="sistema"] a[href="/logs"]')
    : topo(f).querySelector<HTMLAnchorElement>('a[href="/logs"]');
};

function master(): Eu {
  return { tipo: 'master', id: null, login: null, nome: 'Administrador', trocar_senha: false, permissoes: {} };
}

function usuario(permissoes: Eu['permissoes'], extra: Partial<Eu> = {}): Eu {
  return { tipo: 'usuario', id: 7, login: 'maria.s', nome: 'Maria Souza', trocar_senha: false, permissoes, ...extra };
}

function comoEu(eu: Eu | null): void {
  TestBed.inject(EuService).eu.set(eu);
}

beforeEach(() => configurar());
afterEach(() => {
  // Spec T2: a equipe (master) no ATENDIMENTO lê a paleta da instalação; aqui não interessa
  http.match('/api/equipe/tema');
  // Spec H: a equipe (master) no ATENDIMENTO consulta as atualizações para o selo do menu
  http.match('/api/equipe/atualizacoes');
  // Spec U5, U24: o contador de "Esperando a equipe" (todos os clientes) também consulta
  http.match('/api/equipe/esperando');
  http.verify();
  localStorage.clear();
});

// ==========================================================================================
describe('Spec 30: item "Logs" na barra', () => {
  for (const perfil of ['PESSOAL', 'ATENDIMENTO']) {
    it(`${perfil}: o dono vê Logs e Auditoria (Usuários, no PESSOAL), nessa ordem, e Logs é botão de ícone pi-list com nome`, async () => {
      comoEu(master());
      const f = await abrir(perfil);
      expect(hrefsAdm(f, perfil)).toEqual(
        perfil === 'ATENDIMENTO' ? ['/logs', '/auditoria'] : ['/usuarios', '/auditoria', '/logs'],
      );
      const a = logsEm(f, perfil)!;
      expect(a.classList.contains(perfil === 'ATENDIMENTO' ? 'otz-sidebar__item' : 'otz-botao--icone')).toBe(true);
      expect(a.getAttribute('aria-label')).toBe('Logs');
      expect(a.getAttribute('title')).toBe('Logs');
      expect(a.querySelector('i.pi.pi-list')!.getAttribute('aria-hidden')).toBe('true');
      f.destroy();
    });

    it(`${perfil}: usuário com a função "logs" vê só o Logs no grupo (sem Usuários nem Auditoria)`, async () => {
      comoEu(usuario({ logs: 'ver' }));
      const f = await abrir(perfil);
      expect(hrefsAdm(f, perfil)).toEqual(['/logs']);
      expect((f.nativeElement as HTMLElement).querySelector('a[href="/usuarios"], a[href="/auditoria"]')).toBeNull();
      f.destroy();
    });

    it(`${perfil}: usuário com a função e várias outras: continua só o Logs no grupo`, async () => {
      comoEu(usuario({ logs: 'ver', numeros: 'editar', conversas: 'ver', atendimento_fila: 'ver' }));
      const f = await abrir(perfil);
      expect(hrefsAdm(f, perfil)).toEqual(['/logs']);
      f.destroy();
    });

    it(`${perfil}: usuário SEM a função: nem o item nem o grupo aparecem`, async () => {
      comoEu(usuario({ numeros: 'editar', custos: 'ver', atendimento_indicadores: 'ver' }));
      const f = await abrir(perfil);
      expect(topo(f).querySelector('a[href="/logs"]')).toBeNull();
      expect(grupo(f)).toBeNull();
      f.destroy();
    });

    it(`${perfil}: usuário sem nenhuma permissão: sem o item`, async () => {
      comoEu(usuario({}));
      const f = await abrir(perfil);
      expect(topo(f).querySelector('a[href="/logs"]')).toBeNull();
      expect(grupo(f)).toBeNull();
      f.destroy();
    });

    it(`${perfil}: sem o /api/eu carregado (null): não aparece`, async () => {
      comoEu(null);
      const f = await abrir(perfil);
      expect(logsEm(f, perfil)).toBeNull();
      f.destroy();
    });

    it(`${perfil}: Logs ${perfil === 'ATENDIMENTO' ? 'está no grupo Sistema da barra lateral e não no topo' : 'não é item da barra lateral'}`, async () => {
      comoEu(master());
      const f = await abrir(perfil);
      abrirSistema(f);
      const lateral = (f.nativeElement as HTMLElement).querySelector('aside a[href="/logs"]');
      if (perfil === 'ATENDIMENTO') {
        expect(lateral).not.toBeNull();
        expect(topo(f).querySelector('a[href="/logs"]')).toBeNull();
        expect(lateral!.closest('[data-grupo="sistema"]')).not.toBeNull();
      } else {
        expect(lateral).toBeNull();
      }
      f.destroy();
    });

    it(`${perfil}: na rota /logs o item fica com aria-current="page" e só ele`, async () => {
      comoEu(master());
      const f = await abrir(perfil, '/logs');
      const ativos = Array.from((f.nativeElement as HTMLElement).querySelectorAll('[aria-current="page"]'));
      expect(ativos.length).toBe(1);
      expect(ativos[0].getAttribute('href')).toBe('/logs');
      f.destroy();
    });
  }

  it('permissão do usuário trocada na hora: o item aparece e some conforme o /api/eu', async () => {
    comoEu(usuario({ numeros: 'ver' }));
    const f = await abrir('PESSOAL');
    expect(topo(f).querySelector('a[href="/logs"]')).toBeNull();
    comoEu(usuario({ numeros: 'ver', logs: 'ver' }));
    await estabilizar(f);
    expect(topo(f).querySelector('a[href="/logs"]')).not.toBeNull();
    comoEu(usuario({ numeros: 'ver' }));
    await estabilizar(f);
    expect(topo(f).querySelector('a[href="/logs"]')).toBeNull();
    f.destroy();
  });
});

// ==========================================================================================
describe('Spec 30: rota /logs e tela inicial', () => {
  it('a rota existe, exige a função logs e não é só do dono', () => {
    const pai = routes.find((r) => r.path === '' && r.children)!;
    const r = pai.children!.find((x) => x.path === 'logs')!;
    expect(r).toBeDefined();
    expect((r.data as Qualquer)?.funcoes).toEqual(['logs']);
    expect((r.data as Qualquer)?.master).toBeFalsy();
    expect((r.data as Qualquer)?.editar).toBeFalsy();
    expect(r.title).toBe('Logs');
    expect(typeof r.loadComponent).toBe('function');
  });

  for (const perfil of ['PESSOAL', 'ATENDIMENTO'] as const) {
    it(`${perfil}: quem só tem a função logs começa em /logs`, () => {
      const eu = usuario({ logs: 'ver' });
      expect(telaInicialDe(eu, perfil, (f) => f === 'logs')).toBe('/logs');
    });

    it(`${perfil}: quem tem outra tela do perfil começa nela; logs é a última opção`, () => {
      const eu = usuario({ numeros: 'ver', logs: 'ver' });
      expect(telaInicialDe(eu, perfil, (f) => f === 'numeros' || f === 'logs')).toBe('/numeros');
    });

    it(`${perfil}: sem nenhuma função: Sem acesso; com troca de senha pendente: Trocar senha`, () => {
      expect(telaInicialDe(usuario({}), perfil, () => false)).toBe(ROTA_SEM_ACESSO);
      expect(telaInicialDe(usuario({ logs: 'ver' }, { trocar_senha: true }), perfil, () => true)).toBe(
        ROTA_TROCAR_SENHA,
      );
    });

    it(`${perfil}: o dono não começa em /logs`, () => {
      expect(telaInicialDe(master(), perfil, () => true)).not.toBe('/logs');
      expect(telaInicialDe(null, perfil, () => true)).not.toBe('/logs');
    });
  }
});
