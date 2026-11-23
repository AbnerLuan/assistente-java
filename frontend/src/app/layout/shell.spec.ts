// Fase 1 da migração: shell (sidebar + topo). Ataque: tag de estado --concluido só quando
// conectado, texto sempre presente (inclusive estado desconhecido e erro), sem badge, cores de
// estado fora de links e botões, Sair limpa a sessão, e nada em caixa alta. Spec 18: o estado é
// otz-tag em header [data-estado] e o Sair fica na sessão do topo (header [data-sair]).
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { Status } from '../core/api';
import { StatusService } from '../core/status.service';
import { Shell } from './shell';

@Component({ template: '' })
class Vazio {}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

function status(estado: string, extra: Partial<Status> = {}): Status {
  return {
    evolution: { estado: estado as Qualquer },
    conversas: { total: 5, autorizadas: 3, pendentes: 2 },
    ultima_mensagem_em: null,
    ...extra,
  };
}

let falso: StatusFalso;

function configurar(opcoes: { real?: boolean } = {}): void {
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
      ...(opcoes.real ? [] : [{ provide: StatusService, useValue: falso }]),
    ],
  });
}

async function estabilizar(f: ComponentFixture<unknown>): Promise<void> {
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
}

function el(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function header(f: ComponentFixture<unknown>): HTMLElement {
  return el(f).querySelector('header') as HTMLElement;
}

// Spec 18: o estado do WhatsApp é um otz-tag (ícone + texto) em header [data-estado]; antes era
// um ponto de 8px. A cor sai da variante do otz-tag: --concluido só com open, --andamento em
// connecting, --erro no resto (inclusive estado desconhecido e erro do status).
// Spec 40, D9: o texto visível da tag é curto ("WhatsApp ok"); o estado longo vai no .otz-sr-only e no title.
function visivel(t: Element): string {
  const copia = t.cloneNode(true) as HTMLElement;
  copia.querySelectorAll('.otz-sr-only').forEach((e) => e.remove());
  return (copia.textContent ?? '').trim();
}
function lido(t: Element): string {
  return (t.querySelector('.otz-sr-only')?.textContent ?? '').replace(/^\s*:\s*/, '').trim();
}

function tag(f: ComponentFixture<unknown>): HTMLElement | null {
  return header(f).querySelector('[data-estado]');
}

const VARIANTES = ['otz-tag--concluido', 'otz-tag--andamento', 'otz-tag--erro'];

function variantes(t: HTMLElement): string[] {
  return VARIANTES.filter((v) => t.classList.contains(v));
}

function sair(f: ComponentFixture<unknown>): HTMLButtonElement | null {
  return header(f).querySelector('[data-sair]');
}

async function abrir(): Promise<ComponentFixture<Shell>> {
  const f = TestBed.createComponent(Shell);
  await estabilizar(f);
  return f;
}

afterEach(() => localStorage.clear());

describe('Shell: estado da conexão', () => {
  beforeEach(() => configurar());

  it('conectado: otz-tag--concluido (e só ela) com o texto "WhatsApp conectado" dentro da tag', async () => {
    falso.status.set(status('open'));
    const f = await abrir();
    const t = tag(f)!;
    expect(t).not.toBeNull();
    expect(t.classList.contains('otz-tag')).toBe(true);
    expect(t.getAttribute('data-estado')).toBe('open');
    expect(variantes(t)).toEqual(['otz-tag--concluido']);
    expect(visivel(t)).toBe('WhatsApp ok');
    expect(lido(t)).toBe('WhatsApp conectado');
  });

  // Spec 35b (CA35b.6): no ATENDIMENTO o backend manda estado null e o topo fica sem a tag do WhatsApp.
  it('estado nulo (ATENDIMENTO): sem a tag do WhatsApp e com a contagem de conversas', async () => {
    falso.status.set({ ...status('open'), evolution: { estado: null } });
    const f = await abrir();
    expect(tag(f)).toBeNull();
    expect(header(f).textContent).not.toContain('WhatsApp');
    expect(header(f).querySelector('[data-topo="contagem"]')).not.toBeNull();
  });

  for (const [estado, rotulo, longo, variante] of [
    ['close', 'WhatsApp fora', 'WhatsApp desconectado', 'otz-tag--erro'],
    ['connecting', 'WhatsApp conectando', 'WhatsApp conectando', 'otz-tag--andamento'],
    ['indisponivel', 'WhatsApp fora', 'WhatsApp: serviço de conexão indisponível', 'otz-tag--erro'],
  ]) {
    it(`${estado}: ${variante} (nunca --concluido) e texto "${rotulo}" na tag`, async () => {
      falso.status.set(status(estado));
      const f = await abrir();
      const t = tag(f)!;
      expect(t.classList.contains('otz-tag')).toBe(true);
      expect(variantes(t)).toEqual([variante]);
      expect(visivel(t)).toBe(rotulo);
      expect(lido(t)).toBe(longo);
    });
  }

  it('estado desconhecido vindo do backend ainda mostra texto e usa --erro', async () => {
    falso.status.set(status('qrcode'));
    const f = await abrir();
    const t = tag(f)!;
    expect(variantes(t)).toEqual(['otz-tag--erro']);
    const texto = visivel(t);
    expect(texto.length).toBeGreaterThan(0);
    expect(texto).toBe('qrcode');
    expect(lido(t)).toBe('qrcode');
  });

  it('estado muda de open para close: a tag troca de variante', async () => {
    falso.status.set(status('open'));
    const f = await abrir();
    expect(variantes(tag(f)!)).toEqual(['otz-tag--concluido']);
    falso.status.set(status('close'));
    await estabilizar(f);
    expect(variantes(tag(f)!)).toEqual(['otz-tag--erro']);
    expect(tag(f)!.classList.contains('otz-tag')).toBe(true);
    expect(header(f).textContent).toContain('WhatsApp desconectado');
  });

  it('erro de status: tag --erro e frase que diz o que houve', async () => {
    falso.erro.set(true);
    const f = await abrir();
    const t = tag(f)!;
    expect(t.getAttribute('data-estado')).toBe('erro');
    expect(variantes(t)).toEqual(['otz-tag--erro']);
    expect(t.textContent).toContain('Status indisponível');
  });

  it('carregando: texto presente, sem tag de estado', async () => {
    const f = await abrir();
    expect(header(f).textContent?.trim()).toContain('Consultando status');
    expect(tag(f)).toBeNull();
  });

  it('o ícone é só decorativo: pi-whatsapp aria-hidden, sem texto; o texto fica na tag', async () => {
    falso.status.set(status('open'));
    const f = await abrir();
    const icone = tag(f)!.querySelector('i.pi')!;
    expect(icone.classList.contains('pi-whatsapp')).toBe(true);
    expect(icone.getAttribute('aria-hidden')).toBe('true');
    expect(icone.textContent?.trim()).toBe('');
    expect(tag(f)!.getAttribute('aria-hidden')).toBeNull();
    expect(visivel(tag(f)!)).toBe('WhatsApp ok');
    expect(lido(tag(f)!)).toBe('WhatsApp conectado');
  });

  it('a última mensagem vai no title da tag', async () => {
    falso.status.set(status('open', { ultima_mensagem_em: '2026-10-16T09:05:00' }));
    const f = await abrir();
    expect(tag(f)!.getAttribute('title')).toBe('WhatsApp conectado. Última mensagem: 16/10/2026 09:05');
    falso.status.set(status('open'));
    await estabilizar(f);
    expect(tag(f)!.getAttribute('title')).toBe('WhatsApp conectado. Nenhuma mensagem ainda');
  });

  it('texto do estado usa a cor de texto normal (não text-live/text-halt)', async () => {
    for (const estado of ['open', 'close']) {
      falso.status.set(status(estado));
      const f = await abrir();
      const html = header(f).innerHTML;
      expect(html).not.toMatch(/text-(live|halt)/);
      f.destroy();
    }
  });

  it('sem badge: nenhum rounded nem hlmBadge no topo; ng-icon só no app-ajuda', async () => {
    falso.status.set(status('close'));
    const f = await abrir();
    // Spec 18: o estado é otz-tag; nada de utilitário rounded nem badge do spartan no topo
    expect(header(f).querySelectorAll('[class*="rounded"]').length).toBe(0);
    expect(header(f).querySelector('[hlmBadge], [class*="badge"]')).toBeNull();
    // Spec 11: o único ícone permitido no topo é o de ajuda (app-ajuda), ao lado do estado do
    // WhatsApp; nenhum ícone decorativo solto.
    const icones = Array.from(header(f).querySelectorAll('ng-icon'));
    expect(icones.filter((i) => !i.closest('app-ajuda'))).toEqual([]);
    for (const i of icones) {
      expect(i.getAttribute('name')).toBe('lucideCircleHelp');
      expect(i.closest('button')?.getAttribute('aria-label') ?? '').toMatch(/^Ajuda: /);
    }
  });

  it('contadores de conversas aparecem', async () => {
    falso.status.set(status('open', { conversas: { total: 0, autorizadas: 0, pendentes: 0 } }));
    const f = await abrir();
    expect(header(f).textContent).toContain('0 autorizadas');
    expect(header(f).textContent).toContain('0 pendentes');
  });
});

// Spec 38 (D1): cada item tem o rótulo inteiro (.shell__rotulo--longo) e o curto, e o CSS mostra um dos dois
const rotuloLongo = (a: Element): string | undefined =>
  a.querySelector('.shell__rotulo--longo')?.textContent?.trim();

describe('Shell: sidebar', () => {
  beforeEach(() => configurar());

  it('sem status (perfil ainda não chegou): só os itens comuns, com links certos, e Sair', async () => {
    // Spec 10 (CA10.5): antes do /api/status o menu tem só Conversas, Números e Documentação.
    const f = await abrir();
    const links = Array.from(el(f).querySelectorAll('aside nav a')) as HTMLAnchorElement[];
    expect(links.map(rotuloLongo)).toEqual(['Conversas', 'Números', 'Documentação']);
    expect(links.map((a) => a.getAttribute('href'))).toEqual(['/conversas', '/numeros', '/docs']);
    // Spec 18: Sair saiu da barra lateral e foi para a sessão no topo
    expect(sair(f)?.textContent?.trim()).toBe('Sair');
    expect(el(f).querySelector('aside button')).toBeNull();
  });

  it('tem as seis seções (Números entre Serviços e Custos, Custos antes de Documentação) e Sair, com links certos', async () => {
    // Spec 10: o menu completo é o do PESSOAL.
    falso.status.set(status('open', { perfil: 'PESSOAL' }));
    const f = await abrir();
    const links = Array.from(el(f).querySelectorAll('aside nav a')) as HTMLAnchorElement[];
    expect(links.map(rotuloLongo)).toEqual([
      'Conversas',
      'Agentes',
      'Serviços',
      'Números',
      'Custos',
      'Documentação',
    ]);
    expect(links.map((a) => a.getAttribute('href'))).toEqual([
      '/conversas',
      '/agentes',
      '/servicos',
      '/numeros',
      '/custos',
      '/docs',
    ]);
    expect(sair(f)?.textContent?.trim()).toBe('Sair');
  });

  it('cores de estado nunca em link, botão ou ícone da sidebar', async () => {
    falso.status.set(status('open'));
    const f = await abrir();
    const aside = el(f).querySelector('aside') as HTMLElement;
    expect(aside.innerHTML).not.toMatch(/(bg|text|border|fill|stroke)-(live|halt)/);
  });

  it('Sair limpa o token e vai para /login', async () => {
    const f = await abrir();
    const router = TestBed.inject(Router);
    sair(f)!.click();
    await estabilizar(f);
    await new Promise((r) => setTimeout(r, 0));
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(localStorage.getItem('assistente.expira_em')).toBeNull();
    expect(router.url).toBe('/login');
  });

  it('link Números ativo em /numeros recebe aria-current=page (e só ele)', async () => {
    const f = await abrir();
    await TestBed.inject(Router).navigateByUrl('/numeros');
    await estabilizar(f);
    const ativos = Array.from(el(f).querySelectorAll('a[aria-current="page"]'));
    expect(ativos.map(rotuloLongo)).toEqual(['Números']);
  });

  it('link ativo recebe aria-current=page', async () => {
    const f = await abrir();
    await TestBed.inject(Router).navigateByUrl('/docs');
    await estabilizar(f);
    const ativo = el(f).querySelector('a[aria-current="page"]');
    expect(ativo && rotuloLongo(ativo)).toBe('Documentação');
  });
});

describe('Shell: caixa alta', () => {
  beforeEach(() => configurar());

  it('nenhum uppercase em classe ou estilo, e rótulos em sentence case', async () => {
    falso.status.set(status('open'));
    const f = await abrir();
    const todos = Array.from(el(f).querySelectorAll('*')) as HTMLElement[];
    for (const e of todos) {
      expect(e.getAttribute('class') ?? '').not.toMatch(/(^|\s|:)uppercase(\s|$)/);
      expect(e.style?.textTransform ?? '').not.toBe('uppercase');
    }
    const rotulos = Array.from(el(f).querySelectorAll('aside a, aside button, aside div')).map(
      (e) => e.textContent?.trim() ?? '',
    );
    for (const t of rotulos.filter(Boolean)) {
      expect(t, t).not.toBe(t.toUpperCase());
    }
  });
});

describe('Shell com StatusService real', () => {
  beforeEach(() => configurar({ real: true }));

  it('consulta /api/status com o token e a tag fica --concluido', async () => {
    const f = await abrir();
    const http = TestBed.inject(HttpTestingController);
    await new Promise((r) => setTimeout(r, 0));
    const req = http.expectOne('/api/status');
    expect(req.request.headers.get('Authorization')).toBe('Bearer tok');
    req.flush(status('open'));
    await estabilizar(f);
    expect(variantes(tag(f)!)).toEqual(['otz-tag--concluido']);
    f.destroy();
  });

  it('500 no /api/status mostra erro com a tag --erro, sem travar', async () => {
    const f = await abrir();
    const http = TestBed.inject(HttpTestingController);
    await new Promise((r) => setTimeout(r, 0));
    http.expectOne('/api/status').flush('x', { status: 500, statusText: 'ISE' });
    await estabilizar(f);
    expect(tag(f)!.getAttribute('data-estado')).toBe('erro');
    expect(variantes(tag(f)!)).toEqual(['otz-tag--erro']);
    expect(header(f).textContent).toContain('Status indisponível');
    f.destroy();
  });

  it('401 no /api/status limpa o token e leva ao login', async () => {
    const f = await abrir();
    const http = TestBed.inject(HttpTestingController);
    await new Promise((r) => setTimeout(r, 0));
    http
      .expectOne('/api/status')
      .flush({ detail: 'Token inválido ou expirado' }, { status: 401, statusText: 'Unauthorized' });
    await estabilizar(f);
    await new Promise((r) => setTimeout(r, 0));
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(TestBed.inject(Router).url).toBe('/login?motivo=sessao&volta=%2F');
    f.destroy();
  });
});
