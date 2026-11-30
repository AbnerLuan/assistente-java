// Spec O, O6: Administração › Logs e Auditoria ganham o filtro "por cliente", só para a equipe (a lista de clientes vem da chave do suporte do /api/status).
// Sem a chave o campo nem aparece e nenhum pedido a mais sai; escolhido um cliente, o pedido vai para a rota da equipe com o cliente no caminho (nunca parâmetro, CAF2.19); "Todos" volta para a rota de sempre. API simulada; dados sintéticos.
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpRequest, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { AuditoriaPage } from '../auditoria/auditoria.page';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { ClienteDoSuporte, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { master, sessaoGravada, texto } from '../test/spec40';
import { LogsPage } from './logs.page';

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

let http: HttpTestingController;
let falso: StatusFalso;
let anexado: HTMLElement | null = null;

const raiz = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const pedidos = (url: string): TestRequest[] => http.match((r: HttpRequest<unknown>) => r.url === url);

const cliente = (id: number, nome: string): ClienteDoSuporte => ({ id, nome, situacao: 'ativo', assinatura: null, numeros_total: 1, numeros_conectados: 1, numero_pior_status: null, numero_pior_status_em: null }) as ClienteDoSuporte;
const CLIENTES = [cliente(1, 'Cliente da instalação'), cliente(2, 'Cliente B'), cliente(3, 'Cliente C')];

async function estabilizar(f: ComponentFixture<unknown>): Promise<void> {
  for (let i = 0; i < 3; i++) {
    f.detectChanges();
    await f.whenStable();
  }
}

beforeEach(() => {
  sessaoGravada(Date.now() + 3_600_000);
  falso = new StatusFalso();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: falso },
      { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).eu.set(master('ATENDIMENTO'));
});

afterEach(() => {
  anexado?.remove();
  anexado = null;
  localStorage.clear();
});

function comSuporte(ligada: boolean): void {
  falso.status.set({ evolution: { estado: 'open' }, conversas: { total: 0, autorizadas: 0, pendentes: 0 }, ultima_mensagem_em: null, perfil: 'ATENDIMENTO', recursos: { suporte: ligada } } as Status);
}

describe('Logs: filtro por cliente (O6)', () => {
  async function abrir(): Promise<ComponentFixture<LogsPage>> {
    const f = TestBed.createComponent(LogsPage);
    anexado = f.nativeElement;
    document.body.appendChild(f.nativeElement);
    f.detectChanges();
    http.expectOne('/api/logs/origens').flush({ itens: [] });
    return f;
  }

  it('sem a chave do suporte o campo não existe e nenhum pedido de clientes sai', async () => {
    comSuporte(false);
    const f = await abrir();
    pedidos('/api/logs')[0].flush({ itens: [], proximo: null });
    await estabilizar(f);
    expect(raiz(f).querySelector('#logs-cliente')).toBeNull();
    http.expectNone('/api/equipe/suporte/clientes');
  });

  it('com a chave, a lista do suporte vira o select; escolher um cliente usa a rota da equipe com o cliente no caminho e "Todos" volta para /api/logs', async () => {
    comSuporte(true);
    const f = await abrir();
    http.expectOne('/api/equipe/suporte/clientes').flush(CLIENTES);
    pedidos('/api/logs')[0].flush({ itens: [], proximo: null });
    await estabilizar(f);
    const s = raiz(f).querySelector<HTMLSelectElement>('#logs-cliente')!;
    expect(s).not.toBeNull();
    const opcoes = Array.from(s.options).map((o) => texto(o));
    expect(opcoes).toEqual(['Todos (inclui o sistema)', 'Deu Retorno (demonstração)', 'Cliente B', 'Cliente C']);
    s.value = '2';
    s.dispatchEvent(new Event('change'));
    await estabilizar(f);
    expect(pedidos('/api/logs').length).toBe(0);
    const um = pedidos('/api/equipe/clientes/2/logs');
    expect(um.length).toBe(1);
    expect(um[0].request.params.has('cliente_id')).toBe(false);
    um[0].flush({ itens: [], proximo: null });
    await estabilizar(f);
    s.value = '';
    s.dispatchEvent(new Event('change'));
    await estabilizar(f);
    const dois = pedidos('/api/logs');
    expect(dois.length).toBe(1);
    dois[0].flush({ itens: [], proximo: null });
  });

  it('se a lista de clientes falhar, o campo some e os logs seguem', async () => {
    comSuporte(true);
    const f = await abrir();
    http.expectOne('/api/equipe/suporte/clientes').flush({ detail: 'master' }, { status: 403, statusText: 'Forbidden' });
    pedidos('/api/logs')[0].flush({ itens: [], proximo: null });
    await estabilizar(f);
    expect(raiz(f).querySelector('#logs-cliente')).toBeNull();
  });
});

describe('Auditoria: filtro por cliente (O6)', () => {
  async function abrir(): Promise<ComponentFixture<AuditoriaPage>> {
    const f = TestBed.createComponent(AuditoriaPage);
    anexado = f.nativeElement;
    document.body.appendChild(f.nativeElement);
    f.detectChanges();
    http.match('/api/usuarios').forEach((r) => r.flush([]));
    return f;
  }

  it('sem a chave do suporte o campo não existe', async () => {
    comSuporte(false);
    const f = await abrir();
    pedidos('/api/auditoria')[0].flush({ itens: [], proximo: null });
    await estabilizar(f);
    expect(raiz(f).querySelector('#auditoria-cliente')).toBeNull();
    http.expectNone('/api/equipe/suporte/clientes');
  });

  it('escolher um cliente usa a rota da equipe, desliga "Quem" e zera o usuário; voltar a "Esta instalação" volta para /api/auditoria', async () => {
    comSuporte(true);
    const f = await abrir();
    http.expectOne('/api/equipe/suporte/clientes').flush(CLIENTES);
    pedidos('/api/auditoria')[0].flush({ itens: [], proximo: null });
    await estabilizar(f);
    const quem = raiz(f).querySelector<HTMLSelectElement>('#auditoria-usuario')!;
    quem.value = 'master';
    quem.dispatchEvent(new Event('change'));
    await estabilizar(f);
    const antes = pedidos('/api/auditoria');
    expect(antes[0].request.params.get('usuario')).toBe('master');
    antes[0].flush({ itens: [], proximo: null });
    const s = raiz(f).querySelector<HTMLSelectElement>('#auditoria-cliente')!;
    s.value = '3';
    s.dispatchEvent(new Event('change'));
    await estabilizar(f);
    expect(pedidos('/api/auditoria').length).toBe(0);
    const um = pedidos('/api/equipe/clientes/3/auditoria');
    expect(um.length).toBe(1);
    expect(um[0].request.params.has('cliente_id')).toBe(false);
    expect(um[0].request.params.has('usuario')).toBe(false);
    um[0].flush({ itens: [], proximo: null });
    await estabilizar(f);
    expect(raiz(f).querySelector<HTMLSelectElement>('#auditoria-usuario')!.disabled).toBe(true);
    s.value = '';
    s.dispatchEvent(new Event('change'));
    await estabilizar(f);
    const dois = pedidos('/api/auditoria');
    expect(dois.length).toBe(1);
    dois[0].flush({ itens: [], proximo: null });
  });
});
