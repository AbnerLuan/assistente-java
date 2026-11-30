// Spec 38, CA38.13 (QR): passos numerados, "use o celular de {apelido}", "O código se renova sozinho", aviso ao
// fechar no meio do pareamento e "Tempo esgotado" só quando o tempo esgotou. API simulada e relógio falso.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { CONTEXTO_JANELA, JanelaRef } from '../atendimento/dialogo/janela-modal';
import { Numero, QrCode, Status } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { Avisos } from '../shared/avisos';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { ContextoQr, INTERVALO_QR_MS, QrDialog } from './qr.dialog';

@Component({ template: '' })
class Vazio {}

const QR_A = 'data:image/png;base64,AAAAqrPrimeiro';
// Hora local do relógio falso (vi.setSystemTime) nos testes de tempo
const AGORA = new Date('2026-10-16T12:00:00');

function numero(extra: Partial<Numero> = {}): Numero {
  return {
    id: 4,
    instancia: 'atend-joao',
    apelido: 'João - Vendas',
    telefone: null,
    status: 'conectando',
    status_em: null,
    principal: false,
    ativo: true,
    destino_padrao: null,
    conversas: 0,
    ...extra,
  };
}

function qr(base64: string, expiraEm: string | null): QrCode {
  return { base64, expira_em: expiraEm as string };
}

let http: HttpTestingController;
let ref: { fechar: ReturnType<typeof vi.fn> };

function criar(contexto: ContextoQr, perfil: 'ATENDIMENTO' | null = 'ATENDIMENTO'): ComponentFixture<QrDialog> {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  ref = { fechar: vi.fn() };
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      {
        provide: StatusService,
        useValue: { status: signal(perfil ? ({ perfil } as Status) : null), atualizar: vi.fn() },
      },
      { provide: EuService, useValue: { pode: () => true } },
      { provide: JanelaRef, useValue: ref },
      { provide: CONTEXTO_JANELA, useValue: contexto },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  const f = TestBed.createComponent(QrDialog);
  f.detectChanges();
  return f;
}

const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const texto = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
const avisos = () => TestBed.inject(Avisos).lista().map((a) => `${a.tipo}|${a.mensagem}`);

function tique(f: ComponentFixture<unknown>, ms = INTERVALO_QR_MS): void {
  vi.advanceTimersByTime(ms);
  f.detectChanges();
}

const pedidoQr = (): TestRequest => http.expectOne((r) => r.method === 'GET' && r.url === '/api/numeros/4/qr');

async function liquidar(f: ComponentFixture<unknown>): Promise<void> {
  await vi.advanceTimersByTimeAsync(0);
  f.detectChanges();
}

function botao(f: ComponentFixture<unknown>, rotulo: string): HTMLButtonElement {
  const b = Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).find((x) => texto(x) === rotulo);
  if (!b) throw new Error(`botão "${rotulo}" não encontrado`);
  return b;
}

beforeEach(() => {
  vi.useFakeTimers();
  vi.setSystemTime(AGORA);
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  localStorage.clear();
});

describe('CA38.13 QR: passos, apelido e renovação', () => {
  it('CA38.13 mostra os quatro passos numerados (lista ordenada) e o apelido do número', () => {
    const f = criar({ numero: numero(), qr: qr(QR_A, '2026-10-16T12:00:40') });
    const passos = el(f).querySelector('ol[data-passos]')!;
    expect(passos).not.toBeNull();
    expect(Array.from(passos.querySelectorAll('li')).map(texto)).toEqual([
      'Abra o WhatsApp.',
      'Toque em Aparelhos conectados.',
      'Toque em Conectar um aparelho.',
      'Aponte a câmera para este QR.',
    ]);
    expect(texto(el(f).querySelector('#qr-instrucao'))).toBe('Use o celular de João - Vendas:');
    f.destroy();
  });

  it('CA38.13 "O código se renova sozinho" aparece junto da imagem', () => {
    const f = criar({ numero: numero(), qr: qr(QR_A, '2026-10-16T12:00:40') });
    expect(texto(el(f).querySelector('[data-renova]'))).toBe('O código se renova sozinho.');
    f.destroy();
  });

  it('CA38.13 sem QR ainda ("Gerando o QR") não promete renovação', () => {
    const g = criar({ numero: numero(), qr: null });
    expect(el(g).querySelector('[data-renova]')).toBeNull();
    g.destroy();
  });

  it('CA38.13 apelido hostil (HTML, RTL, emoji) vira texto, nunca elemento', () => {
    const hostil = '<img src=x onerror=alert(1)> مرحبا 🌸';
    const f = criar({ numero: numero({ apelido: hostil }), qr: qr(QR_A, null) });
    expect(texto(el(f).querySelector('#qr-instrucao'))).toBe(`Use o celular de ${hostil}:`);
    expect(el(f).querySelector('#qr-instrucao img')).toBeNull();
    f.destroy();
  });
});

