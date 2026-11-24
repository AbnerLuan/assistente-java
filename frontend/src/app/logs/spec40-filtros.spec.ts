// Spec 40, CA40.7 (Logs): os filtros aplicam sem botão: selects, período e datas na mudança, texto com debounce
// de 300 ms; "Filtrar" sai e "Atualizar" fica como ação manual. Relógio falso nos temporizadores.
// API simulada; dados sintéticos.
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpRequest, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { LinhaLog, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { master, sessaoGravada, texto } from '../test/spec40';
import { LogsPage } from './logs.page';
import { rotuloDaOrigem } from './logs.service';

const URL = '/api/logs';

function linha(id: number, extra: Partial<LinhaLog> = {}): LinhaLog {
  return {
    id,
    criado_em: '2026-10-12T10:00:05.123',
    nivel: 'INFO',
    origem: 'modulos.atendimento.envio',
    mensagem: `Envio ${id}`,
    traceback: null,
    ...extra,
  };
}

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

let http: HttpTestingController;
let anexado: HTMLElement | null = null;

const pedidos = (): TestRequest[] => http.match((r: HttpRequest<unknown>) => r.url === URL);
const params = (r: TestRequest): Record<string, string> =>
  Object.fromEntries(r.request.params.keys().map((k) => [k, r.request.params.get(k)!]));

async function passar(f: ComponentFixture<unknown>, ms = 0): Promise<void> {
  await vi.advanceTimersByTimeAsync(ms);
  f.detectChanges();
  await vi.advanceTimersByTimeAsync(0);
  f.detectChanges();
}

async function abrir(): Promise<ComponentFixture<LogsPage>> {
  const f = TestBed.createComponent(LogsPage);
  anexado = f.nativeElement;
  document.body.appendChild(f.nativeElement);
  f.detectChanges();
  http.expectOne('/api/logs/origens').flush({ itens: ['modulos.atendimento', 'main'] });
  const p = pedidos();
  expect(p.length).toBe(1);
  p[0].flush({ itens: [linha(1), linha(2, { origem: 'main' })], proximo: null });
  await passar(f);
  return f;
}

const raiz = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;

function digitar(f: ComponentFixture<unknown>, valor: string): void {
  const c = raiz(f).querySelector<HTMLInputElement>('#logs-busca')!;
  c.value = valor;
  c.dispatchEvent(new Event('input'));
}

function escolher(f: ComponentFixture<unknown>, id: string, valor: string): void {
  const s = raiz(f).querySelector<HTMLSelectElement>(id)!;
  s.value = valor;
  s.dispatchEvent(new Event('change'));
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date', 'setTimeout', 'clearTimeout'] });
  vi.setSystemTime(new Date(2026, 9, 12, 12, 0, 0));
  sessaoGravada(Date.now() + 3_600_000);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: new StatusFalso() },
      { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).eu.set(master('ATENDIMENTO'));
});

afterEach(() => {
  anexado?.remove();
  anexado = null;
  vi.useRealTimers();
  localStorage.clear();
});

describe('CA40.7 Logs: sem botão Filtrar', () => {
  it('não existe botão Filtrar nem o aviso "Clique em Atualizar para aplicar"', async () => {
    const f = await abrir();
    const botoes = Array.from(raiz(f).querySelectorAll('button')).map((b) => texto(b));
    expect(botoes.some((b) => /^Filtrar$/.test(b))).toBe(false);
    expect(texto(raiz(f))).not.toMatch(/Clique em Atualizar para aplicar|Filtros alterados/);
  });

  it('Atualizar existe como ação manual e refaz a busca com o filtro atual', async () => {
    const f = await abrir();
    const atualizar = raiz(f).querySelector<HTMLButtonElement>('[data-acao="atualizar"]')!;
    expect(texto(atualizar)).toBe('Atualizar');
    atualizar.click();
    await passar(f);
    expect(pedidos().length).toBe(1);
  });

  it('Enter no campo de busca (submit do form) não recarrega a página nem busca antes do debounce', async () => {
    const f = await abrir();
    digitar(f, 'erro');
    const ev = new Event('submit', { cancelable: true });
    raiz(f).querySelector('form')!.dispatchEvent(ev);
    expect(ev.defaultPrevented).toBe(true);
  });
});

