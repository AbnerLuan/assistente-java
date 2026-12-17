// Spec U3 (D12), CAU3.1 e CAU3.2: o grupo "Deu Retorno" do menu lateral, só para o administrador no ATENDIMENTO; cada item só com a chave dele ligada
// (Clientes pede status.recursos.suporte) e o contador de Cadastros pela fila real (GET /api/equipe/cadastros, API simulada). Dados sintéticos.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { AguardandoService } from '../atendimento/aguardando.service';
import { routes } from '../app.routes';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Eu, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { CadastrosAguardandoService, INTERVALO_CADASTROS_MS } from '../equipe/cadastros-aguardando.service';
import { abrirSistema, master, sessaoGravada, usuario } from '../test/spec40';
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

let falso: StatusFalso;
let http: HttpTestingController;

const URL_CADASTROS = '/api/equipe/cadastros';

function status(perfil: string, recursos?: { suporte: boolean }): Status {
  return {
    evolution: { estado: 'open' },
    conversas: { total: 1, autorizadas: 1, pendentes: 0 },
    ultima_mensagem_em: null,
    perfil,
    ...(recursos ? { recursos } : {}),
  } as Status;
}

const cadastros = (n: number) => ({
  aprovados_na_semana: 0,
  cadastros: Array.from({ length: n }, (_, i) => ({ id: i + 1, formulario: { estado: 'enviado' } })),
});

beforeEach(() => {
  sessaoGravada(Date.now() + 3_600_000);
  falso = new StatusFalso();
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
});

afterEach(() => {
  // Spec T2: a equipe (master) no ATENDIMENTO lê a paleta da instalação; aqui não interessa
  http.match('/api/equipe/tema');
  // Spec H: a equipe (master) no ATENDIMENTO consulta as atualizações para o selo do menu
  http.match('/api/equipe/atualizacoes');
  // Spec U5, U24: o contador de "Esperando a equipe" (todos os clientes) também consulta
  http.match('/api/equipe/esperando');
  // Spec LD, LD4: e o contador dos leads novos
  http.match((r) => r.url === '/api/equipe/leads');
  http.verify();
  localStorage.clear();
});

// O acompanhamento da fila começa num timer(0): um turno do relógio depois da primeira detecção (com relógio falso, quem chama avança o tempo)
async function abrir(s: Status, eu: Eu, esperarOTimer = true): Promise<ComponentFixture<Shell>> {
  TestBed.inject(EuService).eu.set(eu);
  falso.status.set(s);
  await TestBed.inject(Router).navigateByUrl('/');
  const f = TestBed.createComponent(Shell);
  f.detectChanges();
  await f.whenStable();
  if (esperarOTimer) await new Promise((r) => setTimeout(r, 0));
  f.detectChanges();
  // Spec menu-compacto: os grupos da equipe nascem fechados; aqui interessa a lista inteira
  abrirSistema(f);
  return f;
}

const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const grupo = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLElement>('aside [data-grupo="deu-retorno"]');
const hrefs = (g: Element | null) => Array.from(g?.querySelectorAll('a') ?? []).map((a) => a.getAttribute('href'));
const titulo = (g: Element) => (g.querySelector('.shell__grupo-titulo')?.textContent ?? '').trim();

