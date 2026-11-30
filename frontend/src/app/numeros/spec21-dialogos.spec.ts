// QA da spec 21 (painel): diálogos de Números no design system (NovoNumeroDialog e QrDialog).
// CA21.1 (só otz-/pi/novo-numero/qr-dialog), CA21.15 (Conectar novo: campos, ids, aria-invalid,
// aria-describedby, erros com ícone, Conectar desabilitado, POST com apelido aparado, 409 neutro,
// outros erros pelo mensagemNumeros em role=alert, Cancelar e Esc sem POST, QR ou "já está conectado"
// depois), CA21.16 (QR: gerando, imagem na moldura dentro do aria-live, troca, esgotado com
// Reconectar, conectado, erros, Fechar e Esc sem /qr depois), CA21.18 (vocabulário).
// Ataques: Esc com o envio do Conectar novo em voo (a resposta que chega depois não abre o QR nem
// quebra), duplo envio, só espaços no apelido, identificador com maiúscula/espaço/41 caracteres,
// fechar o QR com uma consulta em voo (a resposta não reabre o polling), fechar com o Reconectar em
// voo, fechar com o /status em voo, duplo clique no Reconectar, apelido hostil (HTML, RTL, emoji).
// JanelaRef falsa nos testes do componente; JanelaModal real (showModal/close substituídos) nos fluxos.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Subscription } from 'rxjs';
import { CONTEXTO_JANELA, JanelaModal, JanelaRef } from '../atendimento/dialogo/janela-modal';
import { LIMITE_NOME, Numero, NumeroCriado, QrCode, Status } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { Avisos } from '../shared/avisos';
import { NovoNumeroDialog } from './novo-numero.dialog';
import { NumerosPage } from './numeros.page';
import { NumerosService } from './numeros.service';
import { ContextoQr, INTERVALO_QR_MS, QrDialog, ResultadoQr } from './qr.dialog';

@Component({ template: '' })
class Vazio {}

const QR_A = 'data:image/png;base64,AAAA';
const QR_B = 'data:image/png;base64,BBBB';

function numero(extra: Partial<Numero> = {}): Numero {
  return {
    id: 4,
    instancia: 'atend-exemplo',
    apelido: 'Ana Exemplo',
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

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar = vi.fn();
}

let http: HttpTestingController;
let ref: { fechar: ReturnType<typeof vi.fn> };
let statusFalso: StatusFalso;

function configurar(contexto?: ContextoQr, comRefFalsa = true): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  ref = { fechar: vi.fn() };
  statusFalso = new StatusFalso();
  statusFalso.status.set({
    evolution: { estado: 'open' },
    conversas: { total: 0, autorizadas: 0, pendentes: 0 },
    ultima_mensagem_em: null,
    perfil: 'ATENDIMENTO',
  } as Status);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: StatusService, useValue: statusFalso },
      ...(comRefFalsa
        ? [
            { provide: JanelaRef, useValue: ref },
            { provide: CONTEXTO_JANELA, useValue: contexto },
          ]
        : []),
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).definirMaster();
  TestBed.inject(NumerosService).lista.set([]);
}