describe('CA40.7 Logs: selects, período e datas aplicam na hora', () => {
  it('nível: um GET imediato com o nível novo', async () => {
    const f = await abrir();
    escolher(f, '#logs-nivel', 'ERROR');
    await passar(f);
    const p = pedidos();
    expect(p.length).toBe(1);
    expect(params(p[0])['nivel']).toBe('ERROR');
  });

  it('origem: um GET imediato com a origem', async () => {
    const f = await abrir();
    escolher(f, '#logs-origem', 'main');
    await passar(f);
    const p = pedidos();
    expect(p.length).toBe(1);
    expect(params(p[0])['origem']).toBe('main');
  });

  it('período: o botão aplica na hora', async () => {
    const f = await abrir();
    raiz(f).querySelector<HTMLButtonElement>('[data-periodo="7d"]')!.click();
    await passar(f);
    const p = pedidos();
    expect(p.length).toBe(1);
    expect(Date.now() - Date.parse(params(p[0])['desde'])).toBe(7 * 24 * 3_600_000);
  });

  it('escolher o mesmo valor de novo não busca outra vez', async () => {
    const f = await abrir();
    escolher(f, '#logs-nivel', 'INFO');
    await passar(f);
    expect(pedidos().length).toBe(0);
  });

  it('nível com valor fora da lista cai em INFO (que já é o atual: nada a buscar)', async () => {
    const f = await abrir();
    const s = raiz(f).querySelector<HTMLSelectElement>('#logs-nivel')!;
    s.dispatchEvent(new Event('change'));
    await passar(f);
    expect(pedidos().length).toBe(0);
  });

  it('intervalo: De e Até aplicam na hora, e input+change do mesmo valor buscam uma vez só', async () => {
    const f = await abrir();
    raiz(f).querySelector<HTMLButtonElement>('[data-periodo="intervalo"]')!.click();
    await passar(f);
    pedidos().forEach((r) => r.flush({ itens: [], proximo: null }));
    await passar(f);
    const desde = raiz(f).querySelector<HTMLInputElement>('#logs-desde')!;
    desde.value = '2026-10-10T08:00';
    desde.dispatchEvent(new Event('input'));
    desde.dispatchEvent(new Event('change'));
    await passar(f);
    const p = pedidos();
    expect(p.length).toBe(1);
    expect(params(p[0])['desde']).toBe('2026-10-10T08:00');
  });

  it('trocar o filtro com uma busca em voo: só a resposta da última vale', async () => {
    const f = await abrir();
    escolher(f, '#logs-nivel', 'WARNING');
    await passar(f);
    const velha = pedidos()[0];
    escolher(f, '#logs-nivel', 'ERROR');
    await passar(f);
    const nova = pedidos()[0];
    nova.flush({ itens: [linha(9, { mensagem: 'so-erros' })], proximo: null });
    await passar(f);
    if (!velha.cancelled) velha.flush({ itens: [linha(8, { mensagem: 'velha-warning' })], proximo: null });
    await passar(f);
    expect(texto(raiz(f))).toContain('so-erros');
    expect(texto(raiz(f))).not.toContain('velha-warning');
  });
});

