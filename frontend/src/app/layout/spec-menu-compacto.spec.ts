// Spec menu-compacto, CAMN.1 a CAMN.8: o menu da equipe (administrador no ATENDIMENTO) em grupos recolhíveis. Dados sintéticos.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { AguardandoService } from '../atendimento/aguardando.service';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Eu, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { CadastrosAguardandoService } from '../equipe/cadastros-aguardando.service';
import { AtualizacoesService } from '../equipe/atualizacoes.service';
import { master, sessaoGravada, usuario } from '../test/spec40';
import { Shell } from './shell';

@Component({ template: '<p>tela</p>' })
class Vazio {}

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}
class AguardandoFalso {
  readonly temFila = signal(false);
  readonly total = signal<number | null>(null);
  readonly acompanhar = vi.fn();
}

const CHAVE = 'assistente.menu-grupos';
const ROTAS_DA_EQUIPE = [
  '/equipe/clientes', '/equipe/esperando', '/equipe/cadastros', '/equipe/leads', '/equipe/planos', '/equipe/cobranca/previa',
  '/equipe/atualizacoes', '/equipe/cores', '/equipe/ia', '/equipe/pessoas', '/equipe/acessos',
];
const ROTAS_DO_SISTEMA = ['/conversas', '/docs', '/logs', '/auditoria'];

let falso: StatusFalso;
let http: HttpTestingController;

const status = (perfil: string, suporte = true): Status =>
  ({ evolution: { estado: 'open' }, conversas: { total: 1, autorizadas: 1, pendentes: 0 }, ultima_mensagem_em: null, perfil, recursos: { suporte } }) as Status;

function configurar(): void {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: falso },
      { provide: AguardandoService, useValue: new AguardandoFalso() },
      { provide: NAVEGAR_PARA_FORA, useValue: vi.fn() },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

beforeEach(() => {
  sessaoGravada(Date.now() + 3_600_000);
  localStorage.removeItem(CHAVE);
  falso = new StatusFalso();
  configurar();
});

afterEach(() => {
  http.match(() => true);
  localStorage.clear();
});

async function abrir(s: Status, eu: Eu, url = '/'): Promise<ComponentFixture<Shell>> {
  TestBed.inject(EuService).eu.set(eu);
  falso.status.set(s);
  await TestBed.inject(Router).navigateByUrl(url);
  const f = TestBed.createComponent(Shell);
  f.detectChanges();
  await f.whenStable();
  await new Promise((r) => setTimeout(r, 0));
  f.detectChanges();
  return f;
}

const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const botoes = (f: ComponentFixture<unknown>) => Array.from(el(f).querySelectorAll<HTMLButtonElement>('aside button[data-grupo-botao]'));
const botao = (f: ComponentFixture<unknown>, id: string) => el(f).querySelector<HTMLButtonElement>(`aside button[data-grupo-botao="${id}"]`)!;
const hrefsDe = (f: ComponentFixture<unknown>, id: string) =>
  Array.from(el(f).querySelectorAll(`aside [data-grupo="${id}"] a`)).map((a) => a.getAttribute('href'));
const todosOsLinks = (f: ComponentFixture<unknown>) => Array.from(el(f).querySelectorAll('aside a')).map((a) => a.getAttribute('href'));
async function clicar(f: ComponentFixture<unknown>, b: HTMLElement): Promise<void> {
  b.click();
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
}
async function abrirTodos(f: ComponentFixture<unknown>): Promise<void> {
  for (const b of botoes(f)) if (b.getAttribute('aria-expanded') === 'false') await clicar(f, b);
}