// A rota existe no app (sem ela o link cairia na "Página não encontrada")
function existeNoApp(href: string): boolean {
  const caminhos: string[] = [];
  const colher = (rs: typeof routes, prefixo: string) => {
    for (const r of rs) {
      const c = [prefixo, r.path ?? ''].filter(Boolean).join('/');
      caminhos.push(c);
      if (r.children) colher(r.children, c);
    }
  };
  colher(routes, '');
  return caminhos.includes(href.replace(/^\//, ''));
}

describe('CAU3.1 grupo "Deu Retorno" no menu lateral da equipe', () => {
  it('o administrador no ATENDIMENTO, com a chave do suporte ligada, vê os dez itens (Clientes, Esperando a equipe, Cadastros, Planos e preços, Prévia dos avisos de cobrança, Atualizações, Cores do painel, Configurações da IA, Pessoas e Acessos do cliente), agora na ordem dos três grupos por assunto', async () => {
    const f = await abrir(status('ATENDIMENTO', { suporte: true }), master());
    const g = grupo(f)!;
    expect(g).not.toBeNull();
    expect(g.getAttribute('role')).toBe('group');
    expect(titulo(g)).toBe('Deu Retorno');
    expect(document.getElementById(g.getAttribute('aria-labelledby')!)).toBe(g.querySelector('.shell__grupo-titulo'));
    expect(hrefs(g)).toEqual(['/equipe/esperando', '/equipe/ia', '/equipe/clientes', '/equipe/cadastros', '/equipe/leads', '/equipe/planos', '/equipe/cobranca/previa', '/equipe/acessos', '/equipe/atualizacoes', '/equipe/cores', '/equipe/pessoas']);
    http.expectOne(URL_CADASTROS).flush(cadastros(0));
    f.destroy();
  });

  it('com a chave do suporte desligada (ou sem o campo, de um servidor anterior), o item Clientes some e o resto fica', async () => {
    for (const recursos of [{ suporte: false }, undefined]) {
      const f = await abrir(status('ATENDIMENTO', recursos), master());
      expect(hrefs(grupo(f))).toEqual(['/equipe/esperando', '/equipe/ia', '/equipe/cadastros', '/equipe/leads', '/equipe/planos', '/equipe/cobranca/previa', '/equipe/acessos', '/equipe/atualizacoes', '/equipe/cores', '/equipe/pessoas']);
      http.expectOne(URL_CADASTROS).flush(cadastros(0));
      f.destroy();
      TestBed.resetTestingModule();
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
  });

  it('todo item do grupo leva a uma rota que existe no app (nenhum link cai em "não encontrada")', async () => {
    const f = await abrir(status('ATENDIMENTO', { suporte: true }), master());
    for (const href of hrefs(grupo(f))) expect(existeNoApp(href!), String(href)).toBe(true);
    http.expectOne(URL_CADASTROS).flush(cadastros(0));
    f.destroy();
  });

  it('usuário comum do painel e o PESSOAL não têm o grupo, e a fila de cadastros nem é consultada', async () => {
    const comum = await abrir(status('ATENDIMENTO', { suporte: true }), usuario({ numeros: 'ver' }));
    expect(grupo(comum)).toBeNull();
    comum.destroy();
    TestBed.resetTestingModule();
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
    const pessoal = await abrir(status('PESSOAL'), master());
    expect(grupo(pessoal)).toBeNull();
    http.expectNone(URL_CADASTROS);
    pessoal.destroy();
  });

  it('"Novo cliente" e "Registrar aceite" não são itens do menu (viram botões em Clientes)', async () => {
    const f = await abrir(status('ATENDIMENTO', { suporte: true }), master());
    const todos = Array.from(el(f).querySelectorAll('aside a')).map((a) => a.getAttribute('href'));
    expect(todos).not.toContain('/equipe/clientes/novo');
    expect(todos).not.toContain('/equipe/clientes/aceite');
    http.expectOne(URL_CADASTROS).flush(cadastros(0));
    f.destroy();
  });
});

describe('CAU3.4 Termos na barra larga', () => {
  it('no ATENDIMENTO o topo da barra larga tem o link Termos (antes só no menu Conta da tela estreita); no PESSOAL não', async () => {
    const f = await abrir(status('ATENDIMENTO', { suporte: true }), usuario({ numeros: 'ver' }));
    expect(el(f).querySelector('header [data-termos]')!.getAttribute('href')).toBe('/conta/termos');
    f.destroy();
    TestBed.resetTestingModule();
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
    const pessoal = await abrir(status('PESSOAL'), usuario({ conversas: 'ver' }));
    expect(el(pessoal).querySelector('header [data-termos]')).toBeNull();
    pessoal.destroy();
  });
});

describe('CAU3.2 contador de Cadastros', () => {
  const contador = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLElement>('[data-contador="cadastros"]');

  it('mostra quantos cadastros aguardam a aprovação, no texto e no nome acessível do item', async () => {
    const f = await abrir(status('ATENDIMENTO', { suporte: true }), master());
    http.expectOne(URL_CADASTROS).flush(cadastros(3));
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
    expect(contador(f)!.textContent!.trim()).toBe('3');
    const item = contador(f)!.closest('a')!;
    expect(item.getAttribute('href')).toBe('/equipe/cadastros');
    expect(item.getAttribute('aria-label')).toBe('Cadastros: 3');
    f.destroy();
  });

  it('sem cadastros esperando, não há contador; a fila se relê no intervalo e o número acompanha', async () => {
    vi.useFakeTimers();
    try {
      const f = await abrir(status('ATENDIMENTO', { suporte: true }), master(), false);
      await vi.advanceTimersByTimeAsync(0);
      http.expectOne(URL_CADASTROS).flush(cadastros(0));
      f.detectChanges();
      expect(contador(f)).toBeNull();
      await vi.advanceTimersByTimeAsync(INTERVALO_CADASTROS_MS);
      http.expectOne(URL_CADASTROS).flush(cadastros(2));
      f.detectChanges();
      expect(contador(f)!.textContent!.trim()).toBe('2');
      f.destroy();
    } finally {
      vi.useRealTimers();
    }
  });

  it('401, 403 e 404 param a consulta; erro de rede e 5xx tentam de novo no intervalo seguinte', async () => {
    vi.useFakeTimers();
    try {
      const servico = TestBed.inject(CadastrosAguardandoService);
      for (const codigo of [401, 403, 404]) {
        servico.acompanhar(true);
        await vi.advanceTimersByTimeAsync(0);
        http.expectOne(URL_CADASTROS).flush({ detail: 'x' }, { status: codigo, statusText: 'x' });
        await vi.advanceTimersByTimeAsync(INTERVALO_CADASTROS_MS * 3);
        http.expectNone(URL_CADASTROS);
      }
      servico.acompanhar(true);
      await vi.advanceTimersByTimeAsync(0);
      http.expectOne(URL_CADASTROS).flush('x', { status: 503, statusText: 'Indisponível' });
      await vi.advanceTimersByTimeAsync(INTERVALO_CADASTROS_MS);
      http.expectOne(URL_CADASTROS).error(new ProgressEvent('error'));
      await vi.advanceTimersByTimeAsync(INTERVALO_CADASTROS_MS);
      http.expectOne(URL_CADASTROS).flush(cadastros(5));
      expect(servico.total()).toBe(5);
      servico.acompanhar(false);
    } finally {
      vi.useRealTimers();
    }
  });

  it('falha ao consultar a fila não derruba o menu nem zera o número que já estava', async () => {
    const servico = TestBed.inject(CadastrosAguardandoService);
    const f = await abrir(status('ATENDIMENTO', { suporte: true }), master());
    http.expectOne(URL_CADASTROS).flush(cadastros(4));
    expect(servico.total()).toBe(4);
    servico.acompanhar(false);
    expect(servico.total()).toBeNull();
    servico.acompanhar(true);
    await new Promise((r) => setTimeout(r, 0));
    http.expectOne(URL_CADASTROS).flush({ detail: 'erro' }, { status: 500, statusText: 'Erro' });
    expect(servico.total()).toBeNull();
    servico.acompanhar(false);
    f.destroy();
  });
});
