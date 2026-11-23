// Spec 37 no Aguardando: CA37.10 (urgência do cartão pelo limiar "sem resposta": neutro abaixo do limiar,
// alerta até o dobro dele, erro depois) e CA37.2 ("Atualizado às" / "Sem conexão com o servidor desde" no
// polling, com falha e recuperação). API simulada; só Date e setInterval são falsos; dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { ClienteAguardando } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { AguardandoPage } from './aguardando.page';
import { AguardandoService } from './aguardando.service';
import { INTERVALO_ATENDIMENTO_MS } from './atendimento.service';
import { IndicadoresService } from './indicadores/indicadores.service';

@Component({ template: '' })
class Vazio {}

const URL = '/api/atendimento/aguardando';
// 16/10/2026 14:30 na hora local do processo
const AGORA = new Date(2026, 9, 16, 14, 30, 0);

function local(d: Date): string {
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`;
}

// Cliente que espera há `min` minutos em relação ao AGORA
function esperando(id: number, min: number, extra: Partial<ClienteAguardando> = {}): ClienteAguardando {
  return {
    conversa_id: id,
    numero_id: 2,
    numero_apelido: 'Loja Exemplo',
    nome: `Ana Exemplo ${id}`,
    telefone: '5511900000001',
    motivo: 'Pedido de reembolso',
    desde: local(new Date(AGORA.getTime() - min * 60_000)),
    alertas_enviados: 0,
    ultima_mensagem: 'Quero falar com alguém',
    ...extra,
  };
}

let http: HttpTestingController;

const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const texto = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

async function bombear(f: ComponentFixture<unknown>, vezes = 3): Promise<void> {
  for (let i = 0; i < vezes; i++) {
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

const pedido = (): TestRequest => http.expectOne((r) => r.method === 'GET' && r.url === URL);

async function abrir(lista: ClienteAguardando[]): Promise<ComponentFixture<AguardandoPage>> {
  const f = TestBed.createComponent(AguardandoPage);
  await bombear(f);
  pedido().flush(lista);
  await bombear(f);
  return f;
}

async function tique(f: ComponentFixture<unknown>): Promise<void> {
  vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
  await bombear(f);
}

const prazo = (f: ComponentFixture<unknown>, id: number) => el(f).querySelector<HTMLElement>(`[data-espera="${id}"]`)!;
const urgencia = (f: ComponentFixture<unknown>, id: number) => prazo(f, id).getAttribute('data-urgencia');

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
  vi.setSystemTime(AGORA);
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).definirMaster();
  TestBed.inject(AguardandoService).acompanhar(false);
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  localStorage.clear();
});

function classes(f: ComponentFixture<unknown>, id: number): { alerta: boolean; erro: boolean } {
  const p = prazo(f, id);
  return {
    alerta: p.classList.contains('aguardando__prazo--alerta'),
    erro: p.classList.contains('otz-card-tarefa__prazo--atrasado'),
  };
}

describe('CA37.10 / CA41.2 Aguardando: urgência pelo limite do número de cada cartão (padrão 10 min)', () => {
  it('CA37.10 sem alerta_sem_resposta_min no item vale o padrão 10: limite−1, limite, dobro e dobro+1', async () => {
    const f = await abrir([esperando(1, 9), esperando(2, 10), esperando(3, 20), esperando(4, 21)]);
    expect([1, 2, 3, 4].map((i) => urgencia(f, i))).toEqual(['neutra', 'alerta', 'alerta', 'erro']);
    expect(classes(f, 1)).toEqual({ alerta: false, erro: false });
    expect(classes(f, 2)).toEqual({ alerta: true, erro: false });
    expect(classes(f, 3)).toEqual({ alerta: true, erro: false });
    expect(classes(f, 4)).toEqual({ alerta: false, erro: true });
  });

  it('CA37.10 recém-chegado (0 min) e dias de espera', async () => {
    const f = await abrir([esperando(1, 0), esperando(2, 3 * 1440)]);
    expect(urgencia(f, 1)).toBe('neutra');
    expect(urgencia(f, 2)).toBe('erro');
  });

  it('CA37.10 "desde" no futuro ou inválido fica neutro (nunca erro)', async () => {
    const f = await abrir([esperando(1, -90), esperando(2, 5, { desde: 'sem-data' }), esperando(3, 5, { desde: '' })]);
    expect([1, 2, 3].map((i) => urgencia(f, i))).toEqual(['neutra', 'neutra', 'neutra']);
  });

  it('CA41.2 dois números com limites 5 e 30, ambos esperando 20 min: erro e neutro', async () => {
    const f = await abrir([
      esperando(1, 20, { numero_id: 1, alerta_sem_resposta_min: 5 }),
      esperando(2, 20, { numero_id: 2, alerta_sem_resposta_min: 30 }),
    ]);
    expect(urgencia(f, 1)).toBe('erro');
    expect(urgencia(f, 2)).toBe('neutra');
  });

  it('CA41.2 não depende da Visão geral: ignora o limiar dela e não pede indicadores', async () => {
    TestBed.inject(IndicadoresService).semResposta.set({ total: 0, sem_resposta_min: 1, conversas: [] });
    const f = await abrir([esperando(1, 4), esperando(2, 4, { alerta_sem_resposta_min: 5 })]);
    expect(urgencia(f, 1)).toBe('neutra');
    expect(urgencia(f, 2)).toBe('neutra');
    http.expectNone((r) => r.url !== URL);
  });

  it('CA41.2 bordas com limite 5 no item: 4 neutro, 5 e 10 alerta, 11 erro', async () => {
    const lim = { alerta_sem_resposta_min: 5 };
    const f = await abrir([esperando(1, 4, lim), esperando(2, 5, lim), esperando(3, 10, lim), esperando(4, 11, lim)]);
    expect([1, 2, 3, 4].map((i) => urgencia(f, i))).toEqual(['neutra', 'alerta', 'alerta', 'erro']);
  });

  it('CA41.2 limite 1 (mínimo): 0 min neutro, 1 e 2 alerta, 3 erro', async () => {
    const lim = { alerta_sem_resposta_min: 1 };
    const f = await abrir([esperando(1, 0, lim), esperando(2, 1, lim), esperando(3, 2, lim), esperando(4, 3, lim)]);
    expect([1, 2, 3, 4].map((i) => urgencia(f, i))).toEqual(['neutra', 'alerta', 'alerta', 'erro']);
  });

  it('CA41.2 limite nulo vindo do servidor cai no padrão 10 e a tela não quebra', async () => {
    const f = await abrir([esperando(1, 3, { alerta_sem_resposta_min: null as unknown as number })]);
    expect(urgencia(f, 1)).toBe('neutra');
  });

  it('CA37.10 o cartão muda de faixa conforme o tempo passa (a cada atualização)', async () => {
    const f = await abrir([esperando(1, 9)]);
    expect(urgencia(f, 1)).toBe('neutra');
    vi.setSystemTime(new Date(AGORA.getTime() + 60_000)); // agora 10 min
    await tique(f);
    pedido().flush([esperando(1, 9)]);
    await bombear(f);
    expect(urgencia(f, 1)).toBe('alerta');
    vi.setSystemTime(new Date(AGORA.getTime() + 12 * 60_000)); // agora 21 min
    await tique(f);
    pedido().flush([esperando(1, 9)]);
    await bombear(f);
    expect(urgencia(f, 1)).toBe('erro');
  });

  it('CA37.10 o texto da espera não depende da urgência', async () => {
    const f = await abrir([esperando(1, 14), esperando(2, 40)]);
    expect(texto(prazo(f, 1))).toContain('Esperando há 14 min');
    expect(texto(prazo(f, 2))).toContain('Esperando há 40 min');
  });
});

describe('CA37.2 Aguardando: Atualizado às e falha do polling', () => {
  const atualizado = (f: ComponentFixture<unknown>) => texto(el(f).querySelector('[data-atualizado]'));
  const semConexao = (f: ComponentFixture<unknown>) => texto(el(f).querySelector('[data-sem-conexao]'));

  it('CA37.2 depois da carga mostra "Atualizado às HH:mm"', async () => {
    const f = await abrir([esperando(1, 5)]);
    expect(atualizado(f)).toBe('Atualizado às 14:30');
    expect(el(f).querySelector('[data-sem-conexao]')).toBeNull();
  });

  it('CA37.2 falha do polling com a fila na tela: alerta com a hora da primeira falha; a fila continua', async () => {
    const f = await abrir([esperando(1, 5)]);
    vi.setSystemTime(new Date(2026, 9, 16, 14, 45, 0));
    await tique(f);
    pedido().flush({ detail: 'caiu' }, { status: 502, statusText: 'x' });
    await bombear(f);
    expect(semConexao(f)).toBe('Sem conexão com o servidor desde 14:45. Tentando de novo…');
    expect(el(f).querySelector('[data-atualizado]')).toBeNull();
    expect(el(f).querySelectorAll('ul[aria-label="Clientes aguardando"] > li')).toHaveLength(1);
  });

  it('CA37.2 falhas seguidas mantêm a hora da primeira; a recuperação volta a "Atualizado às" com a hora nova', async () => {
    const f = await abrir([esperando(1, 5)]);
    vi.setSystemTime(new Date(2026, 9, 16, 14, 45, 0));
    await tique(f);
    pedido().flush(null, { status: 0, statusText: 'x' });
    await bombear(f);
    vi.setSystemTime(new Date(2026, 9, 16, 15, 5, 0));
    await tique(f);
    pedido().flush(null, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(semConexao(f)).toContain('desde 14:45');
    vi.setSystemTime(new Date(2026, 9, 16, 15, 20, 0));
    await tique(f);
    pedido().flush([esperando(1, 5)]);
    await bombear(f);
    expect(el(f).querySelector('[data-sem-conexao]')).toBeNull();
    expect(atualizado(f)).toBe('Atualizado às 15:20');
  });

  it('CA37.2 depois de recuperar, uma nova falha conta de novo a partir da hora dela', async () => {
    const f = await abrir([esperando(1, 5)]);
    vi.setSystemTime(new Date(2026, 9, 16, 14, 45, 0));
    await tique(f);
    pedido().flush(null, { status: 500, statusText: 'x' });
    await bombear(f);
    vi.setSystemTime(new Date(2026, 9, 16, 15, 0, 0));
    await tique(f);
    pedido().flush([esperando(1, 5)]);
    await bombear(f);
    vi.setSystemTime(new Date(2026, 9, 16, 16, 10, 0));
    await tique(f);
    pedido().flush(null, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(semConexao(f)).toContain('desde 16:10');
  });

  it('CA37.2 falha na primeira carga (sem dados) mostra o erro da tela, não o alerta de conexão', async () => {
    const f = TestBed.createComponent(AguardandoPage);
    await bombear(f);
    pedido().flush({ detail: 'caiu' }, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(el(f).querySelector('[data-sem-conexao]')).toBeNull();
    expect(el(f).querySelector('[data-atualizado]')).toBeNull();
    expect(texto(el(f))).toContain('caiu');
  });

  it('CA37.2 fila vazia: nem "Atualizado às" nem alerta (nada para dizer que está atualizado)', async () => {
    const f = await abrir([]);
    expect(el(f).querySelector('[data-atualizado]')).toBeNull();
    expect(el(f).querySelector('[data-sem-conexao]')).toBeNull();
  });
});