describe('CA38.13 QR: aviso ao fechar no meio do pareamento', () => {
  const AVISO = 'erro|O número fica em Conectando: use Reconectar para tentar de novo.';

  it('CA38.13 Fechar enquanto aguarda o QR avisa que o número fica em Conectando', async () => {
    const f = criar({ numero: numero(), qr: qr(QR_A, '2026-10-16T12:00:40') });
    botao(f, 'Fechar').click();
    expect(ref.fechar).toHaveBeenCalledWith(undefined);
    f.destroy(); // quem abriu a janela destrói o componente ao fechar
    expect(avisos()).toContain(AVISO);
  });

  it('CA38.13 destruir a janela (Esc, clique fora, voltar) no meio do pareamento também avisa', () => {
    const f = criar({ numero: numero(), qr: qr(QR_A, null) });
    f.destroy();
    expect(avisos().filter((a) => a === AVISO)).toHaveLength(1);
  });

  it('CA38.13 sem QR ainda ("Gerando o QR"): fechar também avisa', () => {
    const f = criar({ numero: numero(), qr: null });
    f.destroy();
    expect(avisos()).toContain(AVISO);
  });

  it('CA38.13 ao conectar o aviso não sai (o número não ficou em Conectando)', async () => {
    const f = criar({ numero: numero(), qr: qr(QR_A, null) });
    tique(f);
    pedidoQr().flush({ status: 'conectado', qr: null });
    await liquidar(f);
    http.expectOne('/api/numeros/4/status').flush({ status: 'conectado', telefone: '5542999990001', status_em: null });
    await liquidar(f);
    f.destroy();
    expect(avisos().some((a) => a.includes('fica em Conectando'))).toBe(false);
    expect(avisos()).toContain('sucesso|João - Vendas conectado: (42) 99999-0001.');
  });

  it('CA38.13 depois do esgotado (já mostrou o recado de Reconectar) fechar não repete o aviso', async () => {
    const f = criar({ numero: numero(), qr: qr(QR_A, '2026-10-16T12:00:10') });
    vi.setSystemTime(new Date('2026-10-16T12:00:30'));
    tique(f);
    pedidoQr().flush({ status: 'desconectado', qr: null });
    await liquidar(f);
    f.destroy();
    expect(avisos().some((a) => a.includes('fica em Conectando'))).toBe(false);
  });

  it('CA38.13 fechar o diálogo não deixa polling vivo: nenhuma consulta depois', () => {
    const f = criar({ numero: numero(), qr: qr(QR_A, null) });
    f.destroy();
    tique(f, INTERVALO_QR_MS * 5);
    http.expectNone(() => true);
  });
});

