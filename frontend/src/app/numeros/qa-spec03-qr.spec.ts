// QA da spec 03 (painel): modal do QR (CA03.8).
// Ataques: troca da imagem quando o base64 muda (e não some quando a resposta vem sem QR),
// fechamento ao conectar mostrando o telefone (e mesmo com /status falhando), tempo esgotado,
// erro no polling (500, 502 traduzido, rede) que não pode parar o polling nem travar o modal,
// Evolution lenta (exhaustMap: nada empilha), polling que para ao destruir/fechar (sem nenhuma
// requisição depois), Reconectar depois do esgotado, apelido com emoji, QR fora de log e storage.
// API sempre simulada (HttpTestingController) e relógio falso (vi.useFakeTimers).
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { CONTEXTO_JANELA, JanelaModal, JanelaRef } from '../atendimento/dialogo/janela-modal';
import { Numero, QrCode } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { Avisos } from '../shared/avisos';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { ContextoQr, INTERVALO_QR_MS, QrDialog } from './qr.dialog';

@Component({ template: '' })
class Vazio {}

const QR_A = 'data:image/png;base64,AAAAqrPrimeiro';
const QR_B = 'data:image/png;base64,BBBBqrSegundo';
const QR_C = 'data:image/png;base64,CCCCqrReconectado';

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

function qr(base64: string): QrCode {
  return { base64, expira_em: '2026-10-16T12:00:40' };
}

let http: HttpTestingController;
let ref: { fechar: ReturnType<typeof vi.fn> };