function el(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function texto(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

async function bombear(f?: ComponentFixture<unknown>, vezes = 3): Promise<void> {
  for (let i = 0; i < vezes; i++) {
    f?.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  f?.detectChanges();
}

function botaoTexto(raiz: ParentNode, rotulo: string): HTMLButtonElement | undefined {
  return Array.from(raiz.querySelectorAll<HTMLButtonElement>('button')).find((b) => texto(b) === rotulo);
}

function digitar(i: HTMLInputElement, v: string): void {
  i.value = v;
  i.dispatchEvent(new Event('input'));
  i.dispatchEvent(new Event('blur'));
}

function avisos(): string[] {
  return TestBed.inject(Avisos)
    .lista()
    .map((a) => `${a.tipo}|${a.mensagem}`);
}

function foraDaAjuda(raiz: Element): Element[] {
  return Array.from(raiz.querySelectorAll('*')).filter((e) => !e.closest('app-ajuda, app-como-funciona, app-apoio'));
}

function conferirClasses(raiz: Element): void {
  for (const e of foraDaAjuda(raiz)) {
    for (const c of Array.from(e.classList)) {
      expect(/^(otz-|pi$|pi-|novo-numero|qr-dialog|janela-modal|ng-)/.test(c), `${e.tagName}.${c}`).toBe(true);
    }
    for (const a of Array.from(e.attributes)) expect(/^(hlm|brn)/i.test(a.name), `${e.tagName}[${a.name}]`).toBe(false);
  }
  expect(foraDaAjuda(raiz).filter((e) => /^(NG-ICON|HLM-SPINNER)$/.test(e.tagName))).toEqual([]);
  for (const i of Array.from(raiz.querySelectorAll('i')).filter((x) => !x.closest('app-ajuda, app-apoio'))) {
    expect(i.classList.contains('pi'), i.outerHTML).toBe(true);
    expect(i.getAttribute('aria-hidden'), i.outerHTML).toBe('true');
  }
}

const PROIBIDAS: RegExp[] = [/atendentes?/i, /assistente/i, /vendedor/i, /\bbot\b/i, /evolution|manager/i, /[A-Z]+_[A-Z_]+/];

function vocabulario(raiz: Element): string[] {
  const achados: string[] = [];
  const pedacos = [raiz.textContent ?? ''];
  for (const e of Array.from(raiz.querySelectorAll('*'))) {
    for (const a of ['title', 'aria-label', 'placeholder', 'alt']) {
      const v = e.getAttribute(a);
      if (v) pedacos.push(v);
    }
  }
  for (const p of pedacos) for (const r of PROIBIDAS) if (r.test(p)) achados.push(`${r}: ${p.slice(0, 160)}`);
  return achados;
}

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  localStorage.clear();
  document.querySelectorAll('app-janela-modal, app-dialogo-confirmacao').forEach((h) => h.remove());
});

// ===========================================================================================
describe('CA21.15 Conectar novo número (componente)', () => {
  let f: ComponentFixture<NovoNumeroDialog>;

  function instancia(): HTMLInputElement {
    return el(f).querySelector<HTMLInputElement>('#novo-numero-instancia')!;
  }

  function apelido(): HTMLInputElement {
    return el(f).querySelector<HTMLInputElement>('#novo-numero-apelido')!;
  }

  function conectar(): HTMLButtonElement {
    return el(f).querySelector<HTMLButtonElement>('button[type="submit"]')!;
  }

  function enviar(): void {
    el(f).querySelector('form')!.dispatchEvent(new Event('submit'));
  }

  async function preencher(i = 'atend-exemplo', a = 'Ana Exemplo'): Promise<void> {
    digitar(instancia(), i);
    digitar(apelido(), a);
    await bombear(f);
  }

  function pedidoCriar(): TestRequest {
    return http.expectOne((r) => r.method === 'POST' && r.url === '/api/numeros/conectar-novo');
  }

  beforeEach(async () => {
    configurar();
    f = TestBed.createComponent(NovoNumeroDialog);
    await bombear(f);
  });

  afterEach(() => f.destroy());

  it('test_ca21_1_novo_numero: só otz-/pi/novo-numero, sem hlm/brn/ng-icon (também com erros)', async () => {
    conferirClasses(el(f));
    await preencher('', ' ');
    conferirClasses(el(f));
    await preencher();
    enviar();
    await bombear(f);
    pedidoCriar().flush({ detail: 'x' }, { status: 409, statusText: 'x' });
    await bombear(f);
    conferirClasses(el(f));
  });

  it('test_ca21_15_campos_ids_e_dica: título, descrição, labels, maxlength, placeholder e aria-describedby', () => {
    expect(texto(el(f).querySelector('#novo-numero-titulo'))).toBe('Conectar novo número');
    expect(texto(el(f).querySelector('#novo-numero-descricao'))).toBe('Cria a conexão e mostra o QR para parear o celular.');
    expect(texto(el(f).querySelector('label[for="novo-numero-instancia"]'))).toBe('Identificador da conexão');
    expect(texto(el(f).querySelector('label[for="novo-numero-apelido"]'))).toBe('Apelido');
    expect(instancia().getAttribute('maxlength')).toBe('40');
    expect(instancia().getAttribute('placeholder')).toBe('atend-joao');
    expect(apelido().getAttribute('maxlength')).toBe(String(LIMITE_NOME));
    expect(instancia().getAttribute('aria-describedby')).toBe('novo-numero-instancia-dica');
    expect(texto(el(f).querySelector('#novo-numero-instancia-dica'))).toContain('Não muda depois');
    expect(apelido().getAttribute('aria-describedby')).toBe('novo-numero-apelido-apoio');
    expect(el(f).querySelector('app-apoio#novo-numero-apelido-apoio[chave="numeros.apelido"]')).not.toBeNull();
    for (const i of [instancia(), apelido()]) {
      expect(i.hasAttribute('aria-invalid')).toBe(false);
      expect(i.classList.contains('otz-campo__controle')).toBe(true);
      expect(i.closest('.otz-campo')!.classList.contains('otz-campo--invalido')).toBe(false);
    }
    expect(conectar().disabled).toBe(false); // Spec 37 (D1): nunca desabilita por campo inválido
    expect(texto(conectar())).toBe('Conectar');
    expect(botaoTexto(el(f), 'Cancelar')!.classList.contains('otz-botao--secundario')).toBe(true);
  });

  it('test_ca21_15_erros_com_icone: vazio, padrão inválido e apelido só com espaços', async () => {
    await preencher('', '   ');
    const erroI = el(f).querySelector('#novo-numero-instancia-erro')!;
    expect(erroI.classList.contains('otz-campo__erro')).toBe(true);
    expect(texto(erroI)).toBe('Informe o identificador.');
    expect(erroI.querySelector('i.pi.pi-exclamation-circle[aria-hidden="true"]')).not.toBeNull();
    expect(instancia().getAttribute('aria-invalid')).toBe('true');
    expect(instancia().getAttribute('aria-describedby')).toBe('novo-numero-instancia-erro novo-numero-instancia-dica');
    expect(instancia().closest('.otz-campo')!.classList.contains('otz-campo--invalido')).toBe(true);
    const erroA = el(f).querySelector('#novo-numero-apelido-erro')!;
    expect(texto(erroA)).toBe('Informe o apelido.');
    expect(apelido().getAttribute('aria-invalid')).toBe('true');
    expect(apelido().getAttribute('aria-describedby')).toBe('novo-numero-apelido-erro novo-numero-apelido-apoio');
    expect(apelido().closest('.otz-campo')!.classList.contains('otz-campo--invalido')).toBe(true);
    for (const v of ['Atend-Ana', 'atend ana', 'atend.ana', 'á'.repeat(3), 'a'.repeat(41)]) {
      digitar(instancia(), v);
      await bombear(f);
      expect(texto(el(f).querySelector('#novo-numero-instancia-erro')), v).toBe('Use só letras minúsculas, números, - e _ (até 40).');
      expect(conectar().disabled, v).toBe(false); // Spec 37 (D1)
    }
    // Envio pelo Enter com o formulário inválido não manda nada
    enviar();
    await bombear(f);
    http.expectNone((r) => r.url !== '/api/conta'); // a leitura do prefixo da conta (C1) não conta: ela não grava nada
  });

  it('test_ca21_15_post_apelido_aparado: duplo envio = um POST; enviando desabilita com aria-busy', async () => {
    await preencher('atend-exemplo', '   Ana 🌸 Exemplo   ');
    expect(conectar().disabled).toBe(false);
    enviar();
    enviar();
    await bombear(f);
    const posts = http.match((r) => r.method === 'POST');
    expect(posts.length).toBe(1);
    expect(posts[0].request.body).toEqual({ instancia: 'atend-exemplo', apelido: 'Ana 🌸 Exemplo' });
    expect(conectar().disabled).toBe(true);
    expect(conectar().getAttribute('aria-busy')).toBe('true');
    const criado: NumeroCriado = { numero: numero(), qr: qr(QR_A) };
    posts[0].flush(criado);
    await bombear(f);
    expect(ref.fechar).toHaveBeenCalledTimes(1);
    expect(ref.fechar).toHaveBeenCalledWith(criado);
  });

  it('test_ca21_15_409_neutro: a mensagem cita a instalação e o serviço de WhatsApp, em role=alert', async () => {
    await preencher();
    enviar();
    await bombear(f);
    pedidoCriar().flush({ detail: 'Instância já existe na Evolution' }, { status: 409, statusText: 'x' });
    await bombear(f);
    const alerta = el(f).querySelector('.otz-mensagem--erro[role="alert"]')!;
    expect(texto(alerta)).toBe(
      'Já existe uma conexão com esse identificador, nesta instalação ou no serviço de WhatsApp. Escolha outro.',
    );
    expect(alerta.querySelector('i.pi[aria-hidden="true"]')).not.toBeNull();
    expect(vocabulario(el(f))).toEqual([]);
    expect(conectar().disabled).toBe(false);
    expect(conectar().hasAttribute('aria-busy')).toBe(false);
    expect(ref.fechar).not.toHaveBeenCalled();
  });

  for (const [nome, corpo, status, esperado] of [
    ['502 evolution_indisponivel', { ok: false, erro: 'evolution_indisponivel' }, 502, 'O serviço de conexão com o WhatsApp não respondeu. Tente de novo em instantes.'],
    ['502 código desconhecido', { ok: false, erro: '__proto__' }, 502, 'Não foi possível criar o número. Confira os campos e tente de novo. (HTTP 502)'],
    ['422 com detail', { detail: [{ loc: ['body', 'instancia'], msg: 'inválida' }] }, 422, 'instancia: inválida'],
    ['500 sem corpo', null, 500, 'Não foi possível criar o número. Confira os campos e tente de novo. (HTTP 500)'],
  ] as const) {
    it(`test_ca21_15_outros_erros ${nome}: pelo mensagemNumeros em role=alert`, async () => {
      await preencher();
      enviar();
      await bombear(f);
      pedidoCriar().flush(corpo, { status, statusText: 'x' });
      await bombear(f);
      expect(texto(el(f).querySelector('[role="alert"]'))).toBe(esperado);
    });
  }

  it('o erro some no próximo envio', async () => {
    await preencher();
    enviar();
    await bombear(f);
    pedidoCriar().flush({}, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(el(f).querySelector('[role="alert"]')).not.toBeNull();
    enviar();
    await bombear(f);
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
    pedidoCriar().flush({ numero: numero(), qr: null });
  });

  it('test_ca21_15_cancelar_sem_post: Cancelar fecha sem resultado e sem requisição', async () => {
    await preencher();
    botaoTexto(el(f), 'Cancelar')!.click();
    await bombear(f);
    expect(ref.fechar).toHaveBeenCalledTimes(1);
    expect(ref.fechar.mock.calls[0]).toEqual([]);
    http.expectNone((r) => r.url !== '/api/conta'); // a leitura do prefixo da conta (C1) não conta: ela não grava nada
  });
});

// ===========================================================================================
describe('CA21.16 QR (componente)', () => {
  let f: ComponentFixture<QrDialog>;

  function criar(contexto: ContextoQr = { numero: numero(), qr: qr(QR_A) }): void {
    configurar(contexto);
    f = TestBed.createComponent(QrDialog);
    f.detectChanges();
  }

  function tique(): void {
    vi.advanceTimersByTime(INTERVALO_QR_MS);
    f.detectChanges();
  }

  function pedidoQr(): TestRequest {
    return http.expectOne((r) => r.method === 'GET' && r.url === '/api/numeros/4/qr');
  }

  function area(): HTMLElement {
    return el(f).querySelector<HTMLElement>('[aria-live="polite"]')!;
  }

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
  });

  afterEach(() => f?.destroy());

  it('test_ca21_1_qr: só otz-/pi/qr-dialog em todas as fases', () => {
    criar({ numero: numero(), qr: null });
    conferirClasses(el(f));
    tique();
    pedidoQr().flush({ status: 'conectando', qr: qr(QR_A) });
    f.detectChanges();
    conferirClasses(el(f));
    tique();
    pedidoQr().flush({ status: 'desconectado', qr: null });
    f.detectChanges();
    conferirClasses(el(f));
  });

  it('test_ca21_16_gerando: "Gerando o QR" com aria-busy, sem imagem, dentro do aria-live', () => {
    criar({ numero: numero(), qr: null });
    const g = area().querySelector('.otz-estado')!;
    expect(g.getAttribute('aria-busy')).toBe('true');
    expect(texto(g)).toBe('Gerando o QR');
    expect(g.querySelector('.otz-esqueleto')).not.toBeNull();
    expect(el(f).querySelector('img[data-qr]')).toBeNull();
    expect(texto(el(f).querySelector('#qr-titulo'))).toBe('Conectar Ana Exemplo');
    expect(texto(el(f).querySelector('#qr-instrucao'))).toContain('Use o celular de Ana Exemplo'); // Spec 38 (D12)
    expect(texto(el(f).querySelector('[data-passos]'))).toContain('Toque em Aparelhos conectados');
  });

  it('test_ca21_16_imagem_na_moldura: alt, data URL e troca; resposta sem QR mantém a última', () => {
    criar();
    const img = area().querySelector<HTMLImageElement>('.qr-dialog__moldura img[data-qr]')!;
    expect(img.getAttribute('src')).toBe(QR_A);
    expect(img.getAttribute('alt')).toBe('QR code para conectar Ana Exemplo');
    tique();
    pedidoQr().flush({ status: 'conectando', qr: qr(QR_B) });
    f.detectChanges();
    expect(area().querySelector('img[data-qr]')!.getAttribute('src')).toBe(QR_B);
    tique();
    pedidoQr().flush({ status: 'conectando', qr: null });
    f.detectChanges();
    expect(area().querySelector('img[data-qr]')!.getAttribute('src')).toBe(QR_B);
    expect(area().querySelectorAll('img[data-qr]').length).toBe(1);
  });

  it('test_ca21_16_esgotado_e_reconectar: role=status com pi-clock; Reconectar desabilitado e aria-busy; duplo clique = um POST', () => {
    criar();
    tique();
    pedidoQr().flush({ status: 'desconectado', qr: null });
    f.detectChanges();
    const esg = el(f).querySelector('[data-esgotado]')!;
    expect(esg.getAttribute('role')).toBe('status');
    expect(esg.classList.contains('otz-mensagem--alerta')).toBe(true);
    expect(texto(esg)).toBe('Tempo esgotado, tente Reconectar.');
    expect(esg.querySelector('i.pi.pi-clock[aria-hidden="true"]')).not.toBeNull();
    expect(el(f).querySelector('img[data-qr]')).toBeNull();
    // Esgotado para o polling
    tique();
    http.expectNone((r) => r.url.endsWith('/qr'));
    const b = botaoTexto(el(f), 'Reconectar')!;
    expect(b.querySelector('i.pi.pi-refresh')).not.toBeNull();
    b.click();
    b.click();
    f.detectChanges();
    const posts = http.match((r) => r.method === 'POST' && r.url === '/api/numeros/4/reconectar');
    expect(posts.length).toBe(1);
    const b2 = botaoTexto(el(f), 'Reconectar')!;
    expect(b2.disabled).toBe(true);
    expect(b2.getAttribute('aria-busy')).toBe('true');
    posts[0].flush({ status: 'conectando', qr: qr(QR_B) });
    f.detectChanges();
    expect(el(f).querySelector('img[data-qr]')!.getAttribute('src')).toBe(QR_B);
    expect(el(f).querySelector('[data-esgotado]')).toBeNull();
    // O polling volta
    tique();
    pedidoQr().flush({ status: 'conectando', qr: qr(QR_B) });
  });

  it('Reconectar com erro: role=alert e o botão volta', () => {
    criar();
    tique();
    pedidoQr().flush({ status: 'desconectado', qr: null });
    f.detectChanges();
    botaoTexto(el(f), 'Reconectar')!.click();
    f.detectChanges();
    http.expectOne('/api/numeros/4/reconectar').flush({ ok: false, erro: 'evolution_licenca' }, { status: 502, statusText: 'x' });
    f.detectChanges();
    const alerta = el(f).querySelector('.otz-mensagem--erro[role="alert"]')!;
    expect(texto(alerta)).toBe('O serviço de conexão com o WhatsApp está sem licença ativa. Fale com o suporte.');
    expect(botaoTexto(el(f), 'Reconectar')!.disabled).toBe(false);
  });

  it('test_ca21_16_conectado: tag Conectado, pede o status, avisa e fecha com "conectado"', () => {
    criar();
    tique();
    pedidoQr().flush({ status: 'conectado', qr: null });
    f.detectChanges();
    const tag = area().querySelector('.otz-tag.otz-tag--concluido')!;
    expect(texto(tag)).toBe('Conectado');
    expect(tag.querySelector('i.pi.pi-check-circle[aria-hidden="true"]')).not.toBeNull();
    expect(el(f).querySelector('img[data-qr]')).toBeNull();
    http.expectOne('/api/numeros/4/status').flush({ status: 'conectado', telefone: '5511900000001', status_em: null });
    f.detectChanges();
    expect(avisos()).toContain('sucesso|Ana Exemplo conectado: (11) 90000-0001.');
    // Spec 37 (D6): no ATENDIMENTO a janela fica aberta com o próximo passo; o Fechar devolve "conectado"
    expect(ref.fechar).not.toHaveBeenCalled();
    expect(texto(el(f).querySelector('[data-proximo-passo]'))).toContain('Conectado.');
    botaoTexto(el(f), 'Fechar')!.click();
    expect(ref.fechar).toHaveBeenCalledWith('conectado');
    tique();
    http.expectNone((r) => r.url.endsWith('/qr'));
  });

  it('test_ca21_16_erro_no_polling: role=alert e o polling continua', () => {
    criar();
    tique();
    pedidoQr().flush({ detail: 'Falha 🌩️' }, { status: 500, statusText: 'x' });
    f.detectChanges();
    expect(texto(el(f).querySelector('.otz-mensagem--erro[role="alert"]'))).toBe('Falha 🌩️');
    tique();
    pedidoQr().flush({ status: 'conectando', qr: qr(QR_B) });
    f.detectChanges();
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
  });

  it('test_ca21_16_fechar: Fechar devolve nada; destruir para o polling', () => {
    criar();
    const fechar = botaoTexto(el(f), 'Fechar')!;
    expect(fechar.classList.contains('otz-botao--secundario')).toBe(true);
    fechar.click();
    expect(ref.fechar).toHaveBeenCalledTimes(1);
    expect(ref.fechar.mock.calls[0]).toEqual([undefined]); // Spec 37: fechar() passa sempre o resultado
    f.destroy();
    vi.advanceTimersByTime(INTERVALO_QR_MS * 5);
    http.expectNone((r) => r.url.endsWith('/qr'));
  });

  it('test_ca21_18_qr_vocabulario: apelido hostil vira texto; nada de fornecedor nem variáveis', () => {
    criar({ numero: numero({ apelido: '<img src=x> مرحبا 🌸' }), qr: qr(QR_A) });
    expect(texto(el(f).querySelector('#qr-titulo'))).toBe('Conectar <img src=x> مرحبا 🌸');
    expect(el(f).querySelectorAll('img').length).toBe(1);
    expect(el(f).querySelector('img[data-qr]')!.getAttribute('alt')).toBe('QR code para conectar <img src=x> مرحبا 🌸');
    f.destroy();
    TestBed.resetTestingModule();
    criar();
    expect(vocabulario(el(f))).toEqual([]);
    tique();
    pedidoQr().flush({ status: 'desconectado', qr: null });
    f.detectChanges();
    expect(vocabulario(el(f))).toEqual([]);
  });
});