describe('CAMN.1 e CAMN.2 grupos da equipe', () => {
  it('os grupos são Atendimento e IA, Clientes e cobrança, Equipe e Sistema, com os itens decididos', async () => {
    const f = await abrir(status('ATENDIMENTO'), master());
    expect(botoes(f).map((b) => b.getAttribute('data-grupo-botao'))).toEqual(['atendimento-ia', 'clientes-cobranca', 'equipe-painel', 'sistema']);
    await abrirTodos(f);
    expect(hrefsDe(f, 'atendimento-ia')).toEqual(['/equipe/esperando', '/equipe/ia']);
    expect(hrefsDe(f, 'clientes-cobranca')).toEqual(['/equipe/clientes', '/equipe/cadastros', '/equipe/leads', '/equipe/planos', '/equipe/cobranca/previa', '/equipe/acessos']);
    expect(hrefsDe(f, 'equipe-painel')).toEqual(['/equipe/atualizacoes', '/equipe/cores', '/equipe/pessoas']);
    expect(hrefsDe(f, 'sistema')).toEqual(ROTAS_DO_SISTEMA);
    f.destroy();
  });

  it('CAMN.1: com todos abertos, as rotas do menu são exatamente as de antes, sem repetir', async () => {
    const f = await abrir(status('ATENDIMENTO'), master());
    await abrirTodos(f);
    const links = todosOsLinks(f);
    expect([...links].sort()).toEqual([...ROTAS_DA_EQUIPE, ...ROTAS_DO_SISTEMA].sort());
    expect(new Set(links).size).toBe(links.length);
    f.destroy();
  });

  it('sem a chave do suporte o item Clientes some e as demais rotas ficam (9 + 4)', async () => {
    const f = await abrir(status('ATENDIMENTO', false), master());
    await abrirTodos(f);
    expect([...todosOsLinks(f)].sort()).toEqual([...ROTAS_DA_EQUIPE.filter((r) => r !== '/equipe/clientes'), ...ROTAS_DO_SISTEMA].sort());
    f.destroy();
  });

  it('o título estático "Deu Retorno" continua acima dos grupos da equipe', async () => {
    const f = await abrir(status('ATENDIMENTO'), master());
    const g = el(f).querySelector('aside [data-grupo="deu-retorno"]')!;
    expect(g.querySelector('.shell__grupo-titulo')!.textContent!.trim()).toBe('Deu Retorno');
    expect(g.querySelectorAll('button[data-grupo-botao]').length).toBe(3);
    f.destroy();
  });
});

describe('CAMN.3 grupo da rota ativa', () => {
  it('na rota de um item o grupo dele está aberto e os outros fechados', async () => {
    const f = await abrir(status('ATENDIMENTO'), master(), '/equipe/planos');
    const estado = botoes(f).map((b) => [b.getAttribute('data-grupo-botao'), b.getAttribute('aria-expanded')]);
    expect(estado).toEqual([['atendimento-ia', 'false'], ['clientes-cobranca', 'true'], ['equipe-painel', 'false'], ['sistema', 'false']]);
    expect(todosOsLinks(f)).toContain('/equipe/planos');
    expect(todosOsLinks(f)).not.toContain('/equipe/cores');
    f.destroy();
  });

  it('o Sistema abre sozinho na rota dele (U24) e os da equipe ficam fechados', async () => {
    const f = await abrir(status('ATENDIMENTO'), master(), '/logs');
    expect(botoes(f).map((b) => b.getAttribute('aria-expanded'))).toEqual(['false', 'false', 'false', 'true']);
    f.destroy();
  });

  it('em / todos os grupos estão fechados', async () => {
    const f = await abrir(status('ATENDIMENTO'), master());
    expect(botoes(f).every((b) => b.getAttribute('aria-expanded') === 'false')).toBe(true);
    f.destroy();
  });

  it('navegar para um grupo fechado o abre; o grupo antigo volta à regra (fechado)', async () => {
    const f = await abrir(status('ATENDIMENTO'), master(), '/equipe/planos');
    await TestBed.inject(Router).navigateByUrl('/equipe/cores');
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
    expect(botao(f, 'equipe-painel').getAttribute('aria-expanded')).toBe('true');
    expect(botao(f, 'clientes-cobranca').getAttribute('aria-expanded')).toBe('false');
    f.destroy();
  });
});

describe('CAMN.4 contador no título do grupo fechado', () => {
  it('Esperando a equipe aparece no título de Atendimento e IA com o grupo fechado, e some do título ao abrir (fica no item)', async () => {
    const f = await abrir(status('ATENDIMENTO'), master());
    http.expectOne('/api/equipe/esperando').flush({ total: 5 });
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
    const b = botao(f, 'atendimento-ia');
    const marca = b.querySelector<HTMLElement>('[data-contador-grupo="esperando"]');
    expect(marca!.querySelector('.shell__rotulo--longo')!.textContent!.trim()).toBe('5');
    expect(b.getAttribute('aria-label')).toContain('Esperando a equipe: 5');
    await clicar(f, b);
    expect(b.querySelector('[data-contador-grupo]')).toBeNull();
    expect(el(f).querySelector('aside a[href="/equipe/esperando"] [data-contador="esperando"]')!.textContent!.trim()).toBe('5');
    f.destroy();
  });
});