describe('CA38.13 QR: "Tempo esgotado" só quando o tempo esgotou', () => {
  const textoDaMensagem = (f: ComponentFixture<unknown>) => texto(el(f).querySelector('[data-esgotado]'));

  it('CA38.13 o QR passou da validade e o número caiu: "Tempo esgotado, tente Reconectar."', async () => {
    const f = criar({ numero: numero(), qr: qr(QR_A, '2026-10-16T12:00:40') });
    vi.setSystemTime(new Date('2026-10-16T12:01:00'));
    tique(f);
    pedidoQr().flush({ status: 'desconectado', qr: null });
    await liquidar(f);
    expect(textoDaMensagem(f)).toContain('Tempo esgotado, tente Reconectar.');
    f.destroy();
  });

  it('CA38.13 desconectou ANTES do fim do QR (ex.: sessão encerrada no celular): não diz "Tempo esgotado"', async () => {
    const f = criar({ numero: numero(), qr: qr(QR_A, '2026-10-16T12:00:40') });
    tique(f); // 12:00:03, o QR ainda vale
    pedidoQr().flush({ status: 'desconectado', qr: null });
    await liquidar(f);
    expect(textoDaMensagem(f)).toContain('O número está desconectado. Tente Reconectar.');
    expect(textoDaMensagem(f)).not.toContain('Tempo esgotado');
    f.destroy();
  });

  it('CA38.13 exatamente no instante do fim da validade conta como esgotado', async () => {
    const f = criar({ numero: numero(), qr: qr(QR_A, '2026-10-16T12:00:03') });
    tique(f); // Date.now() == expira_em
    pedidoQr().flush({ status: 'desconectado', qr: null });
    await liquidar(f);
    expect(textoDaMensagem(f)).toContain('Tempo esgotado');
    f.destroy();
  });

  it('CA38.13 um segundo antes do fim da validade não conta', async () => {
    const f = criar({ numero: numero(), qr: qr(QR_A, '2026-10-16T12:00:04') });
    tique(f);
    pedidoQr().flush({ status: 'desconectado', qr: null });
    await liquidar(f);
    expect(textoDaMensagem(f)).not.toContain('Tempo esgotado');
    f.destroy();
  });

  it('CA38.13 sem expira_em (nulo) ou com data inválida nunca diz "Tempo esgotado"', async () => {
    for (const expira of [null, 'não é data', '']) {
      TestBed.resetTestingModule();
      const f = criar({ numero: numero(), qr: qr(QR_A, expira) });
      tique(f);
      pedidoQr().flush({ status: 'desconectado', qr: null });
      await liquidar(f);
      expect(textoDaMensagem(f), String(expira)).not.toContain('Tempo esgotado');
      f.destroy();
    }
  });

  it('CA38.13 sem QR inicial (nunca houve validade) e desconectado: não diz "Tempo esgotado"', async () => {
    const f = criar({ numero: numero(), qr: null });
    vi.setSystemTime(new Date('2026-10-16T13:00:00'));
    tique(f);
    pedidoQr().flush({ status: 'desconectado', qr: null });
    await liquidar(f);
    expect(textoDaMensagem(f)).not.toContain('Tempo esgotado');
    f.destroy();
  });

  it('CA38.13 QR novo renova a validade: o esgotado de antes não vale para o próximo QR', async () => {
    const f = criar({ numero: numero(), qr: qr(QR_A, '2026-10-16T12:00:02') });
    vi.setSystemTime(new Date('2026-10-16T12:00:10'));
    tique(f);
    pedidoQr().flush({ status: 'conectando', qr: qr('data:image/png;base64,NOVO', '2026-10-16T12:05:00') });
    await liquidar(f);
    tique(f);
    pedidoQr().flush({ status: 'desconectado', qr: null });
    await liquidar(f);
    expect(textoDaMensagem(f)).not.toContain('Tempo esgotado');
    f.destroy();
  });

  it('CA38.13 Reconectar sem QR na resposta: o desconectado seguinte não herda a validade do QR antigo', async () => {
    const f = criar({ numero: numero(), qr: qr(QR_A, '2026-10-16T12:00:10') });
    vi.setSystemTime(new Date('2026-10-16T12:00:30'));
    tique(f);
    pedidoQr().flush({ status: 'desconectado', qr: null });
    await liquidar(f);
    expect(textoDaMensagem(f)).toContain('Tempo esgotado');
    // Reconectar volta a aguardar, mas a Evolution ainda não gerou o QR
    botao(f, 'Reconectar').click();
    http.expectOne('/api/numeros/4/reconectar').flush({ status: 'conectando', qr: null });
    await liquidar(f);
    expect(el(f).querySelector('[data-esgotado]')).toBeNull();
    // Cai antes de qualquer QR novo: não houve QR para expirar
    tique(f);
    pedidoQr().flush({ status: 'desconectado', qr: null });
    await liquidar(f);
    expect(textoDaMensagem(f)).not.toContain('Tempo esgotado');
    f.destroy();
  });
});