// ===========================================================================================
// Pela JanelaModal de verdade (showModal/close substituídos).
describe('CA21.15 / CA21.16 diálogos abertos pela JanelaModal', () => {
  type Metodo = PropertyDescriptor | undefined;
  let originalShowModal: Metodo;
  let originalClose: Metodo;
  let inscricoes: Subscription[];

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    inscricoes = [];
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
    inscricoes.forEach((s) => s.unsubscribe());
    document.querySelectorAll('app-janela-modal, app-dialogo-confirmacao').forEach((h) => h.remove());
    if (originalShowModal) Object.defineProperty(HTMLDialogElement.prototype, 'showModal', originalShowModal);
    else delete (HTMLDialogElement.prototype as unknown as Record<string, unknown>)['showModal'];
    if (originalClose) Object.defineProperty(HTMLDialogElement.prototype, 'close', originalClose);
    else delete (HTMLDialogElement.prototype as unknown as Record<string, unknown>)['close'];
  });

  function janelas(): HTMLDialogElement[] {
    return Array.from(document.querySelectorAll<HTMLDialogElement>('app-janela-modal dialog'));
  }

  function esc(d: HTMLDialogElement = janelas().at(-1)!): void {
    d.dispatchEvent(new Event('cancel', { cancelable: true }));
  }

  async function paginaComConectarNovo(): Promise<ComponentFixture<NumerosPage>> {
    configurar(undefined, false);
    const f = TestBed.createComponent(NumerosPage);
    await bombear(f);
    http.expectOne('/api/numeros').flush([]);
    await bombear(f);
    botaoTexto(el(f).querySelector('header')!, 'Conectar novo')!.click();
    await bombear(f);
    return f;
  }

  async function preencherJanela(f: ComponentFixture<unknown>): Promise<void> {
    const d = janelas()[0];
    digitar(d.querySelector<HTMLInputElement>('#novo-numero-instancia')!, 'atend-exemplo');
    digitar(d.querySelector<HTMLInputElement>('#novo-numero-apelido')!, 'Ana Exemplo');
    await bombear(f);
  }

  it('Conectar novo: role=dialog com título e descrição; foco inicial no identificador; vocabulário', async () => {
    const f = await paginaComConectarNovo();
    const d = janelas()[0];
    expect(d.getAttribute('role')).toBe('dialog');
    expect(texto(document.getElementById(d.getAttribute('aria-labelledby')!))).toBe('Conectar novo número');
    expect(document.getElementById(d.getAttribute('aria-describedby')!)!.id).toBe('novo-numero-descricao');
    // Spec 38 (D11): no ATENDIMENTO o identificador sai do apelido e fica em "Opções avançadas"; o foco inicial
    // vai ao primeiro campo da janela (o apelido)
    expect(document.activeElement).toBe(d.querySelector('#novo-numero-apelido'));
    expect(vocabulario(d)).toEqual([]);
    conferirClasses(d);
    f.destroy();
  });

  it('test_ca21_15_esc_sem_post: Esc fecha sem POST e um segundo Conectar novo abre de novo', async () => {
    const f = await paginaComConectarNovo();
    await preencherJanela(f);
    esc();
    await bombear(f);
    expect(janelas()).toEqual([]);
    http.expectNone((r) => r.method === 'POST');
    botaoTexto(el(f).querySelector('header')!, 'Conectar novo')!.click();
    await bombear(f);
    expect(janelas().length).toBe(1);
    f.destroy();
  });

  it('test_ca21_15_esc_com_envio_em_voo: a resposta que chega depois não abre o QR nem quebra', async () => {
    const f = await paginaComConectarNovo();
    await preencherJanela(f);
    janelas()[0].querySelector('form')!.dispatchEvent(new Event('submit'));
    await bombear(f);
    const post = http.expectOne((r) => r.method === 'POST' && r.url === '/api/numeros/conectar-novo');
    esc();
    await bombear(f);
    expect(janelas()).toEqual([]);
    const erros = vi.spyOn(console, 'error');
    if (!post.cancelled) post.flush({ numero: numero(), qr: qr(QR_A) } as NumeroCriado);
    await bombear(f);
    expect(erros).not.toHaveBeenCalled();
    // Nenhuma janela de QR apareceu sozinha depois do Esc
    expect(janelas()).toEqual([]);
    expect(document.querySelector('img[data-qr]')).toBeNull();
    vi.advanceTimersByTime(INTERVALO_QR_MS * 3);
    http.expectNone((r) => r.url.endsWith('/qr'));
    // A tela segue utilizável
    botaoTexto(el(f).querySelector('header')!, 'Conectar novo')!.click();
    await bombear(f);
    expect(janelas().length).toBe(1);
    f.destroy();
  });

  it('test_ca21_15_criado_abre_o_qr: o número criado abre o QR (foco dentro) e recarrega a lista', async () => {
    const f = await paginaComConectarNovo();
    await preencherJanela(f);
    janelas()[0].querySelector('form')!.dispatchEvent(new Event('submit'));
    await bombear(f);
    http.expectOne('/api/numeros/conectar-novo').flush({ numero: numero(), qr: qr(QR_A) } as NumeroCriado);
    await bombear(f);
    http.expectOne('/api/numeros').flush([numero()]);
    await bombear(f);
    expect(janelas().length).toBe(1);
    const d = janelas()[0];
    expect(texto(document.getElementById(d.getAttribute('aria-labelledby')!))).toBe('Conectar Ana Exemplo');
    expect(document.getElementById(d.getAttribute('aria-describedby')!)!.id).toBe('qr-instrucao');
    expect(d.querySelector('img[data-qr]')!.getAttribute('src')).toBe(QR_A);
    expect(d.contains(document.activeElement)).toBe(true);
    conferirClasses(d);
    f.destroy();
  });

  it('test_ca21_15_criado_ja_conectado: só avisa, sem janela de QR', async () => {
    const f = await paginaComConectarNovo();
    await preencherJanela(f);
    janelas()[0].querySelector('form')!.dispatchEvent(new Event('submit'));
    await bombear(f);
    http.expectOne('/api/numeros/conectar-novo').flush({ numero: numero({ status: 'conectado' }), qr: null } as NumeroCriado);
    await bombear(f);
    http.expectOne('/api/numeros').flush([numero({ status: 'conectado' })]);
    expect(janelas()).toEqual([]);
    expect(avisos()).toContain('sucesso|Ana Exemplo já está conectado.');
    f.destroy();
  });

  function abrirQr(contexto: ContextoQr = { numero: numero(), qr: qr(QR_A) }): { resultados: (ResultadoQr | undefined)[] } {
    configurar(undefined, false);
    const resultados: (ResultadoQr | undefined)[] = [];
    inscricoes.push(
      TestBed.inject(JanelaModal)
        .abrir<ResultadoQr, ContextoQr>(QrDialog, { idTitulo: 'qr-titulo', idDescricao: 'qr-instrucao', contexto })
        .subscribe((r) => resultados.push(r)),
    );
    return { resultados };
  }

  it('test_ca21_16_fechar_com_consulta_em_voo: a consulta é cancelada e o polling não volta', async () => {
    const { resultados } = abrirQr();
    vi.advanceTimersByTime(INTERVALO_QR_MS);
    await bombear();
    const emVoo = http.expectOne('/api/numeros/4/qr');
    botaoTexto(janelas()[0], 'Fechar')!.click();
    await bombear();
    expect(resultados).toEqual([undefined]);
    expect(janelas()).toEqual([]);
    expect(emVoo.cancelled).toBe(true);
    vi.advanceTimersByTime(INTERVALO_QR_MS * 10);
    await bombear();
    http.expectNone((r) => r.url.endsWith('/qr'));
  });

  it('test_ca21_16_esc_sem_qr_depois: Esc fecha com undefined e nenhuma consulta depois', async () => {
    const { resultados } = abrirQr({ numero: numero(), qr: null });
    expect(texto(janelas()[0])).toContain('Gerando o QR');
    esc();
    await bombear();
    expect(resultados).toEqual([undefined]);
    vi.advanceTimersByTime(INTERVALO_QR_MS * 10);
    http.expectNone((r) => r.url.endsWith('/qr'));
  });

  it('fechar com o Reconectar em voo: o POST é cancelado e o polling não recomeça', async () => {
    const { resultados } = abrirQr();
    vi.advanceTimersByTime(INTERVALO_QR_MS);
    await bombear();
    http.expectOne('/api/numeros/4/qr').flush({ status: 'desconectado', qr: null });
    await bombear();
    botaoTexto(janelas()[0], 'Reconectar')!.click();
    await bombear();
    const post = http.expectOne('/api/numeros/4/reconectar');
    esc();
    await bombear();
    expect(resultados).toEqual([undefined]);
    expect(post.cancelled).toBe(true);
    vi.advanceTimersByTime(INTERVALO_QR_MS * 10);
    http.expectNone((r) => r.url.endsWith('/qr'));
  });

  it('fechar com o /status em voo (já conectou): fecha como conectado (Spec 37), sem aviso atrasado', async () => {
    const { resultados } = abrirQr();
    vi.advanceTimersByTime(INTERVALO_QR_MS);
    await bombear();
    http.expectOne('/api/numeros/4/qr').flush({ status: 'conectado', qr: null });
    await bombear();
    const st = http.expectOne('/api/numeros/4/status');
    botaoTexto(janelas()[0], 'Fechar')!.click();
    await bombear();
    expect(resultados).toEqual(['conectado']);
    expect(st.cancelled).toBe(true);
    expect(avisos()).toEqual([]);
  });

  it('conectado pela janela (PESSOAL): fecha sozinha com "conectado" e tira o host', async () => {
    const { resultados } = abrirQr();
    statusFalso.status.set({ ...statusFalso.status()!, perfil: 'PESSOAL' }); // Spec 37 (D6): só o ATENDIMENTO fica aberto
    vi.advanceTimersByTime(INTERVALO_QR_MS);
    await bombear();
    http.expectOne('/api/numeros/4/qr').flush({ status: 'conectado', qr: null });
    await bombear();
    http.expectOne('/api/numeros/4/status').flush({ status: 'conectado', telefone: null, status_em: null });
    await bombear();
    expect(resultados).toEqual(['conectado']);
    expect(janelas()).toEqual([]);
    expect(avisos()).toContain('sucesso|Ana Exemplo conectado.');
  });
});