describe('CAMN.4 Cadastros e Novo n no título do grupo fechado', () => {
  it('Cadastros aparece no título de Clientes e cobrança e Novo n no de Equipe, com o nome acessível', async () => {
    const f = await abrir(status('ATENDIMENTO'), master());
    http.match('/api/equipe/cadastros').forEach((r) => r.flush({ aprovados_na_semana: 0, cadastros: [{ id: 1, formulario: { estado: 'enviado' } }, { id: 2, formulario: { estado: 'enviado' } }] }));
    TestBed.inject(AtualizacoesService).lista.set([{ data: '2026-12-01', titulo: 'A', para: ['equipe'], linhas: ['x'], o_que_fazer: null, pr: null }] as never);
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
    const cad = botao(f, 'clientes-cobranca');
    expect(cad.querySelector('[data-contador-grupo="cadastros"] .shell__rotulo--longo')!.textContent!.trim()).toBe('2');
    expect(cad.getAttribute('aria-label')).toContain('Cadastros: 2');
    const eq = botao(f, 'equipe-painel');
    expect(eq.querySelector('[data-contador-grupo="atualizacoes"] .shell__rotulo--longo')!.textContent!.trim()).toMatch(/^Novo \d+$/);
    expect(eq.getAttribute('aria-label')).toContain('nova(s)');
    f.destroy();
  });
});

describe('CAMN.5 teclado e aria', () => {
  it('o título é um button com aria-expanded e aria-controls (só aberto) apontando para o miolo', async () => {
    const f = await abrir(status('ATENDIMENTO'), master());
    const b = botao(f, 'clientes-cobranca');
    expect(b.tagName).toBe('BUTTON');
    expect(b.getAttribute('aria-expanded')).toBe('false');
    expect(b.getAttribute('aria-controls')).toBeNull();
    await clicar(f, b);
    expect(b.getAttribute('aria-expanded')).toBe('true');
    expect(document.getElementById(b.getAttribute('aria-controls')!)).not.toBeNull();
    expect(el(f).querySelector('aside [data-grupo="clientes-cobranca"]')!.getAttribute('role')).toBe('group');
    await clicar(f, b);
    expect(b.getAttribute('aria-expanded')).toBe('false');
    f.destroy();
  });

  it('o button é nativo (type=button, focável): Enter e Espaço o ativam pelo navegador', async () => {
    const f = await abrir(status('ATENDIMENTO'), master());
    for (const b of botoes(f)) {
      expect(b.type).toBe('button');
      expect(b.tabIndex).toBe(0);
    }
    f.destroy();
  });
});

describe('CAMN.6 memória no navegador', () => {
  it('a escolha é gravada no localStorage e vale ao recarregar', async () => {
    const f = await abrir(status('ATENDIMENTO'), master());
    await clicar(f, botao(f, 'equipe-painel'));
    expect(JSON.parse(localStorage.getItem(CHAVE)!)).toEqual({ 'equipe-painel': true });
    f.destroy();
    TestBed.resetTestingModule();
    configurar();
    const g = await abrir(status('ATENDIMENTO'), master());
    expect(botao(g, 'equipe-painel').getAttribute('aria-expanded')).toBe('true');
    expect(botao(g, 'atendimento-ia').getAttribute('aria-expanded')).toBe('false');
    g.destroy();
  });

  it('valor corrompido ou de tipo errado não quebra o menu: vale a regra sem escolha', async () => {
    for (const lixo of ['{nao-json', '[1,2]', '"x"', '{"clientes-cobranca":"sim"}']) {
      localStorage.setItem(CHAVE, lixo);
      TestBed.resetTestingModule();
      configurar();
      const f = await abrir(status('ATENDIMENTO'), master());
      expect(botoes(f).length).toBe(4);
      expect(botoes(f).every((b) => b.getAttribute('aria-expanded') === 'false')).toBe(true);
      f.destroy();
    }
  });

  it('entrar na rota de um grupo que a pessoa fechou o reabre', async () => {
    localStorage.setItem(CHAVE, JSON.stringify({ 'clientes-cobranca': false }));
    const f = await abrir(status('ATENDIMENTO'), master(), '/equipe/cadastros');
    expect(botao(f, 'clientes-cobranca').getAttribute('aria-expanded')).toBe('true');
    f.destroy();
  });

  it('o grupo da rota ativa pode ser fechado por clique, sem reabrir sozinho', async () => {
    const f = await abrir(status('ATENDIMENTO'), master(), '/equipe/cores');
    await clicar(f, botao(f, 'equipe-painel'));
    expect(botao(f, 'equipe-painel').getAttribute('aria-expanded')).toBe('false');
    f.destroy();
  });
});

