// Spec 37, CA37.2 na lista do Atendimento: "Atualizado às HH:mm" e, quando o polling falha com a lista na tela,
// "Sem conexão com o servidor desde HH:mm", até a próxima atualização dar certo. API simulada; só Date e
// setInterval são falsos; dados sintéticos.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { ConversaAtendimento, Status } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { AtendimentoListaPage } from './atendimento-lista.page';
import { INTERVALO_ATENDIMENTO_MS } from './atendimento.service';

@Component({ template: '' })
class Vazio {}

const URL_LISTA = '/api/atendimento/conversas';
const AGORA = new Date(2026, 9, 16, 14, 30, 0);

function conversa(id: number): ConversaAtendimento {
  return {
    conversa_id: id,
    numero_id: 2,
    numero_apelido: 'Loja Centro',
    jid: `55119000000${String(id % 100).padStart(2, '0')}@example.com`,
    nome: `Maria Exemplo ${id}`,
    estado: 'ia',
    ultimo_cliente_em: '2026-10-16T09:00:00',
    ultimo_humano_em: null,
    ultima_mensagem_em: '2026-10-16T09:05:00',
    bloqueado: false,
    ultima_mensagem: `Oi ${id}`,
  };
}

let http: HttpTestingController;

const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const texto = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
const atualizado = (f: ComponentFixture<unknown>) => texto(el(f).querySelector('[data-atualizado]'));
const semConexao = (f: ComponentFixture<unknown>) => texto(el(f).querySelector('[data-sem-conexao]'));

async function bombear(f: ComponentFixture<unknown>, vezes = 3): Promise<void> {
  for (let i = 0; i < vezes; i++) {
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

const pedidoLista = (): TestRequest => http.expectOne((r) => r.method === 'GET' && r.url === URL_LISTA);

async function abrir(lista: ConversaAtendimento[] | 'erro' = [conversa(10), conversa(11)]): Promise<ComponentFixture<AtendimentoListaPage>> {
  const f = TestBed.createComponent(AtendimentoListaPage);
  f.detectChanges();
  http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush([]));
  if (lista === 'erro') pedidoLista().flush({ detail: 'caiu' }, { status: 500, statusText: 'x' });
  else pedidoLista().flush(lista);
  await bombear(f);
  return f;
}

async function tique(f: ComponentFixture<unknown>, quando: Date): Promise<void> {
  vi.setSystemTime(quando);
  vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
  await bombear(f);
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
  vi.setSystemTime(AGORA);
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  const status = {
    status: signal<Status | null>({ evolution: { estado: 'open' }, conversas: { total: 0, autorizadas: 0, pendentes: 0 }, ultima_mensagem_em: null, perfil: 'ATENDIMENTO' } as Status),
    erro: signal(false),
    atualizar: () => undefined,
  };
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: StatusService, useValue: status },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).definirMaster();
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  localStorage.clear();
});

describe('CA37.2 lista do Atendimento: Atualizado às e falha do polling', () => {
  it('CA37.2 depois da carga mostra "Atualizado às HH:mm"', async () => {
    const f = await abrir();
    expect(atualizado(f)).toBe('Atualizado às 14:30');
    expect(el(f).querySelector('[data-sem-conexao]')).toBeNull();
  });

  it('CA37.2 a atualização que dá certo muda a hora', async () => {
    const f = await abrir();
    await tique(f, new Date(2026, 9, 16, 14, 41, 0));
    pedidoLista().flush([conversa(10)]);
    await bombear(f);
    expect(atualizado(f)).toBe('Atualizado às 14:41');
  });

  it('CA37.2 falha do polling com a lista na tela: "Sem conexão com o servidor desde HH:mm"; a lista fica', async () => {
    const f = await abrir();
    await tique(f, new Date(2026, 9, 16, 14, 45, 0));
    pedidoLista().flush(null, { status: 502, statusText: 'x' });
    await bombear(f);
    expect(semConexao(f)).toBe('Sem conexão com o servidor desde 14:45. Tentando de novo…');
    expect(el(f).querySelector('[data-atualizado]')).toBeNull();
    expect(el(f).querySelectorAll('table[aria-label="Conversas do atendimento"] tbody tr')).toHaveLength(2);
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
  });

  it('CA37.2 erro de rede (status 0) conta como falha de conexão', async () => {
    const f = await abrir();
    await tique(f, new Date(2026, 9, 16, 14, 45, 0));
    pedidoLista().error(new ProgressEvent('error'), { status: 0, statusText: 'x' });
    await bombear(f);
    expect(semConexao(f)).toContain('desde 14:45');
  });

  it('CA37.2 falhas seguidas mantêm a hora da primeira; a que dá certo volta a "Atualizado às"', async () => {
    const f = await abrir();
    await tique(f, new Date(2026, 9, 16, 14, 45, 0));
    pedidoLista().flush(null, { status: 502, statusText: 'x' });
    await bombear(f);
    await tique(f, new Date(2026, 9, 16, 15, 5, 0));
    pedidoLista().flush(null, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(semConexao(f)).toContain('desde 14:45');
    await tique(f, new Date(2026, 9, 16, 15, 20, 0));
    pedidoLista().flush([conversa(10), conversa(11)]);
    await bombear(f);
    expect(el(f).querySelector('[data-sem-conexao]')).toBeNull();
    expect(atualizado(f)).toBe('Atualizado às 15:20');
  });

  it('CA37.2 falha na primeira carga (lista vazia): erro da tela, sem alerta de conexão nem "Atualizado"', async () => {
    const f = await abrir('erro');
    expect(el(f).querySelector('[data-sem-conexao]')).toBeNull();
    expect(el(f).querySelector('[data-atualizado]')).toBeNull();
    expect(texto(el(f))).toContain('caiu');
  });

  it('CA37.2 a lista que volta vazia depois de uma falha esconde o aviso (nada na tela para dizer)', async () => {
    const f = await abrir();
    await tique(f, new Date(2026, 9, 16, 14, 45, 0));
    pedidoLista().flush(null, { status: 502, statusText: 'x' });
    await bombear(f);
    await tique(f, new Date(2026, 9, 16, 15, 5, 0));
    pedidoLista().flush([]);
    await bombear(f);
    expect(el(f).querySelector('[data-sem-conexao]')).toBeNull();
  });
});
