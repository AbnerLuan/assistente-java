// Spec 38, CA38.4 (menu com rótulo visível, ordem da D2 e grupo Administração por permissão) e CA38.14 ("Modo
// sombra" não aparece mais em rótulo de menu nem título de tela, só "Sugestões da IA"). StatusService e
// AguardandoService falsos; nenhuma chamada de rede.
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
import { Eu, FuncaoPainel, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { routes } from '../app.routes';
import { TEXTOS } from '../shared/ajuda/textos';
import { Shell } from './shell';
import { abrirSistema } from '../test/spec40';

@Component({ template: '<p>tela</p>' })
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
let http: HttpTestingController;

const TUDO: FuncaoPainel[] = [
  'atendimento_indicadores',
  'numeros',
  'atendimento_conversas',
  'atendimento_fila',
  'atendimento_sombra',
  'atendimento_envio_massa',
  'conversas',
];

function status(perfil: string): Status {
  return {
    evolution: { estado: 'open' },
    conversas: { total: 1, autorizadas: 1, pendentes: 0 },
    ultima_mensagem_em: null,
    perfil,
  } as Status;
}

function master(): Eu {
  return { tipo: 'master', id: null, login: null, nome: 'Administrador', trocar_senha: false, permissoes: {} };
}

function usuario(funcoes: FuncaoPainel[]): Eu {
  return {
    tipo: 'usuario',
    id: 7,
    login: 'gestor.exemplo',
    nome: 'Gestor Exemplo',
    trocar_senha: false,
    permissoes: Object.fromEntries(funcoes.map((f) => [f, 'ver'])),
  } as unknown as Eu;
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
  http = TestBed.inject(HttpTestingController);
});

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

async function abrir(perfil: string, eu: Eu, url = '/'): Promise<ComponentFixture<Shell>> {
  TestBed.inject(EuService).eu.set(eu);
  falso.status.set(status(perfil));
  await TestBed.inject(Router).navigateByUrl(url);
  const f = TestBed.createComponent(Shell);
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
  return f;
}

const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const links = (f: ComponentFixture<unknown>) => {
  abrirSistema(f);
  return Array.from(el(f).querySelectorAll<HTMLAnchorElement>('aside nav a'));
};
const longo = (a: Element) => (a.querySelector('.shell__rotulo--longo')?.textContent ?? '').trim();
const curto = (a: Element) => (a.querySelector('.shell__rotulo--curto')?.textContent ?? '').trim();
const grupoAdm = (f: ComponentFixture<unknown>) => el(f).querySelector('aside [data-grupo="sistema"]');

describe('CA38.4 menu: rótulo visível e ordem da D2', () => {
  it('CA38.4 ATENDIMENTO: Visão geral, Números, Atendimento, Aguardando, Sugestões da IA, Envio em massa; o grupo Sistema: Conversas (técnico), Documentação', async () => {
    const f = await abrir('ATENDIMENTO', usuario(TUDO));
    const principal = links(f).filter((a) => !a.closest('.shell__administracao'));
    expect(principal.map(longo)).toEqual([
      'Visão geral',
      'Números',
      'Atendimento',
      'Esperando a equipe',
      'Sugestões da IA',
      'Envio em massa',
    ]);
    // Spec U5, U24: Conversas (técnico) e Documentação vão para o grupo Sistema (recolhido), que existe para todos no ATENDIMENTO
    expect(hrefsDoGrupo(f)).toEqual(['/conversas', '/docs']);
    f.destroy();
  });

  it('CA38.4 todo item tem o rótulo inteiro e o curto (não vazios), o inteiro no aria-label e no title', async () => {
    const f = await abrir('ATENDIMENTO', master());
    for (const a of links(f)) {
      expect(longo(a), a.outerHTML).not.toBe('');
      expect(curto(a), longo(a)).not.toBe('');
      expect(curto(a).length, longo(a)).toBeLessThanOrEqual(longo(a).length);
      expect(a.getAttribute('aria-label')).toBe(longo(a));
      expect(a.getAttribute('title')).toBe(longo(a));
      // O texto é visível para todos (não só para o leitor de tela): nenhum span "só leitor" carrega o nome
      expect(a.querySelector('.otz-sr-only')).toBeNull();
    }
    f.destroy();
  });

  // A troca entre rótulo inteiro (>= 1024 px) e curto (< 1024 px) é CSS de @media: o ambiente de teste (jsdom) não
  // calcula media queries, então essa parte fica para o smoke visual a 360, 768 e 1440 px.

  it('CA38.4 PESSOAL: menu de antes, sem o grupo Administração; Logs continua no topo', async () => {
    const f = await abrir('PESSOAL', master());
    expect(links(f).map(longo)).toEqual(['Conversas', 'Agentes', 'Serviços', 'Números', 'Custos', 'Documentação']);
    expect(grupoAdm(f)).toBeNull();
    expect(el(f).querySelector('header a[href="/logs"]')).not.toBeNull();
    f.destroy();
  });
});

// Spec U5, U24 (CAU5.24.7): o grupo Administração virou "Sistema" (recolhido por padrão); Usuários saiu (vive em Pessoas)
const hrefsDoGrupo = (f: ComponentFixture<unknown>) => {
  abrirSistema(f);
  return Array.from(grupoAdm(f)!.querySelectorAll('a')).map((a) => a.getAttribute('href'));
};