describe('CAMN.6 reabrir a cada navegação', () => {
  const ir = async (f: ComponentFixture<unknown>, url: string) => {
    await TestBed.inject(Router).navigateByUrl(url);
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
  };

  it('fechado o grupo da rota ativa, navegar para outra rota do mesmo grupo o reabre', async () => {
    const f = await abrir(status('ATENDIMENTO'), master(), '/equipe/planos');
    await clicar(f, botao(f, 'clientes-cobranca'));
    expect(botao(f, 'clientes-cobranca').getAttribute('aria-expanded')).toBe('false');
    await ir(f, '/equipe/cadastros');
    expect(botao(f, 'clientes-cobranca').getAttribute('aria-expanded')).toBe('true');
    f.destroy();
  });

  it('em rota filha (/equipe/clientes/1 para /equipe/clientes/2) o grupo fechado reabre', async () => {
    const f = await abrir(status('ATENDIMENTO'), master(), '/equipe/clientes/1');
    await clicar(f, botao(f, 'clientes-cobranca'));
    expect(botao(f, 'clientes-cobranca').getAttribute('aria-expanded')).toBe('false');
    await ir(f, '/equipe/clientes/2');
    expect(botao(f, 'clientes-cobranca').getAttribute('aria-expanded')).toBe('true');
    f.destroy();
  });
});

describe('CAMN.7 o Sistema não tem memória', () => {
  it('abrir o Sistema não grava nada e navegar volta à regra da rota ativa (fechado fora dele)', async () => {
    const f = await abrir(status('ATENDIMENTO'), usuario({ numeros: 'ver', conversas: 'ver' }));
    await clicar(f, botao(f, 'sistema'));
    expect(botao(f, 'sistema').getAttribute('aria-expanded')).toBe('true');
    expect(localStorage.getItem(CHAVE)).toBeNull();
    await TestBed.inject(Router).navigateByUrl('/numeros');
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
    expect(botao(f, 'sistema').getAttribute('aria-expanded')).toBe('false');
    f.destroy();
  });

  it('um "sistema" gravado no localStorage é ignorado', async () => {
    localStorage.setItem(CHAVE, JSON.stringify({ sistema: true }));
    const f = await abrir(status('ATENDIMENTO'), master());
    expect(botao(f, 'sistema').getAttribute('aria-expanded')).toBe('false');
    f.destroy();
  });
});

describe('CAMN.7 outros menus inalterados', () => {
  it('usuário comum no ATENDIMENTO: demonstração estática e só o Sistema recolhível', async () => {
    const f = await abrir(status('ATENDIMENTO'), usuario({ numeros: 'ver', conversas: 'ver' }));
    expect(el(f).querySelector('aside [data-grupo="deu-retorno"]')).toBeNull();
    expect(botoes(f).map((b) => b.getAttribute('data-grupo-botao'))).toEqual(['sistema']);
    f.destroy();
  });

  it('PESSOAL: nenhum grupo recolhível', async () => {
    const f = await abrir(status('PESSOAL'), master());
    expect(botoes(f).length).toBe(0);
    expect(todosOsLinks(f)).toEqual(['/conversas', '/agentes', '/servicos', '/numeros', '/custos', '/docs']);
    f.destroy();
  });
});