function configurar(contexto: ContextoQr): void {
  localStorage.clear();
  sessionStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  ref = { fechar: vi.fn() };
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      // Spec 37 (D6): a janela lê o perfil e as permissões; sem perfil, ela fecha ao conectar como antes
      { provide: StatusService, useValue: { status: signal(null), atualizar: vi.fn() } },
      { provide: EuService, useValue: { pode: () => true } },
      { provide: JanelaRef, useValue: ref },
      { provide: CONTEXTO_JANELA, useValue: contexto },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

function criar(contexto: ContextoQr = { numero: numero(), qr: qr(QR_A) }): ComponentFixture<QrDialog> {
  configurar(contexto);
  const f = TestBed.createComponent(QrDialog);
  f.detectChanges();
  return f;
}

function el(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function imagem(f: ComponentFixture<unknown>): string | null {
  return el(f).querySelector('img[data-qr]')?.getAttribute('src') ?? null;
}

function alerta(f: ComponentFixture<unknown>): string {
  return (el(f).querySelector('[role="alert"]')?.textContent ?? '').trim();
}

function texto(f: ComponentFixture<unknown>): string {
  return (el(f).textContent ?? '').replace(/\s+/g, ' ').trim();
}

function tique(f: ComponentFixture<unknown>, ms = INTERVALO_QR_MS): void {
  vi.advanceTimersByTime(ms);
  f.detectChanges();
}

function pedidoQr(id = 4): TestRequest {
  return http.expectOne((r) => r.method === 'GET' && r.url === `/api/numeros/${id}/qr`);
}

function nenhumPedido(): void {
  http.expectNone(() => true);
}

function botao(f: ComponentFixture<unknown>, rotulo: string): HTMLButtonElement | undefined {
  return Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).find(
    (b) => (b.textContent ?? '').replace(/\s+/g, ' ').trim() === rotulo,
  );
}

beforeEach(() => {
  vi.useFakeTimers();
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  localStorage.clear();
  sessionStorage.clear();
  document.querySelectorAll('app-janela-modal').forEach((h) => h.remove());
});

describe('CA03.8 modal do QR: troca de QR', () => {
  it('test_ca03_8_troca_de_qr: mostra o QR inicial e troca a imagem quando o base64 muda', () => {
    const f = criar();
    expect(imagem(f)).toBe(QR_A);
    // Spec 38 (D12): os passos viram uma lista numerada, com o apelido do número
    expect(texto(f)).toContain('Use o celular de João - Vendas');
    const dom = f.nativeElement as HTMLElement;
    expect(Array.from(dom.querySelectorAll('[data-passos] li')).map((li) => (li.textContent ?? '').trim())).toEqual([
      'Abra o WhatsApp.',
      'Toque em Aparelhos conectados.',
      'Toque em Conectar um aparelho.',
      'Aponte a câmera para este QR.',
    ]);
    expect((dom.querySelector('[data-renova]')?.textContent ?? '').trim()).toBe('O código se renova sozinho.');
    // Nada antes dos 3 s
    vi.advanceTimersByTime(INTERVALO_QR_MS - 1);
    nenhumPedido();
    tique(f, 1);
    const r = pedidoQr();
    expect(r.request.headers.get('Authorization')).toBe('Bearer tok');
    r.flush({ status: 'conectando', qr: qr(QR_B) });
    f.detectChanges();
    expect(imagem(f)).toBe(QR_B);
    expect(el(f).querySelectorAll('img[data-qr]').length).toBe(1);
    f.destroy();
  });

  it('mesmo QR na resposta seguinte mantém a imagem; sem QR (Evolution gerando) mantém o último', () => {
    const f = criar();
    tique(f);
    pedidoQr().flush({ status: 'conectando', qr: qr(QR_A) });
    f.detectChanges();
    expect(imagem(f)).toBe(QR_A);
    tique(f);
    pedidoQr().flush({ status: 'conectando', qr: null });
    f.detectChanges();
    expect(imagem(f)).toBe(QR_A);
    tique(f);
    pedidoQr().flush({ status: 'conectando', qr: { base64: '', expira_em: 'x' } });
    f.detectChanges();
    expect(imagem(f)).toBe(QR_A);
    f.destroy();
  });

  it('abre sem QR (conectar-novo devolveu qr null): mostra "Gerando o QR…" e depois a imagem', () => {
    const f = criar({ numero: numero(), qr: null });
    expect(imagem(f)).toBeNull();
    expect(texto(f)).toContain('Gerando o QR');
    tique(f);
    pedidoQr().flush({ status: 'conectando', qr: qr(QR_B) });
    f.detectChanges();
    expect(imagem(f)).toBe(QR_B);
    f.destroy();
  });

  it('várias trocas seguidas: cada 3 s uma consulta e a imagem segue a última', () => {
    const f = criar();
    for (let i = 0; i < 5; i++) {
      tique(f);
      pedidoQr().flush({ status: 'conectando', qr: qr(`data:image/png;base64,Q${i}`) });
      f.detectChanges();
      expect(imagem(f)).toBe(`data:image/png;base64,Q${i}`);
    }
    f.destroy();
  });
});

describe('CA03.8 modal do QR: fechamento ao conectar', () => {
  it('test_ca03_8_fecha_ao_conectar: consulta /status, mostra o telefone e fecha com "conectado"', () => {
    const f = criar();
    tique(f);
    pedidoQr().flush({ status: 'conectado', qr: null });
    f.detectChanges();
    // QR some da tela assim que conecta
    expect(imagem(f)).toBeNull();
    const st = http.expectOne('/api/numeros/4/status');
    expect(st.request.method).toBe('GET');
    expect(ref.fechar).not.toHaveBeenCalled();
    st.flush({ status: 'conectado', telefone: '5542999887766', status_em: '2026-10-16T12:01:00' });
    f.detectChanges();
    expect(ref.fechar).toHaveBeenCalledTimes(1);
    expect(ref.fechar).toHaveBeenCalledWith('conectado');
    const avisos = TestBed.inject(Avisos).lista();
    expect(avisos.map((a) => a.tipo)).toEqual(['sucesso']);
    expect(avisos[0].mensagem).toContain('(42) 99988-7766');
    expect(avisos[0].mensagem).toContain('João - Vendas');
    // Depois de conectar, o polling acabou
    tique(f, INTERVALO_QR_MS * 10);
    nenhumPedido();
    f.destroy();
  });

  it('/status falha depois de conectar: fecha mesmo assim, sem telefone e sem aviso de erro', () => {
    const f = criar();
    tique(f);
    pedidoQr().flush({ status: 'conectado', qr: null });
    http.expectOne('/api/numeros/4/status').flush('x', { status: 502, statusText: 'Bad Gateway' });
    f.detectChanges();
    expect(ref.fechar).toHaveBeenCalledWith('conectado');
    const avisos = TestBed.inject(Avisos).lista();
    expect(avisos.map((a) => a.tipo)).toEqual(['sucesso']);
    expect(avisos[0].mensagem).toBe('João - Vendas conectado.');
    tique(f, INTERVALO_QR_MS * 5);
    nenhumPedido();
    f.destroy();
  });

  it('telefone null no /status: aviso sem "null"', () => {
    const f = criar();
    tique(f);
    pedidoQr().flush({ status: 'conectado', qr: null });
    http.expectOne('/api/numeros/4/status').flush({ status: 'conectado', telefone: null, status_em: null });
    const m = TestBed.inject(Avisos).lista()[0].mensagem;
    expect(m).not.toContain('null');
    expect(m).not.toContain('undefined');
    f.destroy();
  });

  it('apelido com emoji e acentos é preservado no título e no aviso', () => {
    const apelido = 'Joãozinho 🚀 Ação ✓ — وكيل';
    const f = criar({ numero: numero({ apelido }), qr: qr(QR_A) });
    expect(texto(f)).toContain(`Conectar ${apelido}`);
    expect(el(f).querySelector('img[data-qr]')?.getAttribute('alt')).toContain(apelido);
    tique(f);
    pedidoQr().flush({ status: 'conectado', qr: null });
    http.expectOne('/api/numeros/4/status').flush({ status: 'conectado', telefone: '554299', status_em: null });
    expect(TestBed.inject(Avisos).lista()[0].mensagem).toBe(`${apelido} conectado: 554299.`);
    f.destroy();
  });
});

describe('CA03.8 modal do QR: tempo esgotado', () => {
  it('test_ca03_8_tempo_esgotado: desconectado mostra a mensagem, some o QR e o polling para', () => {
    const f = criar();
    tique(f);
    pedidoQr().flush({ status: 'desconectado', qr: null });
    f.detectChanges();
    const esgotado = el(f).querySelector('[data-esgotado]');
    expect(esgotado).not.toBeNull();
    expect(esgotado!.textContent?.trim()).toBe('Tempo esgotado, tente Reconectar.');
    expect(imagem(f)).toBeNull();
    expect(ref.fechar).not.toHaveBeenCalled();
    tique(f, INTERVALO_QR_MS * 10);
    nenhumPedido();
    f.destroy();
  });

  it('desconectado mesmo trazendo um QR: não mostra QR velho', () => {
    const f = criar();
    tique(f);
    pedidoQr().flush({ status: 'desconectado', qr: qr(QR_B) });
    f.detectChanges();
    expect(imagem(f)).toBeNull();
    expect(el(f).querySelector('[data-esgotado]')).not.toBeNull();
    f.destroy();
  });

  it('Reconectar depois do esgotado: novo QR na tela e o polling recomeça', () => {
    const f = criar();
    tique(f);
    pedidoQr().flush({ status: 'desconectado', qr: null });
    f.detectChanges();
    botao(f, 'Reconectar')!.click();
    f.detectChanges();
    const rec = http.expectOne('/api/numeros/4/reconectar');
    expect(rec.request.method).toBe('POST');
    // Botão desabilitado enquanto espera: dois cliques não viram dois pedidos
    expect(botao(f, 'Reconectar')?.disabled ?? true).toBe(true);
    botao(f, 'Reconectar')?.click();
    http.expectNone('/api/numeros/4/reconectar');
    rec.flush({ status: 'conectando', qr: qr(QR_C) });
    f.detectChanges();
    expect(el(f).querySelector('[data-esgotado]')).toBeNull();
    expect(imagem(f)).toBe(QR_C);
    tique(f);
    pedidoQr().flush({ status: 'conectando', qr: qr(QR_B) });
    f.detectChanges();
    expect(imagem(f)).toBe(QR_B);
    f.destroy();
  });

  it('Reconectar com 502 evolution_licenca: mensagem traduzida e continua no esgotado', () => {
    const f = criar();
    tique(f);
    pedidoQr().flush({ status: 'desconectado', qr: null });
    f.detectChanges();
    botao(f, 'Reconectar')!.click();
    http
      .expectOne('/api/numeros/4/reconectar')
      .flush({ ok: false, erro: 'evolution_licenca' }, { status: 502, statusText: 'Bad Gateway' });
    f.detectChanges();
    expect(alerta(f)).toContain('O serviço de conexão com o WhatsApp está sem licença ativa');
    expect(el(f).querySelector('[data-esgotado]')).not.toBeNull();
    expect(botao(f, 'Reconectar')!.disabled).toBe(false);
    tique(f, INTERVALO_QR_MS * 3);
    nenhumPedido();
    f.destroy();
  });

  it('Reconectar devolve conectado direto: fecha como conectado', () => {
    const f = criar();
    tique(f);
    pedidoQr().flush({ status: 'desconectado', qr: null });
    f.detectChanges();
    botao(f, 'Reconectar')!.click();
    http.expectOne('/api/numeros/4/reconectar').flush({ status: 'conectado', qr: null });
    http.expectOne('/api/numeros/4/status').flush({ status: 'conectado', telefone: '5511', status_em: null });
    expect(ref.fechar).toHaveBeenCalledWith('conectado');
    tique(f, INTERVALO_QR_MS * 3);
    nenhumPedido();
    f.destroy();
  });
});

describe('modal do QR: erro no polling não para nem trava', () => {
  for (const [nome, corpo, opcoes, esperado] of [
    ['500 genérico', 'boom', { status: 500, statusText: 'ISE' }, 'Não foi possível consultar o QR.'],
    [
      '502 evolution_indisponivel',
      { ok: false, erro: 'evolution_indisponivel' },
      { status: 502, statusText: 'Bad Gateway' },
      'O serviço de conexão com o WhatsApp não respondeu',
    ],
    [
      '502 evolution_licenca',
      { ok: false, erro: 'evolution_licenca' },
      { status: 502, statusText: 'Bad Gateway' },
      'O serviço de conexão com o WhatsApp está sem licença ativa',
    ],
    ['404', { detail: 'Número não encontrado' }, { status: 404, statusText: 'NF' }, 'Número não encontrado'],
    [
      '502 com código desconhecido',
      { ok: false, erro: 'outra_coisa' },
      { status: 502, statusText: 'Bad Gateway' },
      'Não foi possível consultar o QR.',
    ],
  ] as const) {
    it(`${nome}: mostra "${esperado}", mantém o QR e consulta de novo no próximo tique`, () => {
      const f = criar();
      tique(f);
      pedidoQr().flush(corpo, opcoes);
      f.detectChanges();
      expect(alerta(f)).toContain(esperado);
      expect(imagem(f)).toBe(QR_A);
      expect(ref.fechar).not.toHaveBeenCalled();
      // O polling continua
      tique(f);
      pedidoQr().flush({ status: 'conectando', qr: qr(QR_B) });
      f.detectChanges();
      expect(imagem(f)).toBe(QR_B);
      // Sucesso limpa o erro
      expect(alerta(f)).toBe('');
      f.destroy();
    });
  }

  it('erro de rede (status 0): mensagem de sem conexão e o polling segue', () => {
    const f = criar();
    tique(f);
    pedidoQr().error(new ProgressEvent('error'));
    f.detectChanges();
    expect(alerta(f)).toContain('Sem conexão com o servidor.');
    tique(f);
    pedidoQr().flush({ status: 'conectando', qr: qr(QR_B) });
    f.detectChanges();
    expect(imagem(f)).toBe(QR_B);
    f.destroy();
  });

  it('dez erros seguidos não param o polling; o Fechar continua funcionando', () => {
    const f = criar();
    for (let i = 0; i < 10; i++) {
      tique(f);
      pedidoQr().flush('x', { status: 500, statusText: 'ISE' });
    }
    f.detectChanges();
    botao(f, 'Fechar')!.click();
    expect(ref.fechar).toHaveBeenCalledTimes(1);
    expect(ref.fechar.mock.calls[0][0]).toBeUndefined();
    f.destroy();
  });

  it('Evolution lenta: com uma consulta pendente, os tiques seguintes não empilham pedidos', () => {
    const f = criar();
    tique(f);
    const lenta = pedidoQr();
    tique(f, INTERVALO_QR_MS * 5);
    // expectOne acima já consumiu; nenhum outro pedido pode ter saído
    nenhumPedido();
    lenta.flush({ status: 'conectando', qr: qr(QR_B) });
    f.detectChanges();
    expect(imagem(f)).toBe(QR_B);
    tique(f);
    pedidoQr().flush({ status: 'conectando', qr: qr(QR_A) });
    f.destroy();
  });
});

describe('modal do QR: polling para ao fechar/destruir', () => {
  it('destruir o componente: nenhuma requisição depois', () => {
    const f = criar();
    tique(f);
    pedidoQr().flush({ status: 'conectando', qr: qr(QR_B) });
    f.destroy();
    vi.advanceTimersByTime(INTERVALO_QR_MS * 20);
    nenhumPedido();
  });

  it('destruir com consulta pendente: o pedido é cancelado e a resposta não reabre nada', () => {
    const f = criar();
    tique(f);
    const pendente = pedidoQr();
    f.destroy();
    expect(pendente.cancelled).toBe(true);
    vi.advanceTimersByTime(INTERVALO_QR_MS * 20);
    nenhumPedido();
    expect(ref.fechar).not.toHaveBeenCalled();
  });

  it('destruir durante o Reconectar: resposta tardia não reinicia o polling', () => {
    const f = criar();
    tique(f);
    pedidoQr().flush({ status: 'desconectado', qr: null });
    f.detectChanges();
    botao(f, 'Reconectar')!.click();
    const rec = http.expectOne('/api/numeros/4/reconectar');
    f.destroy();
    if (!rec.cancelled) rec.flush({ status: 'conectando', qr: qr(QR_C) });
    vi.advanceTimersByTime(INTERVALO_QR_MS * 20);
    nenhumPedido();
  });

  it('destruir durante o /status depois de conectar: nada de polling novo', () => {
    const f = criar();
    tique(f);
    pedidoQr().flush({ status: 'conectado', qr: null });
    const st = http.expectOne('/api/numeros/4/status');
    f.destroy();
    if (!st.cancelled) st.flush({ status: 'conectado', telefone: '1', status_em: null });
    vi.advanceTimersByTime(INTERVALO_QR_MS * 20);
    nenhumPedido();
  });
});

describe('modal do QR: o QR fica só na tela', () => {
  it('nenhum console (log/info/warn/error/debug) nem storage recebe o base64', () => {
    const espioes = (['log', 'info', 'warn', 'error', 'debug'] as const).map((m) =>
      vi.spyOn(console, m).mockImplementation(() => undefined),
    );
    const f = criar();
    tique(f);
    pedidoQr().flush({ status: 'conectando', qr: qr(QR_B) });
    tique(f);
    pedidoQr().flush('x', { status: 500, statusText: 'ISE' });
    tique(f);
    pedidoQr().flush({ status: 'conectado', qr: null });
    http.expectOne('/api/numeros/4/status').flush({ status: 'conectado', telefone: '1', status_em: null });
    f.detectChanges();
    const registrado = espioes.flatMap((e) => e.mock.calls).map((c) => JSON.stringify(c.map(String)));
    for (const linha of registrado) {
      expect(linha).not.toContain('AAAAqr');
      expect(linha).not.toContain('BBBBqr');
    }
    const storage = JSON.stringify({ ...localStorage }) + JSON.stringify({ ...sessionStorage });
    expect(storage).not.toContain('AAAAqr');
    expect(storage).not.toContain('BBBBqr');
    // Nem nos avisos
    expect(JSON.stringify(TestBed.inject(Avisos).lista())).not.toContain('qr');
    f.destroy();
  });

  it('o QR some do DOM ao conectar (quem vê a tela depois não pareia)', () => {
    const f = criar();
    tique(f);
    pedidoQr().flush({ status: 'conectado', qr: null });
    f.detectChanges();
    expect(el(f).innerHTML).not.toContain('AAAAqr');
    http.expectOne('/api/numeros/4/status').flush({ status: 'conectado', telefone: '1', status_em: null });
    f.destroy();
  });
});

// Com a janela de verdade (JanelaModal, spec 21): o Fechar destrói o componente e o polling acaba.
// O jsdom não implementa showModal/close: os métodos são substituídos no protótipo e restaurados.
describe('modal do QR aberto pela JanelaModal', () => {
  let originalShowModal: PropertyDescriptor | undefined;
  let originalClose: PropertyDescriptor | undefined;

  beforeEach(() => {
    originalShowModal = Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'showModal');
    originalClose = Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'close');
    Object.defineProperty(HTMLDialogElement.prototype, 'showModal', {
      configurable: true,
      writable: true,
      value: function (this: HTMLDialogElement) {
        this.setAttribute('open', '');
      },
    });
    Object.defineProperty(HTMLDialogElement.prototype, 'close', {
      configurable: true,
      writable: true,
      value: function (this: HTMLDialogElement) {
        this.removeAttribute('open');
      },
    });
  });

  afterEach(() => {
    if (originalShowModal) Object.defineProperty(HTMLDialogElement.prototype, 'showModal', originalShowModal);
    else delete (HTMLDialogElement.prototype as unknown as Record<string, unknown>)['showModal'];
    if (originalClose) Object.defineProperty(HTMLDialogElement.prototype, 'close', originalClose);
    else delete (HTMLDialogElement.prototype as unknown as Record<string, unknown>)['close'];
  });

  it('Fechar: o diálogo sai do DOM e nenhuma consulta acontece depois', async () => {
    configurar({ numero: numero(), qr: qr(QR_A) });
    vi.useRealTimers();
    vi.useFakeTimers({ shouldAdvanceTime: false, toFake: ['setInterval', 'clearInterval'] });
    const janelas = TestBed.inject(JanelaModal);
    const aberto = janelas.abrir(QrDialog, {
      idTitulo: 'qr-titulo',
      idDescricao: 'qr-instrucao',
      contexto: { numero: numero(), qr: qr(QR_A) },
    });
    let fechouCom: unknown = 'nao-fechou';
    aberto.subscribe((r) => (fechouCom = r));
    await new Promise((r) => setTimeout(r, 0));
    TestBed.tick();
    const img = document.querySelector('img[data-qr]');
    expect(img?.getAttribute('src')).toBe(QR_A);
    vi.advanceTimersByTime(INTERVALO_QR_MS);
    pedidoQr().flush({ status: 'conectando', qr: qr(QR_B) });
    TestBed.tick();
    expect(document.querySelector('img[data-qr]')?.getAttribute('src')).toBe(QR_B);
    const fechar = Array.from(document.querySelectorAll<HTMLButtonElement>('button')).find(
      (b) => b.textContent?.trim() === 'Fechar' && !b.getAttribute('aria-label'),
    );
    expect(fechar).toBeDefined();
    fechar!.click();
    TestBed.tick();
    for (let i = 0; i < 5; i++) await new Promise((r) => setTimeout(r, 50));
    TestBed.tick();
    expect(fechouCom).toBeUndefined();
    vi.advanceTimersByTime(INTERVALO_QR_MS * 20);
    nenhumPedido();
    expect(document.querySelector('img[data-qr]')).toBeNull();
    expect(document.querySelector('app-janela-modal')).toBeNull();
  });
});
