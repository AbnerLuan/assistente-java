// Spec 40, CA40.7 (Auditoria): os filtros (Quem, De, Até) aplicam na hora, sem botão Filtrar. Auditoria só
// tem selects e datas (sem texto livre, portanto sem debounce). API simulada; dados sintéticos.
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpRequest, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { LinhaAuditoria, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { estabilizar, master, sessaoGravada, texto } from '../test/spec40';
import { AuditoriaPage } from './auditoria.page';

const URL = '/api/auditoria';

function linha(id: number, extra: Partial<LinhaAuditoria> = {}): LinhaAuditoria {
  return {
    id,
    usuario_id: 4,
    login: 'ana.exemplo',
    metodo: 'PUT',
    rota: '/api/usuarios/{id}',
    alvo: { id: 5 },
    status: 200,
    criado_em: '2026-10-17T10:00:05',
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
const raiz = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;

async function abrir(): Promise<ComponentFixture<AuditoriaPage>> {
  const f = TestBed.createComponent(AuditoriaPage);
  anexado = f.nativeElement;
  document.body.appendChild(f.nativeElement);
  f.detectChanges();
  http.match('/api/usuarios').forEach((r) => r.flush([]));
  const p = pedidos();
  expect(p.length).toBe(1);
  p[0].flush({ itens: [linha(1)], proximo: null });
  await estabilizar(f);
  return f;
}

beforeEach(() => {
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
  TestBed.inject(EuService).eu.set(master());
});

afterEach(() => {
  anexado?.remove();
  anexado = null;
  localStorage.clear();
});

describe('CA40.7 Auditoria: filtros sem botão', () => {
  it('não existe botão Filtrar nem o aviso de filtro por aplicar', async () => {
    const f = await abrir();
    const botoes = Array.from(raiz(f).querySelectorAll('button')).map((b) => texto(b));
    expect(botoes).not.toContain('Filtrar');
    expect(botoes).not.toContain('Atualizar');
    expect(texto(raiz(f))).not.toMatch(/Clique em (Filtrar|Atualizar)|Filtros alterados/);
  });

  it('Quem: o select aplica na hora', async () => {
    const f = await abrir();
    const s = raiz(f).querySelector<HTMLSelectElement>('#auditoria-usuario')!;
    s.value = 'master';
    s.dispatchEvent(new Event('change'));
    await estabilizar(f, 2);
    const p = pedidos();
    expect(p.length).toBe(1);
    expect(p[0].request.params.get('usuario')).toBe('master');
  });

  it('De e Até aplicam na hora, e input+change do mesmo valor buscam uma vez só', async () => {
    const f = await abrir();
    const de = raiz(f).querySelector<HTMLInputElement>('#auditoria-desde')!;
    de.value = '2026-10-01';
    de.dispatchEvent(new Event('input'));
    de.dispatchEvent(new Event('change'));
    await estabilizar(f, 2);
    let p = pedidos();
    expect(p.length).toBe(1);
    expect(p[0].request.params.get('desde')).toBe('2026-10-01');
    p[0].flush({ itens: [], proximo: null });
    const ate = raiz(f).querySelector<HTMLInputElement>('#auditoria-ate')!;
    ate.value = '2026-10-15';
    ate.dispatchEvent(new Event('change'));
    await estabilizar(f, 2);
    p = pedidos();
    expect(p.length).toBe(1);
    expect(p[0].request.params.get('desde')).toBe('2026-10-01');
    expect(p[0].request.params.get('ate')).toBe('2026-10-15');
  });

  it('data inválida vira campo vazio (o jsdom a descarta) e limpa o parâmetro', async () => {
    const f = await abrir();
    const de = raiz(f).querySelector<HTMLInputElement>('#auditoria-desde')!;
    de.value = '2026-10-01';
    de.dispatchEvent(new Event('change'));
    await estabilizar(f, 2);
    pedidos().forEach((r) => r.flush({ itens: [], proximo: null }));
    de.value = 'lixo';
    de.dispatchEvent(new Event('change'));
    await estabilizar(f, 2);
    const p = pedidos();
    expect(p.length).toBe(1);
    expect(p[0].request.params.has('desde')).toBe(false);
  });

  it('o mesmo valor de novo não busca outra vez', async () => {
    const f = await abrir();
    const s = raiz(f).querySelector<HTMLSelectElement>('#auditoria-usuario')!;
    s.value = '';
    s.dispatchEvent(new Event('change'));
    await estabilizar(f, 2);
    expect(pedidos().length).toBe(0);
  });

  it('trocar o filtro com a busca em voo: a resposta velha não aparece', async () => {
    const f = await abrir();
    const s = raiz(f).querySelector<HTMLSelectElement>('#auditoria-usuario')!;
    s.value = 'master';
    s.dispatchEvent(new Event('change'));
    await estabilizar(f, 2);
    const velha = pedidos()[0];
    s.value = '';
    s.dispatchEvent(new Event('change'));
    await estabilizar(f, 2);
    const nova = pedidos()[0];
    nova.flush({ itens: [linha(20, { login: 'nova.pessoa' })], proximo: null });
    await estabilizar(f, 2);
    if (!velha.cancelled) velha.flush({ itens: [linha(10, { login: 'velha.pessoa' })], proximo: null });
    await estabilizar(f, 2);
    expect(texto(raiz(f))).toContain('nova.pessoa');
    expect(texto(raiz(f))).not.toContain('velha.pessoa');
  });

  it('erro 422 da busca mostra o erro com Tentar de novo, sem derrubar os filtros', async () => {
    const f = await abrir();
    const de = raiz(f).querySelector<HTMLInputElement>('#auditoria-desde')!;
    de.value = '2026-10-01';
    de.dispatchEvent(new Event('change'));
    await estabilizar(f, 2);
    pedidos()[0].flush({ detail: 'data inválida' }, { status: 422, statusText: 'x' });
    await estabilizar(f, 2);
    expect(raiz(f).querySelector('[role="alert"]')).not.toBeNull();
    expect(raiz(f).querySelector('#auditoria-desde')).not.toBeNull();
  });
});