describe('CA38.4 menu: grupo Sistema conforme as permissões', () => {
  it('CA38.4 o dono vê Conversas (técnico), Documentação, Logs e Auditoria no fim da barra, recolhidos, e não no topo', async () => {
    const f = await abrir('ATENDIMENTO', master());
    const g = grupoAdm(f)!;
    expect(g).not.toBeNull();
    expect(g.getAttribute('role')).toBe('group');
    const botao = g.querySelector('[data-sistema-botao]')!;
    expect((botao.textContent ?? '').replace(/\s+/g, ' ').trim()).toContain('Sistema');
    expect(botao.getAttribute('aria-expanded')).toBe('false');
    expect(g.querySelectorAll('a').length).toBe(0);
    expect(hrefsDoGrupo(f)).toEqual(['/conversas', '/docs', '/logs', '/auditoria']);
    expect(botao.getAttribute('aria-expanded')).toBe('true');
    // É o último bloco da barra
    const todos = links(f).map(longo);
    expect(todos.slice(-4)).toEqual(['Conversas (técnico)', 'Documentação', 'Logs', 'Auditoria']);
    expect(el(f).querySelector('header nav[aria-label="Administração do painel"]')).toBeNull();
    expect(el(f).querySelector('header a[href="/logs"], header a[href="/usuarios"], header a[href="/auditoria"]')).toBeNull();
    // O mesmo botão recolhe de novo
    (botao as HTMLButtonElement).click();
    f.detectChanges();
    expect(botao.getAttribute('aria-expanded')).toBe('false');
    f.destroy();
  });

  it('CA38.4 usuário com a função logs vê Documentação e Logs no grupo', async () => {
    const f = await abrir('ATENDIMENTO', usuario(['logs', 'numeros']));
    expect(hrefsDoGrupo(f)).toEqual(['/docs', '/logs']);
    f.destroy();
  });

  it('CA38.4 usuário sem logs e sem ser o dono: o grupo só tem a Documentação', async () => {
    const f = await abrir('ATENDIMENTO', usuario(['numeros', 'atendimento_conversas']));
    expect(hrefsDoGrupo(f)).toEqual(['/docs']);
    expect(el(f).textContent).not.toContain('Administração');
    f.destroy();
  });

  it('CA38.4 sem o /api/eu carregado (null): sem Logs nem Auditoria no grupo', async () => {
    TestBed.inject(EuService).eu.set(null);
    falso.status.set(status('ATENDIMENTO'));
    const f = TestBed.createComponent(Shell);
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
    const hrefs = hrefsDoGrupo(f);
    expect(hrefs).not.toContain('/logs');
    expect(hrefs).not.toContain('/auditoria');
    f.destroy();
  });

  it('CA38.4 permissão trocada na hora: Logs aparece e some conforme o /api/eu', async () => {
    const f = await abrir('ATENDIMENTO', usuario(['numeros']));
    expect(hrefsDoGrupo(f)).not.toContain('/logs');
    TestBed.inject(EuService).eu.set(usuario(['numeros', 'logs']));
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
    expect(hrefsDoGrupo(f)).toContain('/logs');
    TestBed.inject(EuService).eu.set(usuario(['numeros']));
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
    expect(hrefsDoGrupo(f)).not.toContain('/logs');
    f.destroy();
  });

  it('CA38.4 item do grupo fica ativo (aria-current) na própria rota e só ele; o grupo abre sozinho', async () => {
    const f = await abrir('ATENDIMENTO', master(), '/logs');
    const ativos = Array.from(el(f).querySelectorAll('[aria-current="page"]'));
    expect(ativos.length).toBe(1);
    expect(ativos[0].getAttribute('href')).toBe('/logs');
    expect(grupoAdm(f)!.querySelector('[data-sistema-botao]')!.getAttribute('aria-expanded')).toBe('true');
    f.destroy();
  });
});

describe('CA38.14 "Modo sombra" saiu de menu e títulos; fica "Sugestões da IA"', () => {
  it('CA38.14 menu do ATENDIMENTO (dono) não tem "Modo sombra" em texto, aria-label nem title', async () => {
    const f = await abrir('ATENDIMENTO', master());
    expect(el(f).querySelector('aside')!.textContent).not.toMatch(/modo sombra/i);
    for (const a of links(f)) {
      expect(a.getAttribute('aria-label') ?? '').not.toMatch(/modo sombra/i);
      expect(a.getAttribute('title') ?? '').not.toMatch(/modo sombra/i);
    }
    expect(links(f).map(longo)).not.toContain('Sugestões da IA');
    f.destroy();
    // Spec O, O6 (D8): para o administrador "Sugestões da IA" é a aba Qualidade da IA da ficha; o item segue para quem não é administrador
    const g = await abrir('ATENDIMENTO', usuario(TUDO));
    expect(el(g).querySelector('aside')!.textContent).not.toMatch(/modo sombra/i);
    expect(links(g).map(longo)).toContain('Sugestões da IA');
    g.destroy();
  });

  it('CA38.14 o título da rota de Sugestões da IA e nenhum outro título de rota diz "Modo sombra"', () => {
    const todas: { path?: string; title?: unknown; children?: unknown }[] = [];
    const andar = (rs: typeof routes) => {
      for (const r of rs) {
        todas.push(r as never);
        if (r.children) andar(r.children);
      }
    };
    andar(routes);
    const sombra = todas.find((r) => r.path === 'atendimento/sombra');
    expect(sombra?.title).toBe('Sugestões da IA');
    for (const r of todas) expect(String(r.title ?? ''), String(r.path)).not.toMatch(/modo sombra/i);
  });

  it('CA38.14 o catálogo de ajuda da tela de Sugestões da IA tem o título novo', () => {
    const entradas = TEXTOS as unknown as Record<string, { titulo?: string; docs?: Record<string, string> }>;
    expect(entradas['sombra.comoFunciona'].titulo).toBe('Sugestões da IA');
    expect(JSON.stringify(entradas['sombra.comoFunciona'].docs)).not.toMatch(/modo sombra/i);
  });
});