describe('CA40.7 Logs: busca de texto com debounce de 300 ms', () => {
  it('nada antes de 300 ms; um GET aos 300 ms com o texto final', async () => {
    const f = await abrir();
    digitar(f, 'e');
    await passar(f, 100);
    digitar(f, 'er');
    await passar(f, 100);
    digitar(f, 'erro');
    await passar(f, 299);
    expect(pedidos().length).toBe(0);
    await passar(f, 1);
    const p = pedidos();
    expect(p.length).toBe(1);
    expect(params(p[0])['busca']).toBe('erro');
  });

  it('cada tecla reinicia a contagem', async () => {
    const f = await abrir();
    digitar(f, 'a');
    await passar(f, 250);
    digitar(f, 'ab');
    await passar(f, 250);
    expect(pedidos().length).toBe(0);
    await passar(f, 50);
    expect(pedidos().length).toBe(1);
  });

  it('apagar o texto também busca (sem o parâmetro busca)', async () => {
    const f = await abrir();
    digitar(f, 'x');
    await passar(f, 300);
    pedidos().forEach((r) => r.flush({ itens: [], proximo: null }));
    await passar(f);
    digitar(f, '');
    await passar(f, 300);
    const p = pedidos();
    expect(p.length).toBe(1);
    expect(p[0].request.params.has('busca')).toBe(false);
  });

  it('digitar e apagar antes do prazo busca no máximo uma vez, sem o parâmetro busca', async () => {
    const f = await abrir();
    digitar(f, 'a');
    await passar(f, 100);
    digitar(f, '');
    await passar(f, 400);
    const p = pedidos();
    expect(p.length).toBeLessThanOrEqual(1);
    for (const r of p) expect(r.request.params.has('busca')).toBe(false);
  });

  it('trocar um select com texto pendente aplica os dois numa chamada só', async () => {
    const f = await abrir();
    digitar(f, 'falha');
    await passar(f, 100);
    escolher(f, '#logs-nivel', 'ERROR');
    await passar(f);
    const p = pedidos();
    expect(p.length).toBe(1);
    expect(params(p[0])['busca']).toBe('falha');
    expect(params(p[0])['nivel']).toBe('ERROR');
    await passar(f, 1000);
    expect(pedidos().length).toBe(0);
  });

  it('só espaços não vira parâmetro; unicode, emoji, HTML e texto enorme vão como texto', async () => {
    const f = await abrir();
    for (const v of ['   ', 'ação 🎉 مرحبا', '<script>alert(1)</script>', 'x'.repeat(5000)]) {
      digitar(f, v);
      await passar(f, 300);
      const p = pedidos();
      expect(p.length, JSON.stringify(v).slice(0, 20)).toBe(1);
      if (v.trim() === '') expect(p[0].request.params.has('busca')).toBe(false);
      else expect(params(p[0])['busca']).toBe(v.trim());
      p[0].flush({ itens: [], proximo: null });
      await passar(f);
    }
    expect(raiz(f).querySelector('script')).toBeNull();
  });

  it('sair da tela com o debounce pendente não dispara busca depois', async () => {
    const f = await abrir();
    digitar(f, 'tarde');
    await passar(f, 100);
    f.destroy();
    await vi.advanceTimersByTimeAsync(1000);
    expect(pedidos().length).toBe(0);
  });

  it('o campo de busca limita o tamanho', async () => {
    const f = await abrir();
    expect(raiz(f).querySelector('#logs-busca')!.getAttribute('maxlength')).toBe('200');
  });
});

describe('CA40.3 Logs: origem legível com o módulo no title', () => {
  it('rotuloDaOrigem traduz os módulos conhecidos e deixa os desconhecidos como vieram', () => {
    expect(rotuloDaOrigem('modulos.atendimento.envio')).toBe('Envio em massa');
    expect(rotuloDaOrigem('modulos.atendimento.envio.sub')).toBe('Envio em massa');
    expect(rotuloDaOrigem('main')).toBe('Servidor');
    expect(rotuloDaOrigem('modulo.que.nao.existe')).toBe('modulo.que.nao.existe');
    expect(rotuloDaOrigem('')).toBe('');
  });

  it('origens com nomes do protótipo (constructor, toString, __proto__) não quebram', () => {
    for (const o of ['constructor', 'toString', '__proto__', 'hasOwnProperty']) {
      expect(rotuloDaOrigem(o)).toBe(o);
    }
  });

  it('prefixo parecido não casa ("mainframe" não é "main")', () => {
    expect(rotuloDaOrigem('mainframe')).toBe('mainframe');
    expect(rotuloDaOrigem('rotas_extra')).toBe('rotas_extra');
  });

  it('a linha mostra o rótulo e leva o nome técnico no title', async () => {
    const f = await abrir();
    const span = raiz(f).querySelector<HTMLElement>('td.logs__origem span')!;
    expect(texto(span)).toBe('Envio em massa');
    expect(span.getAttribute('title')).toBe('modulos.atendimento.envio');
  });
});
